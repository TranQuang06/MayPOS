-- Forward-only local candidate. Hosted apply/provision requires separate authorization.
-- Preserve business/legacy data, definitions, grants and publication; retire only nine old EXECUTEs.
begin;
set local lock_timeout = '5s';
set local statement_timeout = '60s';

create table public.dock_cards_simple (
  dock_id text not null check (dock_id = 'DOCK_01'),
  card_id smallint not null check (card_id in (1,2)),
  device_user_id uuid not null references auth.users(id) on delete restrict,
  present text not null default 'UNKNOWN' check (present in ('UNKNOWN','PRESENT','ABSENT')),
  rf_online boolean,
  alarm text not null default 'UNKNOWN' check (alarm in ('UNKNOWN','OFF','ON')),
  servo_busy boolean not null default false,
  servo_calibrated boolean not null default false,
  last_seen_at timestamptz,
  fault text check (length(fault) between 1 and 64),
  current_bill_id uuid references public.bill(id) on delete restrict,
  active_cap_command_id uuid,
  needs_check boolean not null default false,
  last_return_cap_id uuid,
  updated_at timestamptz not null default clock_timestamp(),
  primary key (dock_id,card_id),
  check ((current_bill_id is null) = (active_cap_command_id is null))
);
create unique index dock_cards_simple_bill_idx on public.dock_cards_simple(current_bill_id) where current_bill_id is not null;
create index dock_cards_simple_device_idx on public.dock_cards_simple(device_user_id);
create table public.dock_commands_simple (
  command_id uuid primary key,
  command_order bigint generated always as identity unique,
  dock_id text not null,
  card_id smallint not null,
  op text not null check (op in ('CAP','CALL','STOP')),
  bill_id uuid references public.bill(id) on delete restrict,
  created_by uuid not null references auth.users(id) on delete restrict,
  created_at timestamptz not null,
  expires_at timestamptz not null,
  status text not null default 'QUEUED' check (status in ('QUEUED','SENT','DONE','FAILED','UNKNOWN','EXPIRED')),
  sent_at timestamptz,
  finished_at timestamptz,
  reason text check (length(reason) between 1 and 64),
  request_payload jsonb not null check (octet_length(request_payload::text) <= 2048),
  result_payload jsonb check (octet_length(result_payload::text) <= 2048),
  foreign key (dock_id,card_id) references public.dock_cards_simple(dock_id,card_id) on delete restrict,
  check (op <> 'CAP' or bill_id is not null),
  check (expires_at = created_at + interval '10 seconds'),
  check ((status in ('QUEUED','SENT')) = (finished_at is null)),
  check ((status in ('QUEUED','SENT')) = (result_payload is null)),
  check (status <> 'SENT' or sent_at is not null)
);
alter table public.dock_cards_simple add constraint dock_cards_simple_active_cap_fk
  foreign key (active_cap_command_id) references public.dock_commands_simple(command_id) on delete restrict;
create index dock_commands_simple_queue_idx on public.dock_commands_simple(status,command_order);
create index dock_commands_simple_bill_idx on public.dock_commands_simple(bill_id);
revoke all on public.dock_cards_simple, public.dock_commands_simple from public, anon, authenticated;
revoke all on sequence public.dock_commands_simple_command_order_seq from public, anon, authenticated;
alter table public.dock_cards_simple enable row level security;
alter table public.dock_commands_simple enable row level security;
grant select on public.dock_cards_simple, public.dock_commands_simple to authenticated;
create policy dock_cards_simple_read on public.dock_cards_simple for select to authenticated using (
  (select private.current_app_role()) in ('pos','admin') or
  ((select private.current_app_role()) is null and device_user_id = (select auth.uid())));
create policy dock_commands_simple_read on public.dock_commands_simple for select to authenticated using (
  (select private.current_app_role()) in ('pos','admin') or exists (
    select 1 from public.dock_cards_simple c where c.dock_id = dock_commands_simple.dock_id
      and c.card_id = dock_commands_simple.card_id and c.device_user_id = (select auth.uid())
      and (select private.current_app_role()) is null));

-- All writers serialize only their short SQL transaction on this dock advisory key.
-- Submit additionally takes command-ID -> bill -> progress BEFORE dock -> cards -> commands.
-- Other writers never lock business rows or command-ID keys. Cards are always locked by ID.
-- No transaction/lock survives the HTTP RPC; never hold a transaction across UART/network.
create function public.rpc_dock_simple_submit(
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
    select * into c from public.dock_cards_simple where dock_id = 'DOCK_01' and card_id = p_card_id for update;
    if not found then raise exception using errcode = '55000', message = 'DOCK_NOT_PROVISIONED'; end if;
    t := clock_timestamp();
    if p_op = 'CAP' then
      if c.current_bill_id is not null or c.needs_check or c.present <> 'PRESENT'
        or c.last_seen_at is null or c.last_seen_at < t - interval '5 seconds'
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
      update public.dock_cards_simple set current_bill_id = p_bill_id, active_cap_command_id = p_command_id, updated_at = t
        where dock_id = c.dock_id and card_id = c.card_id;
    end if;
  end if;
  return jsonb_build_object('code',code,'server_time',to_char(clock_timestamp() at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
    'command',jsonb_build_object('command_id',q.command_id,'command_order',q.command_order::text,'card_id',q.card_id,
      'op',q.op,'bill_id',q.bill_id,'status',q.status,'reason',q.reason));
end;
$$;

create function public.rpc_dock_simple_fetch() returns jsonb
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
        update public.dock_cards_simple set current_bill_id = null, active_cap_command_id = null, needs_check = false, updated_at = t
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
      'card_id',q.card_id,'op',q.op,'remaining_ms',greatest(0,least(10000,floor(extract(epoch from (q.expires_at - t))*1000)::integer)));
  end if;
  return jsonb_build_object('code',case when response is null then 'EMPTY' else 'OK' end,
    'server_time',to_char(clock_timestamp() at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),'command',response);
end;
$$;

create function public.rpc_dock_simple_report(p_status jsonb,p_results jsonb,p_returns jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  d text; t timestamptz; item jsonb; cid uuid; card integer; payload jsonb;
  q public.dock_commands_simple%rowtype;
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
      if jsonb_typeof(item) <> 'object' or not (item ?& array['card_id','present','rf_online','alarm','servo_busy','servo_calibrated','fault'])
        or item - array['card_id','present','rf_online','alarm','servo_busy','servo_calibrated','fault'] <> '{}'::jsonb
        or item->'card_id' not in ('1'::jsonb,'2'::jsonb)
        or item->>'present' not in ('UNKNOWN','PRESENT','ABSENT') or jsonb_typeof(item->'present') <> 'string'
        or jsonb_typeof(item->'rf_online') not in ('boolean','null')
        or item->>'alarm' not in ('UNKNOWN','OFF','ON') or jsonb_typeof(item->'alarm') <> 'string'
        or jsonb_typeof(item->'servo_busy') <> 'boolean' or jsonb_typeof(item->'servo_calibrated') <> 'boolean'
        or not (item->'fault' = 'null'::jsonb or (jsonb_typeof(item->'fault') = 'string' and length(item->>'fault') between 1 and 64))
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
    for item in select value from jsonb_array_elements(p_status->'cards') loop
      update public.dock_cards_simple set present = item->>'present', rf_online = (item->>'rf_online')::boolean,
        alarm = item->>'alarm', servo_busy = (item->>'servo_busy')::boolean, servo_calibrated = (item->>'servo_calibrated')::boolean,
        fault = item->>'fault', last_seen_at = t, updated_at = t where dock_id = d and card_id = (item->>'card_id')::integer;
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
      update public.dock_commands_simple set status = item->>'status', reason = item->>'reason', result_payload = payload,
        finished_at = t where command_id = cid;
      if q.op = 'CAP' then
        if item->>'status' = 'FAILED' then
          update public.dock_cards_simple set current_bill_id = null, active_cap_command_id = null, needs_check = false, updated_at = t
            where dock_id = d and card_id = q.card_id and active_cap_command_id = cid;
        elsif item->>'status' = 'UNKNOWN' then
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
    update public.dock_cards_simple c set current_bill_id = null, active_cap_command_id = null, needs_check = false,
      last_return_cap_id = cid, updated_at = t where c.dock_id = d and c.card_id = card and c.active_cap_command_id = cid
      and exists (select 1 from public.dock_commands_simple cmd where cmd.command_id = cid and cmd.dock_id = d
        and cmd.card_id = card and cmd.op = 'CAP' and cmd.sent_at is not null);
    ret := ret || jsonb_build_array(jsonb_build_object('card_id',card,'returned_cap_id',cid,'code',case when found then 'APPLIED' else 'STALE' end));
  end loop;
  return jsonb_build_object('code','OK','server_time',to_char(clock_timestamp() at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
    'results_ack',ack,'returns_ack',ret,'rejected_results',rejected);
end;
$$;

create function public.rpc_dock_simple_confirm_card(p_card_id integer,p_expected_cap_id uuid default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare c public.dock_cards_simple%rowtype; q public.dock_commands_simple%rowtype; t timestamptz;
begin
  perform private.require_role(array['pos','admin']);
  if p_card_id is null or p_card_id not in (1,2) then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_CARD';
  end if;
  perform pg_advisory_xact_lock(hashtextextended('dock-simple:DOCK_01',0));
  select * into c from public.dock_cards_simple where dock_id = 'DOCK_01' and card_id = p_card_id for update;
  if not found then raise exception using errcode = '55000', message = 'DOCK_NOT_PROVISIONED'; end if;
  if c.active_cap_command_id is distinct from p_expected_cap_id then
    raise exception using errcode = '55000', message = 'DOCK_CAP_CAS_MISMATCH';
  end if;
  t := clock_timestamp();
  if c.present <> 'PRESENT' or c.last_seen_at is null or c.last_seen_at < t - interval '5 seconds'
    or c.alarm <> 'OFF' or c.servo_busy then
    raise exception using errcode = '55000', message = 'DOCK_MANUAL_CHECK_NOT_SAFE';
  end if;
  if c.active_cap_command_id is not null then
    select * into q from public.dock_commands_simple where command_id = c.active_cap_command_id for update;
    if q.status not in ('UNKNOWN','DONE','SENT') or (q.status = 'SENT' and q.sent_at > t - interval '30 seconds') then
      raise exception using errcode = '55000', message = 'DOCK_CAP_STILL_IN_FLIGHT';
    end if;
    if q.status = 'SENT' then
      update public.dock_commands_simple set status = 'UNKNOWN', reason = 'MANUAL_CHECK', finished_at = t,
        result_payload = jsonb_build_object('status','UNKNOWN','reason','MANUAL_CHECK') where command_id = q.command_id;
    end if;
  end if;
  update public.dock_cards_simple set current_bill_id = null, active_cap_command_id = null, needs_check = false, updated_at = t
    where dock_id = c.dock_id and card_id = c.card_id returning * into c;
  return jsonb_build_object('code','OK','server_time',to_char(clock_timestamp() at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),'card',to_jsonb(c));
end;
$$;

revoke all on function public.rpc_dock_simple_submit(uuid,integer,text,uuid), public.rpc_dock_simple_fetch(),
  public.rpc_dock_simple_report(jsonb,jsonb,jsonb), public.rpc_dock_simple_confirm_card(integer,uuid) from public, anon, authenticated;
grant execute on function public.rpc_dock_simple_submit(uuid,integer,text,uuid), public.rpc_dock_simple_fetch(),
  public.rpc_dock_simple_report(jsonb,jsonb,jsonb), public.rpc_dock_simple_confirm_card(integer,uuid) to authenticated;
-- Historical definitions and rows remain untouched. No other legacy grant is changed.
revoke execute on function public.rpc_dock_start_session(jsonb), public.rpc_dock_attach_device(jsonb),
  public.rpc_dock_prepare_card(jsonb), public.rpc_dock_activate(jsonb), public.rpc_dock_create_command(jsonb),
  public.rpc_dock_owner_heartbeat(jsonb), public.rpc_dock_invalidate(jsonb), public.rpc_dock_fetch(jsonb),
  public.rpc_dock_report(jsonb) from authenticated;
commit;
