-- Forward-only upgrade after 202611190002_dock_pickup.sql.
-- Replace only the report body; preserve all rows, function identity/ACL, RLS and publications.
begin;

create or replace function public.rpc_dock_simple_report(p_status jsonb,p_results jsonb,p_returns jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  d text; t timestamptz; item jsonb; cid uuid; card integer; payload jsonb;
  q public.dock_commands_simple%rowtype;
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
    -- Capture only pickup proof already persisted before this report, under the dock/card locks.
    -- A nonnull device pickup still describes a take, not a confirmed return/reset snapshot.
    -- Only fresh PRESENT/idle with JSON-null device proof can reconcile prior cloud proof.
    select coalesce(array_agg(c.active_cap_command_id), '{}'::uuid[]) into return_caps
      from public.dock_cards_simple c
      join jsonb_array_elements(p_status->'cards') observation on c.card_id = (observation->>'card_id')::integer
      where c.dock_id = d and c.picked_up_cap_id = c.active_cap_command_id
        and observation->>'present' = 'PRESENT' and observation->'servo_busy' = 'false'::jsonb
        and observation->'picked_up_cap_id' = 'null'::jsonb
        and exists (select 1 from public.dock_commands_simple cmd where cmd.command_id = c.active_cap_command_id
          and cmd.dock_id = d and cmd.card_id = c.card_id and cmd.op = 'CAP' and cmd.sent_at is not null);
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
      update public.dock_commands_simple set status = item->>'status', reason = item->>'reason', result_payload = payload,
        finished_at = t where command_id = cid;
      if q.op = 'CAP' then
        if item->>'status' = 'FAILED' then
          update public.dock_cards_simple set current_bill_id = null, active_cap_command_id = null, picked_up_cap_id = null, needs_check = false, updated_at = t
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
