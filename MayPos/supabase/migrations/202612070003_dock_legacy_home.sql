-- Forward upgrade after 202612070002: HOME uses STOP on the legacy ESP32 wire only.
begin;
set local lock_timeout = '5s';
set local statement_timeout = '60s';

-- Serialize the rollout check with queue writers. Never discard a pending command or
-- let a legacy reserved UUID reach the STM as an ordinary command.
lock table public.dock_commands_simple in access exclusive mode;
do $$
begin
  if to_regprocedure('public.rpc_dock_simple_reset_cards(uuid,uuid,uuid)') is null then
    raise exception using errcode = '55000', message = 'DOCK_HOME_MIGRATION_REQUIRED';
  end if;
  if exists (select 1 from public.dock_commands_simple where op = 'HOME' and status in ('QUEUED','SENT')) then
    raise exception using errcode = '55000', message = 'DOCK_HOME_PENDING';
  end if;
  if exists (select 1 from public.dock_commands_simple where status in ('QUEUED','SENT')
      and command_id::text ~ '^444f434b-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$') then
    raise exception using errcode = '55000', message = 'DOCK_RESERVED_COMMAND_PENDING';
  end if;
end;
$$;

-- Final history (including unmarked HOME from 002) remains untouched.
alter table public.dock_commands_simple add constraint dock_commands_simple_pending_home_namespace
  check (status not in ('QUEUED','SENT') or (op = 'HOME') =
    (command_id::text ~ '^444f434b-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$'));

create or replace function public.rpc_dock_simple_reset_cards(p_expected_cap_1 uuid, p_expected_cap_2 uuid, p_command_id uuid)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  q public.dock_commands_simple%rowtype;
  payload jsonb;
  code text := 'OK';
  t timestamptz;
  n integer;
begin
  perform private.require_role(array['pos','admin']);
  if p_command_id is null or p_command_id::text !~ '^444f434b-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$' then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_COMMAND';
  end if;
  payload := jsonb_build_object('command_id',p_command_id,'card_id',1,'op','HOME','bill_id',null,
    'expected_cap_1',p_expected_cap_1,'expected_cap_2',p_expected_cap_2);
  perform pg_advisory_xact_lock(hashtextextended('dock-simple-command:' || p_command_id::text,0));
  select * into q from public.dock_commands_simple where command_id = p_command_id;
  if found then
    if q.request_payload <> payload then
      raise exception using errcode = '22023', message = 'DOCK_COMMAND_PAYLOAD_CONFLICT';
    end if;
    code := 'EXISTING';
  else
    perform pg_advisory_xact_lock(hashtextextended('dock-simple:DOCK_01',0));
    perform 1 from public.dock_cards_simple where dock_id = 'DOCK_01' order by card_id for update;
    get diagnostics n = row_count;
    if n <> 2 then raise exception using errcode = '55000', message = 'DOCK_NOT_PROVISIONED'; end if;
    t := clock_timestamp();
    if exists (select 1 from public.dock_cards_simple where dock_id = 'DOCK_01'
        and active_cap_command_id is distinct from case card_id when 1 then p_expected_cap_1 else p_expected_cap_2 end) then
      raise exception using errcode = '55000', message = 'DOCK_CAP_CAS_MISMATCH';
    end if;
    if exists (select 1 from public.dock_cards_simple where dock_id = 'DOCK_01' and (present <> 'PRESENT'
        or last_seen_at is null or last_seen_at not between t - interval '5 seconds' and t
        or servo_busy or not servo_calibrated or rf_online is distinct from true or alarm <> 'OFF')) then
      raise exception using errcode = '55000', message = 'DOCK_MANUAL_CHECK_NOT_SAFE';
    end if;
    -- HOME itself is pending until fetch/report closes it; the short grace applies only to other commands.
    if exists (select 1 from public.dock_commands_simple where dock_id = 'DOCK_01'
        and (status = 'QUEUED' or (status = 'SENT' and (op = 'HOME' or sent_at > t - interval '30 seconds')))) then
      raise exception using errcode = '55000', message = 'DOCK_COMMAND_STILL_IN_FLIGHT';
    end if;
    update public.dock_commands_simple set status = 'UNKNOWN', reason = 'MANUAL_RESET', finished_at = t,
      result_payload = jsonb_build_object('status','UNKNOWN','reason','MANUAL_RESET')
      where dock_id = 'DOCK_01' and status = 'SENT';
    insert into public.dock_commands_simple(command_id,dock_id,card_id,op,created_by,created_at,expires_at,request_payload)
      values(p_command_id,'DOCK_01',1,'HOME',auth.uid(),t,t + interval '10 seconds',payload) returning * into q;
  end if;
  return jsonb_build_object('code',code,'server_time',to_char(clock_timestamp() at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
    'command',jsonb_build_object('command_id',q.command_id,'command_order',q.command_order::text,'card_id',q.card_id,
      'op',q.op,'bill_id',q.bill_id,'status',q.status,'reason',q.reason));
end;
$$;

create or replace function public.rpc_dock_simple_submit(
  p_command_id uuid, p_card_id integer, p_op text, p_bill_id uuid default null
) returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  c public.dock_cards_simple%rowtype;
  q public.dock_commands_simple%rowtype;
  b public.bill%rowtype;
  k public.tien_trinh_bep%rowtype;
  payload jsonb;
  t timestamptz;
  code text := 'OK';
begin
  perform private.require_role(array['pos','admin']);
  if p_command_id is null or p_command_id = '00000000-0000-0000-0000-000000000000'::uuid
    or p_command_id::text ~ '^444f434b-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$'
    or p_card_id is null or p_card_id not in (1,2) or p_op is null or p_op not in ('CAP','CALL','STOP')
    or (p_op = 'CAP' and p_bill_id is null) then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_COMMAND';
  end if;
  payload := jsonb_build_object('command_id',p_command_id,'card_id',p_card_id,'op',p_op,'bill_id',p_bill_id);
  perform pg_advisory_xact_lock(hashtextextended('dock-simple-command:' || p_command_id::text,0));
  select * into q from public.dock_commands_simple where command_id = p_command_id;
  if found then
    if q.request_payload <> payload then
      raise exception using errcode = '22023', message = 'DOCK_COMMAND_PAYLOAD_CONFLICT';
    end if;
    code := 'EXISTING';
  else
    if p_bill_id is not null then
      select * into b from public.bill where id = p_bill_id for update;
      if not found then raise exception using errcode = '22023', message = 'DOCK_BILL_NOT_FOUND'; end if;
      select * into k from public.tien_trinh_bep where id_bill = p_bill_id for update;
      if p_op <> 'STOP' and (not found or b.thanh_toan_luc is null or b.trang_thai not in ('DA_THANH_TOAN','BEP_DA_XONG')
        or k.ket_thuc_luc is not null or k.bep_nhan_luc is null) then
        raise exception using errcode = '55000', message = 'DOCK_BILL_NOT_ELIGIBLE';
      end if;
      if p_op = 'CALL' and k.bep_xong_luc is null then
        raise exception using errcode = '55000', message = 'DOCK_KITCHEN_NOT_DONE';
      end if;
    end if;
    perform pg_advisory_xact_lock(hashtextextended('dock-simple:DOCK_01',0));
    if p_op <> 'STOP' and exists (select 1 from public.dock_commands_simple where dock_id = 'DOCK_01'
        and op = 'HOME' and status in ('QUEUED','SENT')) then
      raise exception using errcode = '55000', message = 'DOCK_HOME_PENDING';
    end if;
    select * into c from public.dock_cards_simple where dock_id = 'DOCK_01' and card_id = p_card_id for update;
    if not found then raise exception using errcode = '55000', message = 'DOCK_NOT_PROVISIONED'; end if;
    t := clock_timestamp();
    if p_op = 'CAP' then
      if c.current_bill_id is not null or c.needs_check or c.present <> 'PRESENT'
        or c.last_seen_at is null or c.last_seen_at not between t - interval '5 seconds' and t
        or c.servo_busy or not c.servo_calibrated or c.rf_online is distinct from true or c.alarm <> 'OFF'
        or exists (select 1 from public.dock_cards_simple where current_bill_id = p_bill_id) then
        raise exception using errcode = '55000', message = 'DOCK_CARD_NOT_READY';
      end if;
    elsif p_op = 'CALL' then
      if (p_bill_id is null and c.current_bill_id is not null)
        or (p_bill_id is not null and c.current_bill_id is distinct from p_bill_id) then
        raise exception using errcode = '55000', message = 'DOCK_BILL_MAPPING_MISMATCH';
      end if;
    elsif p_bill_id is not null and c.current_bill_id is distinct from p_bill_id then
      raise exception using errcode = '55000', message = 'DOCK_BILL_MAPPING_MISMATCH';
    end if;
    if p_op = 'STOP' then
      update public.dock_commands_simple set status = 'FAILED', reason = 'SUPERSEDED', finished_at = t,
        result_payload = jsonb_build_object('status','FAILED','reason','SUPERSEDED')
        where dock_id = c.dock_id and card_id = c.card_id and op = 'CALL' and status = 'QUEUED';
    end if;
    insert into public.dock_commands_simple(command_id,dock_id,card_id,op,bill_id,created_by,created_at,expires_at,request_payload)
      values(p_command_id,c.dock_id,c.card_id,p_op,p_bill_id,auth.uid(),t,t + interval '10 seconds',payload) returning * into q;
    if p_op = 'CAP' then
      update public.dock_cards_simple set current_bill_id = p_bill_id, active_cap_command_id = p_command_id, picked_up_cap_id = null, updated_at = t
        where dock_id = c.dock_id and card_id = c.card_id;
    end if;
  end if;
  return jsonb_build_object('code',code,'server_time',to_char(clock_timestamp() at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
    'command',jsonb_build_object('command_id',q.command_id,'command_order',q.command_order::text,'card_id',q.card_id,
      'op',q.op,'bill_id',q.bill_id,'status',q.status,'reason',q.reason));
end;
$$;

create or replace function public.rpc_dock_simple_fetch() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare d text; t timestamptz; q public.dock_commands_simple%rowtype; response jsonb := null;
begin
  if private.current_app_role() is not null then
    raise exception using errcode = '42501', message = 'DOCK_DEVICE_FORBIDDEN';
  end if;
  select min(dock_id) into d from public.dock_cards_simple where device_user_id = auth.uid()
    having count(*) = 2 and count(distinct dock_id) = 1;
  if d is null then raise exception using errcode = '42501', message = 'DOCK_DEVICE_FORBIDDEN'; end if;
  perform pg_advisory_xact_lock(hashtextextended('dock-simple:' || d,0));
  perform 1 from public.dock_cards_simple where dock_id = d order by card_id for update;
  t := clock_timestamp();
  for q in select * from public.dock_commands_simple where dock_id = d
    and ((status = 'QUEUED' and expires_at <= t) or (status = 'SENT' and sent_at <= t - interval '60 seconds'))
    order by command_order for update loop
    if q.status = 'QUEUED' then
      update public.dock_commands_simple set status = 'EXPIRED', reason = 'EXPIRED', finished_at = t,
        result_payload = jsonb_build_object('status','EXPIRED','reason','EXPIRED') where command_id = q.command_id;
      if q.op = 'CAP' then
        update public.dock_cards_simple set current_bill_id = null, active_cap_command_id = null, picked_up_cap_id = null, needs_check = false, updated_at = t
          where dock_id = d and card_id = q.card_id and active_cap_command_id = q.command_id;
      end if;
    else
      update public.dock_commands_simple set status = 'UNKNOWN', reason = 'RESULT_TIMEOUT', finished_at = t,
        result_payload = jsonb_build_object('status','UNKNOWN','reason','RESULT_TIMEOUT') where command_id = q.command_id;
      if q.op = 'CAP' then
        update public.dock_cards_simple set needs_check = true, updated_at = t
          where dock_id = d and card_id = q.card_id and active_cap_command_id = q.command_id;
      end if;
    end if;
  end loop;
  select * into q from public.dock_commands_simple where dock_id = d and status = 'QUEUED' and expires_at > t
    order by (op = 'STOP') desc, command_order limit 1 for update;
  if found then
    update public.dock_commands_simple set status = 'SENT', sent_at = t where command_id = q.command_id;
    response := jsonb_build_object('command_id',q.command_id,'command_order',q.command_order::text,
      'card_id',q.card_id,'op',case when q.op = 'HOME' then 'STOP' else q.op end,'remaining_ms',greatest(0,least(10000,floor(extract(epoch from (q.expires_at - t))*1000)::integer)));
  end if;
  return jsonb_build_object('code',case when response is null then 'EMPTY' else 'OK' end,
    'server_time',to_char(clock_timestamp() at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),'command',response);
end;
$$;

create or replace function public.rpc_dock_simple_report(p_status jsonb,p_results jsonb,p_returns jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  d text; t timestamptz; item jsonb; cid uuid; card integer; payload jsonb;
  q public.dock_commands_simple%rowtype;
  final_status text; final_reason text;
  return_caps uuid[] := '{}';
  ack jsonb := '[]'; ret jsonb := '[]'; rejected jsonb := '[]'; why text;
begin
  if private.current_app_role() is not null then
    raise exception using errcode = '42501', message = 'DOCK_DEVICE_FORBIDDEN';
  end if;
  select min(dock_id) into d from public.dock_cards_simple where device_user_id = auth.uid()
    having count(*) = 2 and count(distinct dock_id) = 1;
  if d is null then raise exception using errcode = '42501', message = 'DOCK_DEVICE_FORBIDDEN'; end if;
  if p_results is null or jsonb_typeof(p_results) <> 'array' or jsonb_array_length(p_results) > 4
    or p_returns is null or jsonb_typeof(p_returns) <> 'array' or jsonb_array_length(p_returns) > 2
    or octet_length(coalesce(p_status::text,'')) > 2048 or octet_length(p_results::text) > 8192
    or octet_length(p_returns::text) > 2048 then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_REPORT';
  end if;
  if p_status is not null and p_status <> 'null'::jsonb then
    if jsonb_typeof(p_status) <> 'object' or not (p_status ? 'cards') or p_status - 'cards' <> '{}'::jsonb
      or jsonb_typeof(p_status->'cards') <> 'array' or jsonb_array_length(p_status->'cards') <> 2 then
      raise exception using errcode = '22023', message = 'DOCK_INVALID_STATUS';
    end if;
    for item in select value from jsonb_array_elements(p_status->'cards') loop
      if jsonb_typeof(item) <> 'object' or not (item ?& array['card_id','present','rf_online','alarm','servo_busy','servo_calibrated','fault','picked_up_cap_id'])
        or item - array['card_id','present','rf_online','alarm','servo_busy','servo_calibrated','fault','picked_up_cap_id'] <> '{}'::jsonb
        or item->'card_id' not in ('1'::jsonb,'2'::jsonb)
        or item->>'present' not in ('UNKNOWN','PRESENT','ABSENT') or jsonb_typeof(item->'present') <> 'string'
        or jsonb_typeof(item->'rf_online') not in ('boolean','null')
        or item->>'alarm' not in ('UNKNOWN','OFF','ON') or jsonb_typeof(item->'alarm') <> 'string'
        or jsonb_typeof(item->'servo_busy') <> 'boolean' or jsonb_typeof(item->'servo_calibrated') <> 'boolean'
        or not (item->'fault' = 'null'::jsonb or (jsonb_typeof(item->'fault') = 'string' and length(item->>'fault') between 1 and 64))
        or not (item->'picked_up_cap_id' = 'null'::jsonb or (jsonb_typeof(item->'picked_up_cap_id') = 'string'
          and item->>'picked_up_cap_id' ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'))
        or (item->'rf_online' is distinct from 'true'::jsonb and item->>'alarm' <> 'UNKNOWN') then
        raise exception using errcode = '22023', message = 'DOCK_INVALID_PHYSICAL_CARD';
      end if;
    end loop;
    if (select count(distinct value->>'card_id') from jsonb_array_elements(p_status->'cards')) <> 2 then
      raise exception using errcode = '22023', message = 'DOCK_DUPLICATE_CARD';
    end if;
  end if;
  -- Validate identity/shape for the complete request before applying any observations.
  for item in select value from jsonb_array_elements(p_results) loop
    if jsonb_typeof(item) <> 'object' or not (item ?& array['command_id','status','reason'])
      or item - array['command_id','status','reason'] <> '{}'::jsonb
      or coalesce(item->>'command_id','') !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
      or jsonb_typeof(item->'status') <> 'string' or item->>'status' not in ('DONE','FAILED','UNKNOWN')
      or not (item->'reason' = 'null'::jsonb or (jsonb_typeof(item->'reason') = 'string' and length(item->>'reason') between 1 and 64)) then
      raise exception using errcode = '22023', message = 'DOCK_INVALID_RESULT';
    end if;
    if exists (select 1 from public.dock_commands_simple where command_id = (item->>'command_id')::uuid and dock_id <> d) then
      raise exception using errcode = '42501', message = 'DOCK_COMMAND_IDENTITY_MISMATCH';
    end if;
  end loop;
  for item in select value from jsonb_array_elements(p_returns) loop
    if jsonb_typeof(item) <> 'object' or not (item ?& array['card_id','returned_cap_id'])
      or item - array['card_id','returned_cap_id'] <> '{}'::jsonb or item->'card_id' not in ('1'::jsonb,'2'::jsonb)
      or coalesce(item->>'returned_cap_id','') !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' then
      raise exception using errcode = '22023', message = 'DOCK_INVALID_RETURN';
    end if;
  end loop;
  perform pg_advisory_xact_lock(hashtextextended('dock-simple:' || d,0));
  perform 1 from public.dock_cards_simple where dock_id = d order by card_id for update;
  t := clock_timestamp();
  if p_status is not null and p_status <> 'null'::jsonb then
    -- HOME can remove device pickup proof without a physical return. This also covers a
    -- status-only report arriving before its receipt, or after HOME became uncertain.
    if not exists (select 1 from public.dock_commands_simple where dock_id = d
        and op = 'HOME' and status in ('QUEUED','SENT')) then
      select coalesce(array_agg(c.active_cap_command_id), '{}'::uuid[]) into return_caps
        from public.dock_cards_simple c
        join jsonb_array_elements(p_status->'cards') observation on c.card_id = (observation->>'card_id')::integer
        where c.dock_id = d and c.picked_up_cap_id = c.active_cap_command_id
          and observation->>'present' = 'PRESENT' and observation->'servo_busy' = 'false'::jsonb
          and observation->'picked_up_cap_id' = 'null'::jsonb
          and exists (select 1 from public.dock_commands_simple cmd where cmd.command_id = c.active_cap_command_id
            and cmd.dock_id = d and cmd.card_id = c.card_id and cmd.op = 'CAP' and cmd.sent_at is not null)
          and not exists (select 1 from public.dock_commands_simple home where home.dock_id = d
            and home.op = 'HOME' and home.status = 'UNKNOWN'
            and c.active_cap_command_id::text = home.request_payload->>(case c.card_id when 1 then 'expected_cap_1' else 'expected_cap_2' end));
    end if;
    for item in select value from jsonb_array_elements(p_status->'cards') loop
      update public.dock_cards_simple c set present = item->>'present', rf_online = (item->>'rf_online')::boolean,
        alarm = item->>'alarm', servo_busy = (item->>'servo_busy')::boolean, servo_calibrated = (item->>'servo_calibrated')::boolean,
        fault = item->>'fault', last_seen_at = t, updated_at = t,
        -- Null and stale snapshots cannot erase or replace proof for the current mapping.
        picked_up_cap_id = case when (item->>'picked_up_cap_id')::uuid = c.active_cap_command_id
          and exists (select 1 from public.dock_commands_simple cmd where cmd.command_id = c.active_cap_command_id
            and cmd.dock_id = d and cmd.card_id = c.card_id and cmd.op = 'CAP' and cmd.sent_at is not null)
          then c.active_cap_command_id else c.picked_up_cap_id end
        where c.dock_id = d and c.card_id = (item->>'card_id')::integer;
    end loop;
  end if;
  for item in select value from jsonb_array_elements(p_results) loop
    cid := (item->>'command_id')::uuid;
    payload := jsonb_build_object('status',item->>'status','reason',item->>'reason');
    why := null;
    select * into q from public.dock_commands_simple where command_id = cid and dock_id = d for update;
    if not found then why := 'UNKNOWN_COMMAND';
    elsif q.status not in ('QUEUED','SENT') then
      if q.result_payload <> payload then why := 'FINAL_MISMATCH'; end if;
    elsif q.status <> 'SENT' then why := 'NOT_SENT';
    elsif q.op = 'CAP' and item->>'status' = 'FAILED'
      and coalesce(item->>'reason','') not in ('NO_CARD','BUSY','NOT_CALIBRATED','RF_STALE','RF_FAULT','BAD_FRAME','EXPIRED','SUPERSEDED') then
      why := 'UNSAFE_CAP_FAILURE';
    else
      final_status := item->>'status';
      final_reason := item->>'reason';
      if q.op = 'HOME' and final_status = 'DONE' then
        if final_reason is distinct from 'HOME_DONE' then
          -- Legacy STM STOP may return DONE/NONE without homing either servo.
          -- Keep the original payload for retry ACK, not as proof of completion.
          final_status := 'UNKNOWN';
          final_reason := 'DOCK_HOME_UNCONFIRMED';
        elsif exists (select 1 from public.dock_cards_simple c where c.dock_id = d and c.active_cap_command_id is not null
            and c.active_cap_command_id is distinct from
              (case c.card_id when 1 then q.request_payload->>'expected_cap_1' else q.request_payload->>'expected_cap_2' end)::uuid) then
          -- Keep the device payload for replay ACK; the operator must not see a successful reset.
          final_status := 'UNKNOWN';
          final_reason := 'DOCK_CAP_CAS_MISMATCH';
        else
          update public.dock_cards_simple set current_bill_id = null, active_cap_command_id = null,
            picked_up_cap_id = null, needs_check = false, updated_at = t
            where dock_id = d and (active_cap_command_id is not null or needs_check);
        end if;
      end if;
      update public.dock_commands_simple set status = final_status, reason = final_reason, result_payload = payload,
        finished_at = t where command_id = cid;
      if q.op = 'CAP' then
        if final_status = 'FAILED' then
          update public.dock_cards_simple set current_bill_id = null, active_cap_command_id = null, picked_up_cap_id = null, needs_check = false, updated_at = t
            where dock_id = d and card_id = q.card_id and active_cap_command_id = cid;
        elsif final_status = 'UNKNOWN' then
          update public.dock_cards_simple set needs_check = true, updated_at = t
            where dock_id = d and card_id = q.card_id and active_cap_command_id = cid;
        end if;
      end if;
    end if;
    if why is null then ack := ack || jsonb_build_array(cid);
    else rejected := rejected || jsonb_build_array(jsonb_build_object('command_id',cid,'reason',why)); end if;
  end loop;
  for item in select value from jsonb_array_elements(p_returns) loop
    cid := (item->>'returned_cap_id')::uuid; card := (item->>'card_id')::integer;
    update public.dock_cards_simple c set current_bill_id = null, active_cap_command_id = null, picked_up_cap_id = null, needs_check = false,
      last_return_cap_id = cid, updated_at = t where c.dock_id = d and c.card_id = card and c.active_cap_command_id = cid
      and exists (select 1 from public.dock_commands_simple cmd where cmd.command_id = cid and cmd.dock_id = d
        and cmd.card_id = card and cmd.op = 'CAP' and cmd.sent_at is not null);
    ret := ret || jsonb_build_array(jsonb_build_object('card_id',card,'returned_cap_id',cid,'code',case when found then 'APPLIED' else 'STALE' end));
  end loop;
  -- Explicit matching returns retain their APPLIED acknowledgement, including missed take uploads.
  -- Reconcile remaining proven cycles even after STM reset lost its RAM CAP/return UUID.
  -- Never inspect or update bill/progress state; the card-use cycle is independent of the bill.
  update public.dock_cards_simple c set current_bill_id = null, active_cap_command_id = null,
    picked_up_cap_id = null, needs_check = false, last_return_cap_id = c.active_cap_command_id, updated_at = t
    where c.dock_id = d and c.active_cap_command_id = any(return_caps)
      and c.picked_up_cap_id = c.active_cap_command_id;
  return jsonb_build_object('code','OK','server_time',to_char(clock_timestamp() at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
    'results_ack',ack,'returns_ack',ret,'rejected_results',rejected);
end;
$$;

commit;
