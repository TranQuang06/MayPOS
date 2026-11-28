-- LOCAL additive upgrade candidate. Its version is NOT evidence of hosted history/drift.
-- Review actual migration history, backup and grants before separately authorized deployment.
-- No business-table DDL/DML, publication changes, Auth creation or provisioning here.
begin;
set local lock_timeout = '5s';
set local statement_timeout = '60s';

-- Plain CREATE deliberately aborts on collisions rather than concealing an existing schema.
create sequence private.dock_epoch_seq as bigint minvalue 1 maxvalue 4294967295 no cycle;
revoke all on sequence private.dock_epoch_seq from public, anon, authenticated;

create table public.dock_state (
  dock_id text not null check (dock_id = 'DOCK_01'),
  card_id smallint not null check (card_id in (1,2)),
  device_user_id uuid not null references auth.users(id) on delete restrict,
  session_id uuid, java_boot_id uuid, esp_boot_id uuid, stm_boot_id uuid,
  epoch bigint not null default 0 check (epoch between 0 and 4294967295),
  session_phase text not null default 'LOCKED' check (session_phase in ('LOCKED','PREPARING','ACTIVE')),
  allocation bigint not null default 0 check (allocation between 0 and 4294967295),
  allocation_counter bigint not null default 0 check (allocation_counter between allocation and 4294967295),
  bill_id uuid references public.bill(id) on delete restrict,
  active_cap_id uuid,
  phase text not null default 'LOCKED' check (phase in ('LOCKED','AVAILABLE','RESERVED','OUT','RETURN_PENDING','UNKNOWN')),
  present text not null default 'UNKNOWN' check (present in ('UNKNOWN','PRESENT','ABSENT')),
  servo text not null default 'IDLE' check (servo in ('IDLE','PUSH','HOLD','RETRACT','SETTLE')),
  alarm text not null default 'UNKNOWN' check (alarm in ('UNKNOWN','STOPPED','RUNNING')),
  rf_link text not null default 'UNKNOWN' check (rf_link in ('UNKNOWN','UP','DOWN')),
  fault text check (length(fault) <= 64),
  state_revision bigint not null default 0 check (state_revision between 0 and 4294967295),
  last_seen_at timestamptz, updated_at timestamptz not null default clock_timestamp(), owner_seen_at timestamptz,
  pending_return_event_id uuid,
  pending_return_allocation bigint check (pending_return_allocation between 1 and 4294967295),
  release_confirmed boolean not null default false,
  last_return_event_id uuid,
  last_return_allocation bigint check (last_return_allocation between 1 and 4294967295),
  last_return_result text check (last_return_result in ('DA_GHI_NHAN','TU_CHOI')),
  awaiting_ready_revision bigint check (awaiting_ready_revision between 0 and 4294967295),
  prepare_request_id uuid,
  prepare_allocation bigint check (prepare_allocation between 1 and 4294967295),
  prepare_status text not null default 'NONE' check (prepare_status in ('NONE','PENDING','READY','UNKNOWN')),
  activate_requested boolean not null default false,
  -- Bounded technical receipts; never contain credentials, menu or payment snapshots.
  start_request_payload jsonb, start_receipt jsonb, physical_snapshot jsonb,
  prepare_result_payload jsonb, commit_result_payload jsonb,
  primary key (dock_id,card_id),
  check ((bill_id is null) = (active_cap_id is null)),
  check ((pending_return_event_id is null) = (pending_return_allocation is null)),
  check (phase <> 'AVAILABLE' or (present = 'PRESENT' and servo = 'IDLE' and bill_id is null
    and active_cap_id is null and pending_return_event_id is null and awaiting_ready_revision is null)),
  check (start_request_payload is null or octet_length(start_request_payload::text) <= 8192),
  check (start_receipt is null or octet_length(start_receipt::text) <= 16384),
  check (physical_snapshot is null or octet_length(physical_snapshot::text) <= 2048),
  check (prepare_result_payload is null or octet_length(prepare_result_payload::text) <= 2048),
  check (commit_result_payload is null or octet_length(commit_result_payload::text) <= 2048)
);
create unique index dock_state_open_bill_idx on public.dock_state(bill_id) where bill_id is not null;
create index dock_state_device_idx on public.dock_state(device_user_id);

create table public.dock_commands (
  command_id uuid primary key,
  command_order bigint generated always as identity unique,
  dock_id text not null, card_id smallint not null,
  session_id uuid not null, epoch bigint not null check (epoch between 1 and 4294967295),
  allocation bigint not null check (allocation between 1 and 4294967295),
  bill_id uuid not null references public.bill(id) on delete restrict,
  op text not null check (op in ('CAP_THE','GOI_THE','DUNG_THE')),
  return_event_id uuid,
  created_by uuid not null references auth.users(id) on delete restrict,
  created_at timestamptz not null, expires_at timestamptz not null,
  status text not null default 'PENDING' check (status in ('PENDING','CLAIMED','SUCCEEDED','REJECTED','UNKNOWN','EXPIRED','CANCELLED')),
  result_code text check (length(result_code) <= 32), reason text check (length(reason) <= 64),
  claimed_by_boot uuid, finished_at timestamptz,
  request_payload jsonb not null check (octet_length(request_payload::text) <= 2048),
  result_payload jsonb check (octet_length(result_payload::text) <= 2048),
  foreign key (dock_id,card_id) references public.dock_state(dock_id,card_id) on delete restrict,
  check ((op = 'CAP_THE') = (return_event_id is not null)),
  check (expires_at = created_at + interval '10 seconds'),
  check ((status in ('PENDING','CLAIMED')) = (finished_at is null)),
  check ((status in ('PENDING','CLAIMED')) = (result_payload is null))
);
alter table public.dock_state add constraint dock_state_active_cap_fk
  foreign key (active_cap_id) references public.dock_commands(command_id) on delete restrict;
create index dock_commands_bill_idx on public.dock_commands(bill_id);
create index dock_commands_poll_idx on public.dock_commands(dock_id,session_id,command_order)
  where status in ('PENDING','CLAIMED');
revoke all on public.dock_state, public.dock_commands from public, anon, authenticated;
revoke all on sequence public.dock_commands_command_order_seq from public, anon, authenticated;
alter table public.dock_state enable row level security;
alter table public.dock_commands enable row level security;
grant select on public.dock_state, public.dock_commands to authenticated;
create policy dock_state_read on public.dock_state for select to authenticated using (
  (select private.current_app_role()) in ('pos','admin') or device_user_id = (select auth.uid()));
create policy dock_commands_read on public.dock_commands for select to authenticated using (
  (select private.current_app_role()) in ('pos','admin') or exists (
    select 1 from public.dock_state s where s.dock_id = dock_commands.dock_id
      and s.card_id = dock_commands.card_id and s.device_user_id = (select auth.uid())));

create function private.dock_fields(p jsonb, required text[], optional text[] default array[]::text[]) returns void
language plpgsql set search_path = '' as $$
begin
  if p is null or jsonb_typeof(p) <> 'object' or not (p ?& required)
    or (p - (required || optional)) <> '{}'::jsonb then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_FIELDS';
  end if;
end;
$$;
create function private.dock_request(p jsonb, required text[]) returns void
language plpgsql set search_path = '' as $$
begin
  perform private.dock_fields(p, array['v'] || required);
  if p->'v' is distinct from '1'::jsonb or octet_length(p::text) > 8192 then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_VERSION_OR_SIZE';
  end if;
end;
$$;
create function private.dock_uuid(p jsonb, k text, nullable boolean default false) returns uuid
language plpgsql immutable set search_path = '' as $$
begin
  if nullable and p->k = 'null'::jsonb then return null; end if;
  if jsonb_typeof(p->k) is distinct from 'string'
    or (p->>k) !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
    or p->>k = '00000000-0000-0000-0000-000000000000' then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_UUID:' || k;
  end if;
  return (p->>k)::uuid;
end;
$$;
create function private.dock_uint(p jsonb, k text, minimum bigint default 0, maximum bigint default 4294967295) returns bigint
language plpgsql immutable set search_path = '' as $$
declare n numeric;
begin
  if jsonb_typeof(p->k) is distinct from 'number' or (p->>k) !~ '^[0-9]+$' then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_INTEGER:' || k;
  end if;
  n := (p->>k)::numeric;
  if n < minimum or n > maximum then
    raise exception using errcode = '22023', message = 'DOCK_INTEGER_RANGE:' || k;
  end if;
  return n::bigint;
end;
$$;
create function private.dock_enum(p jsonb, k text, allowed text[]) returns text
language plpgsql immutable set search_path = '' as $$
begin
  if jsonb_typeof(p->k) is distinct from 'string' or not coalesce(p->>k = any(allowed), false) then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_ENUM:' || k;
  end if;
  return p->>k;
end;
$$;
create function private.dock_response(code text) returns jsonb
language sql volatile set search_path = '' as $$
  select jsonb_build_object('v',1,'code',code,'server_time',to_char(clock_timestamp() at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.US"Z"'))
$$;
create function private.dock_cards(d text) returns jsonb
language sql stable security definer set search_path = '' as $$
  select coalesce(jsonb_agg(to_jsonb(s) - array['start_request_payload','start_receipt','physical_snapshot',
    'prepare_result_payload','commit_result_payload'] order by s.card_id),'[]'::jsonb)
  from public.dock_state s where s.dock_id = d
$$;
create function private.dock_command_json(c public.dock_commands) returns jsonb
language sql immutable set search_path = '' as $$
  select to_jsonb(c) || jsonb_build_object('command_order',c.command_order::text)
$$;
create function private.dock_device() returns text
language plpgsql stable security definer set search_path = '' as $$
declare d text;
begin
  if auth.uid() is null or private.current_app_role() is not null then
    raise exception using errcode = '42501', message = 'DOCK_DEVICE_FORBIDDEN';
  end if;
  select min(dock_id) into d from public.dock_state where device_user_id = auth.uid()
    having count(*) = 2 and count(distinct dock_id) = 1;
  if d is null then raise exception using errcode = '42501', message = 'DOCK_DEVICE_FORBIDDEN'; end if;
  return d;
end;
$$;
-- All callers lock bill -> progress (when read), then card 1 -> 2, then commands.
-- No routine taking these card locks subsequently locks a business row.
create function private.dock_lock(d text) returns public.dock_state
language plpgsql security definer set search_path = '' as $$
declare a public.dock_state; b public.dock_state;
begin
  perform 1 from public.dock_state where dock_id = d order by card_id for update;
  select * into a from public.dock_state where dock_id = d and card_id = 1;
  select * into b from public.dock_state where dock_id = d and card_id = 2;
  if a.dock_id is null or b.dock_id is null then
    raise exception using errcode = '55000', message = 'DOCK_NOT_PROVISIONED';
  end if;
  if row(a.device_user_id,a.session_id,a.java_boot_id,a.esp_boot_id,a.stm_boot_id,a.epoch,a.session_phase,
      a.owner_seen_at,a.state_revision,a.activate_requested,a.start_request_payload,a.start_receipt,a.physical_snapshot,a.commit_result_payload)
    is distinct from row(b.device_user_id,b.session_id,b.java_boot_id,b.esp_boot_id,b.stm_boot_id,b.epoch,b.session_phase,
      b.owner_seen_at,b.state_revision,b.activate_requested,b.start_request_payload,b.start_receipt,b.physical_snapshot,b.commit_result_payload) then
    raise exception using errcode = '55000', message = 'DOCK_INCONSISTENT_STATE';
  end if;
  return a;
end;
$$;
create function private.dock_lock_session(d text, why text) returns void
language plpgsql security definer set search_path = '' as $$
begin
  update public.dock_commands set status = case when status = 'PENDING' then 'CANCELLED' else 'UNKNOWN' end,
    result_code = case when status = 'PENDING' then 'TU_CHOI' else 'CHUA_RO_KET_QUA' end,
    reason = why, finished_at = clock_timestamp(),
    result_payload = jsonb_build_object('source','SESSION_INVALIDATION','reason',why,'previous_status',status)
    where dock_id = d and status in ('PENDING','CLAIMED');
  update public.dock_state set session_phase = 'LOCKED',
    phase = case when bill_id is not null or pending_return_event_id is not null then 'UNKNOWN' else 'LOCKED' end,
    alarm = 'UNKNOWN', fault = why, activate_requested = false,
    prepare_status = case when prepare_status = 'PENDING' then 'UNKNOWN' else prepare_status end,
    updated_at = clock_timestamp() where dock_id = d;
end;
$$;
create function private.dock_owner(s public.dock_state, p jsonb) returns void
language plpgsql set search_path = '' as $$
begin
  if s.session_id is distinct from private.dock_uuid(p,'session_id')
    or s.java_boot_id is distinct from private.dock_uuid(p,'java_boot_id') then
    raise exception using errcode = '55000', message = 'DOCK_NOT_SESSION_OWNER';
  end if;
end;
$$;
create function private.dock_lease(s public.dock_state) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
  if s.session_phase = 'LOCKED' then return false; end if;
  if s.owner_seen_at is null or s.owner_seen_at < clock_timestamp() - interval '10 seconds' then
    perform private.dock_lock_session(s.dock_id,'OWNER_EXPIRED');
    return false;
  end if;
  return true;
end;
$$;

create function public.rpc_dock_start_session(p_request jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare s public.dock_state; c public.dock_state; e jsonb; prior jsonb; response jsonb; sid uuid; boot uuid; ep bigint; i integer := 0;
begin
  perform private.require_role(array['pos','admin']);
  perform private.dock_request(p_request,array['request_id','java_boot_id','dock_id','acknowledged_manual_check','expected_cards']);
  sid := private.dock_uuid(p_request,'request_id'); boot := private.dock_uuid(p_request,'java_boot_id');
  if p_request->'dock_id' is distinct from '"DOCK_01"'::jsonb
    or p_request->'acknowledged_manual_check' is distinct from 'true'::jsonb
    or jsonb_typeof(p_request->'expected_cards') is distinct from 'array'
    or jsonb_array_length(p_request->'expected_cards') <> 2 then
    raise exception using errcode = '22023', message = 'DOCK_MANUAL_CHECK_REQUIRED';
  end if;
  for e in select value from jsonb_array_elements(p_request->'expected_cards') loop
    i := i + 1;
    perform private.dock_fields(e,array['card_id','bill_id','allocation','state_revision','session_id']);
    if private.dock_uint(e,'card_id',1,2) <> i then raise exception using errcode = '22023', message = 'DOCK_EXPECTED_CARD_ORDER'; end if;
    perform private.dock_uuid(e,'bill_id',true); perform private.dock_uuid(e,'session_id',true);
    perform private.dock_uint(e,'allocation'); perform private.dock_uint(e,'state_revision');
  end loop;
  s := private.dock_lock('DOCK_01');
  if s.session_id = sid then
    if s.start_request_payload is distinct from p_request then
      raise exception using errcode = '22023', message = 'DOCK_SESSION_REQUEST_CONFLICT';
    end if;
    return s.start_receipt->'response';
  end if;
  for e in select value from jsonb_array_elements(p_request->'expected_cards') loop
    select * into c from public.dock_state where dock_id = s.dock_id and card_id = (e->>'card_id')::smallint;
    if row(c.bill_id,c.allocation,c.state_revision,c.session_id) is distinct from
      row(private.dock_uuid(e,'bill_id',true),private.dock_uint(e,'allocation'),private.dock_uint(e,'state_revision'),private.dock_uuid(e,'session_id',true)) then
      raise exception using errcode = '55000', message = 'DOCK_MANUAL_SNAPSHOT_CHANGED';
    end if;
  end loop;
  -- Retain only the latest start receipt, not an unbounded recovery history.
  -- A known retired session UUID cannot be repurposed by changing its expected-card payload.
  if exists (select 1 from jsonb_array_elements(coalesce(s.start_receipt->'prior_cards','[]'::jsonb)) e
    where e.value->>'session_id' = sid::text) then
    raise exception using errcode = '22023', message = 'DOCK_RETIRED_SESSION_ID';
  end if;
  prior := private.dock_cards(s.dock_id);
  perform private.dock_lock_session(s.dock_id,'MANUAL_RESTART');
  ep := nextval('private.dock_epoch_seq'::regclass);
  update public.dock_state set session_id = sid, java_boot_id = boot, esp_boot_id = null, stm_boot_id = null,
    epoch = ep, session_phase = 'PREPARING', allocation = 0, allocation_counter = 0, bill_id = null, active_cap_id = null,
    phase = 'LOCKED', present = 'UNKNOWN', servo = 'IDLE', alarm = 'UNKNOWN', rf_link = 'UNKNOWN', fault = null,
    state_revision = 0, last_seen_at = null, owner_seen_at = statement_timestamp(), updated_at = clock_timestamp(),
    pending_return_event_id = null, pending_return_allocation = null, release_confirmed = false,
    awaiting_ready_revision = null, prepare_request_id = null, prepare_allocation = null, prepare_status = 'NONE',
    activate_requested = false, physical_snapshot = null, prepare_result_payload = null, commit_result_payload = null,
    start_request_payload = p_request, start_receipt = null where dock_id = s.dock_id;
  response := private.dock_response('PREPARING') || jsonb_build_object('session_id',sid,'epoch',ep,'cards',private.dock_cards(s.dock_id));
  update public.dock_state set start_receipt = jsonb_build_object('response',response,'prior_cards',prior) where dock_id = s.dock_id;
  return response;
end;
$$;

create function public.rpc_dock_attach_device(p_request jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare d text; s public.dock_state; sid uuid; eb uuid; sb uuid;
begin
  d := private.dock_device();
  perform private.dock_request(p_request,array['session_id','esp_boot_id','stm_boot_id']);
  sid := private.dock_uuid(p_request,'session_id'); eb := private.dock_uuid(p_request,'esp_boot_id'); sb := private.dock_uuid(p_request,'stm_boot_id');
  s := private.dock_lock(d);
  if s.session_id is distinct from sid then raise exception using errcode = '55000', message = 'DOCK_STALE_SESSION'; end if;
  if not private.dock_lease(s) then return private.dock_response('LOCKED'); end if;
  if s.session_phase <> 'PREPARING' or (s.esp_boot_id is not null and row(s.esp_boot_id,s.stm_boot_id) is distinct from row(eb,sb)) then
    perform private.dock_lock_session(d,'BOOT_CHANGED'); return private.dock_response('LOCKED');
  end if;
  update public.dock_state set esp_boot_id = eb, stm_boot_id = sb, updated_at = clock_timestamp() where dock_id = d;
  return private.dock_response('ATTACHED') || jsonb_build_object('session_id',sid,'epoch',s.epoch,
    'allocation_counters',(select jsonb_agg(allocation_counter order by card_id) from public.dock_state where dock_id = d));
end;
$$;

create function public.rpc_dock_prepare_card(p_request jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare s public.dock_state; c public.dock_state; card smallint; rid uuid;
begin
  perform private.require_role(array['pos','admin']);
  perform private.dock_request(p_request,array['session_id','java_boot_id','card_id','request_id']);
  card := private.dock_uint(p_request,'card_id',1,2)::smallint; rid := private.dock_uuid(p_request,'request_id');
  s := private.dock_lock('DOCK_01'); perform private.dock_owner(s,p_request);
  select * into c from public.dock_state where dock_id = s.dock_id and card_id = card;
  if c.prepare_request_id = rid then
    return private.dock_response(case when c.prepare_status = 'READY' then 'READY' else 'PREPARING' end)
      || jsonb_build_object('card_id',card,'allocation',c.prepare_allocation,'request_id',rid);
  end if;
  if not private.dock_lease(s) then return private.dock_response('LOCKED'); end if;
  if s.session_phase <> 'PREPARING' or c.prepare_request_id is not null or s.activate_requested
    or exists (select 1 from public.dock_state where dock_id = s.dock_id and prepare_request_id = rid)
    or c.allocation_counter = 4294967295 then
    raise exception using errcode = '55000', message = 'DOCK_NOT_PREPARABLE';
  end if;
  update public.dock_state set allocation_counter = allocation_counter + 1, allocation = allocation_counter + 1,
    prepare_allocation = allocation_counter + 1, prepare_request_id = rid, prepare_status = 'PENDING',
    updated_at = clock_timestamp() where dock_id = s.dock_id and card_id = card returning * into c;
  return private.dock_response('PREPARING') || jsonb_build_object('card_id',card,'allocation',c.prepare_allocation,'request_id',rid);
end;
$$;

create function public.rpc_dock_activate(p_request jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare s public.dock_state;
begin
  perform private.require_role(array['pos','admin']);
  perform private.dock_request(p_request,array['session_id','java_boot_id']);
  s := private.dock_lock('DOCK_01'); perform private.dock_owner(s,p_request);
  if not private.dock_lease(s) then return private.dock_response('LOCKED'); end if;
  if s.session_phase = 'ACTIVE' then return private.dock_response('ACTIVE'); end if;
  if s.session_phase <> 'PREPARING' or s.esp_boot_id is null or s.stm_boot_id is null
    or exists (select 1 from public.dock_state where dock_id = s.dock_id and
      (prepare_status <> 'READY' or present <> 'PRESENT' or servo <> 'IDLE' or alarm <> 'STOPPED'
       or rf_link <> 'UP' or last_seen_at is null or last_seen_at < clock_timestamp() - interval '10 seconds'
       or state_revision < (prepare_result_payload->>'state_revision')::bigint)) then
    raise exception using errcode = '55000', message = 'DOCK_NOT_READY';
  end if;
  update public.dock_state set activate_requested = true, updated_at = clock_timestamp() where dock_id = s.dock_id;
  return private.dock_response('ACTIVATING');
end;
$$;

create function public.rpc_dock_create_command(p_request jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare s public.dock_state; c public.dock_state; cmd public.dock_commands; b public.bill; t public.tien_trinh_bep;
  cid uuid; bid uuid; sid uuid; jb uuid; card smallint; operation text; a bigint; stamp timestamptz;
begin
  perform private.require_role(array['pos','admin']);
  operation := private.dock_enum(p_request,'op',array['CAP_THE','GOI_THE','DUNG_THE']);
  perform private.dock_request(p_request,array['command_id','session_id','java_boot_id','card_id','bill_id','op']
    || case when operation = 'CAP_THE' then array[]::text[] else array['allocation'] end);
  cid := private.dock_uuid(p_request,'command_id'); bid := private.dock_uuid(p_request,'bill_id');
  sid := private.dock_uuid(p_request,'session_id'); jb := private.dock_uuid(p_request,'java_boot_id');
  card := private.dock_uint(p_request,'card_id',1,2)::smallint;
  if operation <> 'CAP_THE' then a := private.dock_uint(p_request,'allocation',1); end if;
  -- Serialize duplicate IDs even when malicious/conflicting requests choose different bills.
  perform pg_advisory_xact_lock(hashtextextended('dock-command:' || cid::text,0));
  select * into cmd from public.dock_commands where command_id = cid;
  if found then
    if cmd.request_payload is distinct from p_request then raise exception using errcode = '22023', message = 'DOCK_COMMAND_CONFLICT'; end if;
    return private.dock_response('EXISTING') || jsonb_build_object('command',private.dock_command_json(cmd));
  end if;
  select * into b from public.bill where id = bid for update;
  if not found then raise exception using errcode = '55000', message = 'DOCK_BILL_NOT_FOUND'; end if;
  select * into t from public.tien_trinh_bep where id_bill = bid for update;
  if not found then raise exception using errcode = '55000', message = 'DOCK_PROGRESS_NOT_FOUND'; end if;
  s := private.dock_lock('DOCK_01'); perform private.dock_owner(s,p_request);
  if not private.dock_lease(s) then return private.dock_response('LOCKED'); end if;
  select * into c from public.dock_state where dock_id = s.dock_id and card_id = card;
  if s.session_phase <> 'ACTIVE' or exists (select 1 from public.dock_state where dock_id = s.dock_id
    and (last_seen_at is null or last_seen_at < clock_timestamp() - interval '10 seconds')) then
    raise exception using errcode = '55000', message = 'DOCK_NOT_ACTIVE_OR_FRESH';
  end if;
  if operation = 'CAP_THE' then
    if b.trang_thai not in ('DA_THANH_TOAN','BEP_DA_XONG') or b.thanh_toan_luc is null
      or t.bep_nhan_luc is null or t.ket_thuc_luc is not null or c.phase <> 'AVAILABLE'
      or c.present <> 'PRESENT' or c.servo <> 'IDLE' or c.alarm <> 'STOPPED' or c.rf_link <> 'UP'
      or c.bill_id is not null or c.awaiting_ready_revision is not null or c.pending_return_event_id is not null
      or c.allocation_counter = 4294967295
      or exists (select 1 from public.dock_state where bill_id = bid) then
      raise exception using errcode = '55000', message = 'DOCK_CAP_NOT_ALLOWED';
    end if;
    a := c.allocation_counter + 1;
  else
    if c.bill_id is distinct from bid or c.allocation <> a or c.phase <> 'OUT' or c.pending_return_event_id is not null
      or c.present <> 'ABSENT' or c.servo <> 'IDLE' then
      raise exception using errcode = '55000', message = 'DOCK_ALLOCATION_NOT_OUT';
    end if;
    if operation = 'GOI_THE' and (t.bep_xong_luc is null or t.ket_thuc_luc is not null
      or b.trang_thai <> 'BEP_DA_XONG' or c.alarm <> 'STOPPED'
      or exists (select 1 from public.dock_commands where dock_id = s.dock_id and card_id = card
        and session_id = sid and allocation = a and status in ('PENDING','CLAIMED') and op in ('GOI_THE','DUNG_THE'))) then
      raise exception using errcode = '55000', message = 'DOCK_CALL_NOT_ALLOWED';
    end if;
    if operation = 'DUNG_THE' and (not (c.alarm in ('UNKNOWN','RUNNING')
      or exists (select 1 from public.dock_commands where dock_id = s.dock_id and card_id = card
        and session_id = sid and allocation = a and op = 'GOI_THE' and status in ('PENDING','CLAIMED','UNKNOWN')))
      or exists (select 1 from public.dock_commands where dock_id = s.dock_id and card_id = card
        and session_id = sid and allocation = a and op = 'DUNG_THE' and status in ('PENDING','CLAIMED'))) then
      raise exception using errcode = '55000', message = 'DOCK_STOP_NOT_ALLOWED';
    end if;
    if operation = 'DUNG_THE' then
      update public.dock_commands set status = 'CANCELLED', result_code = 'TU_CHOI', reason = 'STOP_SUPERSEDED',
        finished_at = clock_timestamp(), result_payload = jsonb_build_object('source','STOP_SUPERSEDED')
        where dock_id = s.dock_id and card_id = card and session_id = sid and allocation = a and op = 'GOI_THE' and status = 'PENDING';
    end if;
  end if;
  stamp := clock_timestamp();
  insert into public.dock_commands(command_id,dock_id,card_id,session_id,epoch,allocation,bill_id,op,return_event_id,
    created_by,created_at,expires_at,request_payload)
    values(cid,s.dock_id,card,sid,s.epoch,a,bid,operation,case when operation = 'CAP_THE' then gen_random_uuid() else null end,
      auth.uid(),stamp,stamp + interval '10 seconds',p_request) returning * into cmd;
  if operation = 'CAP_THE' then
    update public.dock_state set allocation = a, allocation_counter = a, bill_id = bid, active_cap_id = cid,
      phase = 'RESERVED', release_confirmed = false, updated_at = stamp where dock_id = s.dock_id and card_id = card;
  end if;
  return private.dock_response('QUEUED') || jsonb_build_object('command',private.dock_command_json(cmd));
end;
$$;

create function public.rpc_dock_owner_heartbeat(p_request jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare s public.dock_state;
begin
  perform private.require_role(array['pos','admin']);
  perform private.dock_request(p_request,array['session_id','java_boot_id']);
  s := private.dock_lock('DOCK_01'); perform private.dock_owner(s,p_request);
  if not private.dock_lease(s) then return private.dock_response('LOCKED'); end if;
  update public.dock_state set owner_seen_at = statement_timestamp(), updated_at = clock_timestamp() where dock_id = s.dock_id;
  return private.dock_response('OK');
end;
$$;

create function public.rpc_dock_invalidate(p_request jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare s public.dock_state; d text; why text; sid uuid;
begin
  if private.current_app_role() in ('pos','admin') then
    perform private.require_role(array['pos','admin']);
    perform private.dock_request(p_request,array['session_id','reason','java_boot_id']);
    d := 'DOCK_01'; s := private.dock_lock(d); perform private.dock_owner(s,p_request);
  else
    d := private.dock_device();
    perform private.dock_request(p_request,array['session_id','reason','esp_boot_id','stm_boot_id']);
    s := private.dock_lock(d); sid := private.dock_uuid(p_request,'session_id');
    if s.session_id is distinct from sid or s.esp_boot_id is distinct from private.dock_uuid(p_request,'esp_boot_id')
      or s.stm_boot_id is distinct from private.dock_uuid(p_request,'stm_boot_id') then
      raise exception using errcode = '55000', message = 'DOCK_STALE_SESSION_OR_BOOT';
    end if;
  end if;
  if jsonb_typeof(p_request->'reason') is distinct from 'string' or length(p_request->>'reason') not between 1 and 64 then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_REASON';
  end if;
  why := p_request->>'reason'; perform private.dock_lock_session(d,why);
  return private.dock_response('LOCKED');
end;
$$;

create function public.rpc_dock_fetch(p_request jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare d text; s public.dock_state; c public.dock_state; cmd public.dock_commands; sid uuid; eb uuid; sb uuid;
  commands jsonb := '[]'; recovery jsonb := '[]'; acks jsonb := '[]'; matched boolean;
begin
  d := private.dock_device();
  perform private.dock_request(p_request,array['session_id','esp_boot_id','stm_boot_id']);
  sid := private.dock_uuid(p_request,'session_id',true); eb := private.dock_uuid(p_request,'esp_boot_id'); sb := private.dock_uuid(p_request,'stm_boot_id',true);
  s := private.dock_lock(d);
  perform private.dock_lease(s);
  select * into s from public.dock_state where dock_id = d and card_id = 1;
  matched := sid is not null and sb is not null and row(s.session_id,s.esp_boot_id,s.stm_boot_id) is not distinct from row(sid,eb,sb);
  if s.session_phase = 'ACTIVE' and not matched then
    perform private.dock_lock_session(d,'BOOT_CHANGED'); s.session_phase := 'LOCKED';
  end if;
  if matched and s.session_phase <> 'LOCKED' then
    if s.session_phase = 'PREPARING' then
      for c in select * from public.dock_state where dock_id = d and prepare_status = 'PENDING' order by card_id loop
        recovery := recovery || jsonb_build_array(jsonb_build_object('request_id',c.prepare_request_id,'action','ENROLL','card_id',c.card_id,'allocation',c.prepare_allocation));
      end loop;
      if s.activate_requested and s.commit_result_payload is null then
        recovery := recovery || jsonb_build_array(jsonb_build_object('request_id',s.session_id,'action','COMMIT_READY','card_id',0,'allocation',0));
      end if;
    else
      -- PENDING expiry is safe only because no device ever claimed it. CLAIMED never expires here.
      for cmd in select * from public.dock_commands where dock_id = d and session_id = sid
        and status = 'PENDING' and expires_at <= clock_timestamp() order by command_order for update loop
        update public.dock_commands set status = 'EXPIRED', result_code = 'TU_CHOI', reason = 'EXPIRED',
          finished_at = clock_timestamp(), result_payload = jsonb_build_object('source','UNCLAIMED_EXPIRY') where command_id = cmd.command_id;
        if cmd.op = 'CAP_THE' then
          update public.dock_state set bill_id = null, active_cap_id = null,
            phase = case when present = 'PRESENT' and servo = 'IDLE' and alarm = 'STOPPED' and rf_link = 'UP'
              and physical_snapshot->'cards'->(card_id - 1)->>'phase' = 'AVAILABLE'
              then 'AVAILABLE' else 'UNKNOWN' end, updated_at = clock_timestamp()
            where dock_id = d and card_id = cmd.card_id and active_cap_id = cmd.command_id and phase = 'RESERVED';
        end if;
      end loop;
      for cmd in select * from public.dock_commands where dock_id = d and session_id = sid
        and (status = 'PENDING' or (status = 'CLAIMED' and claimed_by_boot = eb))
        order by case when op = 'DUNG_THE' then 0 else 1 end, command_order limit 4 for update loop
        if cmd.status = 'PENDING' then
          update public.dock_commands set status = 'CLAIMED', claimed_by_boot = eb where command_id = cmd.command_id;
        end if;
        commands := commands || jsonb_build_array(jsonb_build_object('command_id',cmd.command_id,'command_order',cmd.command_order::text,
          'card_id',cmd.card_id,'op',cmd.op,'epoch',cmd.epoch,'allocation',cmd.allocation,'return_event_id',cmd.return_event_id,
          'remaining_ms',greatest(0,least(10000,floor(extract(epoch from (cmd.expires_at - clock_timestamp())) * 1000)))::integer));
      end loop;
    end if;
  end if;
  if matched then
    select coalesce(jsonb_agg(jsonb_build_object('event_id',last_return_event_id,'card_id',card_id,
      'allocation',last_return_allocation,'code',last_return_result) order by card_id),'[]'::jsonb)
      into acks from public.dock_state where dock_id = d and last_return_event_id is not null;
  end if;
  return private.dock_response(s.session_phase) || jsonb_build_object('dock_id',d,'session_id',s.session_id,'epoch',s.epoch,
    'allocation_counters',(select jsonb_agg(allocation_counter order by card_id) from public.dock_state where dock_id = d),
    'commands',commands,'recovery',recovery,'return_acks',acks);
end;
$$;

create function private.dock_result(p jsonb, recovery boolean default false) returns void
language plpgsql set search_path = '' as $$
begin
  if recovery then
    perform private.dock_fields(p,array['request_id','action','card_id','allocation','result_code','reason','state_revision']);
    perform private.dock_uuid(p,'request_id');
    perform private.dock_enum(p,'action',array['ENROLL','COMMIT_READY']);
    if p->>'action' = 'COMMIT_READY' then
      perform private.dock_uint(p,'card_id',0,0); perform private.dock_uint(p,'allocation',0,0);
    else
      perform private.dock_uint(p,'card_id',1,2); perform private.dock_uint(p,'allocation',1);
    end if;
    perform private.dock_enum(p,'result_code',array['THANH_CONG','TU_CHOI','CHUA_RO_KET_QUA']);
  else
    perform private.dock_fields(p,array['command_id','card_id','allocation','result_code','reason','state_revision']);
    perform private.dock_uuid(p,'command_id'); perform private.dock_uint(p,'card_id',1,2); perform private.dock_uint(p,'allocation',1);
    perform private.dock_enum(p,'result_code',array['THANH_CONG','TU_CHOI','CHUA_RO_KET_QUA','DA_KICH_HOAT','DANG_RUNG','DA_DUNG']);
  end if;
  perform private.dock_uint(p,'state_revision');
  perform private.dock_enum(p,'reason',array['NONE','SESSION','ALLOCATION','EXPIRED','BUSY','NO_CARD','RF_UNKNOWN','SENSOR_TIMEOUT',
    'CONFLICT','LOCKED','BUTTON','NOT_CALIBRATED','STALE','RETURN_PENDING']);
end;
$$;

create function public.rpc_dock_report(p_request jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare d text; s public.dock_state; c public.dock_state; cmd public.dock_commands;
  sid uuid; eb uuid; sb uuid; item jsonb; snap jsonb; phys jsonb; rev bigint; n integer; card smallint;
  receipt jsonb; ack text; eid uuid; a bigint; result text; action text;
  acks jsonb := '[]'; results_ack jsonb := '[]'; recovery_ack jsonb := '[]'; valid_session boolean;
begin
  d := private.dock_device();
  perform private.dock_request(p_request,array['session_id','esp_boot_id','stm_boot_id','results','snapshot','return_events','recovery_results']);
  sid := private.dock_uuid(p_request,'session_id'); eb := private.dock_uuid(p_request,'esp_boot_id'); sb := private.dock_uuid(p_request,'stm_boot_id');
  if jsonb_typeof(p_request->'results') is distinct from 'array' or jsonb_typeof(p_request->'return_events') is distinct from 'array'
    or jsonb_typeof(p_request->'recovery_results') is distinct from 'array' then
    raise exception using errcode = '22023', message = 'DOCK_INVALID_REPORT_ARRAYS';
  end if;
  if jsonb_array_length(p_request->'results') > 4 or jsonb_array_length(p_request->'return_events') > 2
    or jsonb_array_length(p_request->'recovery_results') > 2 then
    raise exception using errcode = '22023', message = 'DOCK_REPORT_LIMIT';
  end if;
  for item in select value from jsonb_array_elements(p_request->'results') loop perform private.dock_result(item); end loop;
  for item in select value from jsonb_array_elements(p_request->'recovery_results') loop perform private.dock_result(item,true); end loop;
  for item in select value from jsonb_array_elements(p_request->'return_events') loop
    perform private.dock_fields(item,array['event_id','card_id','allocation','release_confirmed','state_revision']);
    perform private.dock_uuid(item,'event_id'); perform private.dock_uint(item,'card_id',1,2);
    perform private.dock_uint(item,'allocation',1); perform private.dock_uint(item,'state_revision');
    if jsonb_typeof(item->'release_confirmed') is distinct from 'boolean' then
      raise exception using errcode = '22023', message = 'DOCK_INVALID_RELEASE';
    end if;
  end loop;
  snap := p_request->'snapshot';
  if snap <> 'null'::jsonb then
    perform private.dock_fields(snap,array['state_revision','cards']); rev := private.dock_uint(snap,'state_revision');
    if jsonb_typeof(snap->'cards') is distinct from 'array' or jsonb_array_length(snap->'cards') <> 2 then
      raise exception using errcode = '22023', message = 'DOCK_INVALID_SNAPSHOT';
    end if;
    n := 0;
    for item in select value from jsonb_array_elements(snap->'cards') loop
      n := n + 1;
      perform private.dock_fields(item,array['card_id','allocation','phase','present','servo','alarm','rf_link','rf_watermark','fault']);
      if private.dock_uint(item,'card_id',1,2) <> n then raise exception using errcode = '22023', message = 'DOCK_SNAPSHOT_CARD_ORDER'; end if;
      perform private.dock_uint(item,'allocation'); perform private.dock_uint(item,'rf_watermark',0,65535);
      perform private.dock_enum(item,'phase',array['LOCKED','AVAILABLE','RESERVED','OUT','RETURN_PENDING','UNKNOWN']);
      perform private.dock_enum(item,'present',array['UNKNOWN','PRESENT','ABSENT']);
      perform private.dock_enum(item,'servo',array['IDLE','PUSH','HOLD','RETRACT','SETTLE']);
      perform private.dock_enum(item,'alarm',array['UNKNOWN','STOPPED','RUNNING']);
      perform private.dock_enum(item,'rf_link',array['UNKNOWN','UP','DOWN']);
      if item->'fault' <> 'null'::jsonb then
        perform private.dock_enum(item,'fault',array['NONE','SESSION','ALLOCATION','EXPIRED','BUSY','NO_CARD','RF_UNKNOWN','SENSOR_TIMEOUT',
          'CONFLICT','LOCKED','BUTTON','NOT_CALIBRATED','STALE','RETURN_PENDING']);
      end if;
      if item->>'phase' = 'AVAILABLE' and (item->>'present' <> 'PRESENT' or item->>'servo' <> 'IDLE' or item->>'alarm' <> 'STOPPED') then
        raise exception using errcode = '22023', message = 'DOCK_INVALID_AVAILABLE_SNAPSHOT';
      end if;
    end loop;
  end if;
  s := private.dock_lock(d);
  valid_session := row(s.session_id,s.esp_boot_id,s.stm_boot_id) is not distinct from row(sid,eb,sb);
  if valid_session then
    perform private.dock_lease(s);
    select * into s from public.dock_state where dock_id = d and card_id = 1;
  end if;
  -- An old report can read final receipts, never mutate a new session/allocation.
  if not valid_session or s.session_phase = 'LOCKED' then
    for item in select value from jsonb_array_elements(p_request->'results') loop
      select * into cmd from public.dock_commands where command_id = (item->>'command_id')::uuid and dock_id = d
        and session_id = sid and card_id = (item->>'card_id')::smallint and allocation = (item->>'allocation')::bigint;
      if found and cmd.result_payload = item then results_ack := results_ack || jsonb_build_array(cmd.command_id); end if;
    end loop;
    for item in select value from jsonb_array_elements(p_request->'return_events') loop
      select * into c from public.dock_state where dock_id = d and card_id = (item->>'card_id')::smallint;
      if c.last_return_event_id = (item->>'event_id')::uuid and c.last_return_allocation = (item->>'allocation')::bigint then
        acks := acks || jsonb_build_array(jsonb_build_object('event_id',c.last_return_event_id,'card_id',c.card_id,
          'allocation',c.last_return_allocation,'code',c.last_return_result));
      end if;
    end loop;
    return private.dock_response('LOCKED') || jsonb_build_object('return_acks',acks,'results_ack',results_ack,'recovery_ack',recovery_ack);
  end if;
  if snap <> 'null'::jsonb then
    if rev = s.state_revision and s.physical_snapshot is not null and s.physical_snapshot <> snap then
      raise exception using errcode = '22023', message = 'DOCK_REVISION_CONFLICT';
    end if;
    if rev >= s.state_revision then
      for phys in select value from jsonb_array_elements(snap->'cards') loop
        card := (phys->>'card_id')::smallint;
        select * into c from public.dock_state where dock_id = d and card_id = card;
        if (phys->>'allocation')::bigint > c.allocation_counter then
          raise exception using errcode = '22023', message = 'DOCK_SNAPSHOT_UNALLOCATED';
        end if;
        if (phys->>'allocation')::bigint <> c.allocation
          and (phys->>'allocation')::bigint is distinct from
            (c.physical_snapshot->'cards'->(card - 1)->>'allocation')::bigint then
          raise exception using errcode = '22023', message = 'DOCK_SNAPSHOT_ALLOCATION';
        end if;
        -- A definitive pre-effect refusal may precede its safe physical snapshot.
        -- Match the command receipt, not the physical RF allocation: refusal leaves RF unchanged.
        if c.active_cap_id is not null and phys->>'phase' = 'AVAILABLE'
          and phys->>'present' = 'PRESENT' and phys->>'servo' = 'IDLE'
          and phys->>'alarm' = 'STOPPED' and phys->>'rf_link' = 'UP' then
          select * into cmd from public.dock_commands where command_id = c.active_cap_id;
          if cmd.status = 'REJECTED' and cmd.result_code = 'TU_CHOI' and cmd.allocation = c.allocation
            and cmd.session_id = sid and cmd.claimed_by_boot = eb
            and rev >= (cmd.result_payload->>'state_revision')::bigint then
            update public.dock_state set phase = 'AVAILABLE', bill_id = null, active_cap_id = null,
              present = 'PRESENT', servo = 'IDLE', alarm = 'STOPPED', rf_link = 'UP', fault = null,
              updated_at = clock_timestamp() where dock_id = d and card_id = card returning * into c;
          end if;
        end if;
        -- Observe real sensors while RESERVED, even before STM accepts the new allocation.
        -- These physical observations never release the server-owned reservation.
        if c.allocation = (phys->>'allocation')::bigint or c.phase in ('RESERVED','AVAILABLE') then
          update public.dock_state set present = phys->>'present', servo = phys->>'servo', alarm = phys->>'alarm',
            rf_link = phys->>'rf_link', fault = nullif(phys->>'fault','NONE'),
            phase = case
              when c.awaiting_ready_revision is not null and rev > c.awaiting_ready_revision
                and phys->>'phase' = 'AVAILABLE' and phys->>'present' = 'PRESENT' and phys->>'servo' = 'IDLE'
                and phys->>'alarm' = 'STOPPED' and c.last_return_result = 'DA_GHI_NHAN' then 'AVAILABLE'
              when c.phase in ('RESERVED','UNKNOWN','LOCKED') then c.phase
              when c.phase = 'AVAILABLE' and phys->>'phase' <> 'AVAILABLE' then 'UNKNOWN'
              when c.phase = 'OUT' and phys->>'phase' in ('OUT','RETURN_PENDING','UNKNOWN') then phys->>'phase'
              else c.phase end,
            pending_return_event_id = case when c.awaiting_ready_revision is not null and rev > c.awaiting_ready_revision
                and phys->>'phase' = 'AVAILABLE' and c.last_return_result = 'DA_GHI_NHAN' then null else c.pending_return_event_id end,
            pending_return_allocation = case when c.awaiting_ready_revision is not null and rev > c.awaiting_ready_revision
                and phys->>'phase' = 'AVAILABLE' and c.last_return_result = 'DA_GHI_NHAN' then null else c.pending_return_allocation end,
            awaiting_ready_revision = case when c.awaiting_ready_revision is not null and rev > c.awaiting_ready_revision
                and phys->>'phase' = 'AVAILABLE' and c.last_return_result = 'DA_GHI_NHAN' then null else c.awaiting_ready_revision end
            where dock_id = d and card_id = card;
        end if;
      end loop;
      update public.dock_state set state_revision = rev, physical_snapshot = snap, last_seen_at = clock_timestamp(),
        updated_at = clock_timestamp() where dock_id = d;
    end if;
  end if;
  for item in select value from jsonb_array_elements(p_request->'results') loop
    select * into cmd from public.dock_commands where command_id = (item->>'command_id')::uuid for update;
    if not found or cmd.dock_id <> d or cmd.session_id <> sid or cmd.card_id <> (item->>'card_id')::smallint
      or cmd.allocation <> (item->>'allocation')::bigint or cmd.claimed_by_boot is distinct from eb then
      raise exception using errcode = '55000', message = 'DOCK_RESULT_IDENTITY';
    end if;
    if cmd.result_payload is not null then
      if cmd.result_payload <> item then raise exception using errcode = '22023', message = 'DOCK_RESULT_CONFLICT'; end if;
      results_ack := results_ack || jsonb_build_array(cmd.command_id); continue;
    end if;
    result := item->>'result_code';
    if (cmd.op = 'CAP_THE' and result not in ('THANH_CONG','TU_CHOI','CHUA_RO_KET_QUA'))
      or (cmd.op = 'GOI_THE' and result not in ('DA_KICH_HOAT','DANG_RUNG','TU_CHOI','CHUA_RO_KET_QUA'))
      or (cmd.op = 'DUNG_THE' and result not in ('DA_DUNG','TU_CHOI','CHUA_RO_KET_QUA')) then
      raise exception using errcode = '22023', message = 'DOCK_RESULT_OP_CONFLICT';
    end if;
    update public.dock_commands set status = case result when 'TU_CHOI' then 'REJECTED' when 'CHUA_RO_KET_QUA' then 'UNKNOWN' else 'SUCCEEDED' end,
      result_code = result, reason = item->>'reason', result_payload = item, finished_at = clock_timestamp() where command_id = cmd.command_id;
    select * into c from public.dock_state where dock_id = d and card_id = cmd.card_id;
    if c.allocation = cmd.allocation and c.bill_id = cmd.bill_id and c.pending_return_event_id is null then
      if cmd.op = 'CAP_THE' and c.active_cap_id = cmd.command_id then
        if result = 'THANH_CONG' then
          update public.dock_state set phase = case when phase = 'RESERVED' then 'OUT' else phase end,
            updated_at = clock_timestamp() where dock_id = d and card_id = cmd.card_id;
        elsif result = 'TU_CHOI'
          and c.physical_snapshot->'cards'->(c.card_id - 1)->>'phase' = 'AVAILABLE'
          and c.physical_snapshot->'cards'->(c.card_id - 1)->>'present' = 'PRESENT'
          and c.physical_snapshot->'cards'->(c.card_id - 1)->>'servo' = 'IDLE'
          and c.physical_snapshot->'cards'->(c.card_id - 1)->>'alarm' = 'STOPPED'
          and c.physical_snapshot->'cards'->(c.card_id - 1)->>'rf_link' = 'UP'
          and c.state_revision >= (item->>'state_revision')::bigint then
          update public.dock_state set phase = 'AVAILABLE', bill_id = null, active_cap_id = null,
            present = 'PRESENT', servo = 'IDLE', alarm = 'STOPPED', rf_link = 'UP',
            updated_at = clock_timestamp() where dock_id = d and card_id = cmd.card_id;
        else
          update public.dock_state set phase = 'UNKNOWN', alarm = 'UNKNOWN', fault = item->>'reason',
            updated_at = clock_timestamp() where dock_id = d and card_id = cmd.card_id;
        end if;
      end if;
      -- Alarm comes ONLY from monotonic snapshots, never delayed CALL/STOP receipts.
    end if;
    results_ack := results_ack || jsonb_build_array(cmd.command_id);
  end loop;
  for item in select value from jsonb_array_elements(p_request->'recovery_results') loop
    action := item->>'action'; result := item->>'result_code';
    if action = 'ENROLL' then
      card := (item->>'card_id')::smallint;
      select * into c from public.dock_state where dock_id = d and card_id = card;
      if c.prepare_request_id is distinct from (item->>'request_id')::uuid or c.prepare_allocation <> (item->>'allocation')::bigint then
        raise exception using errcode = '55000', message = 'DOCK_RECOVERY_IDENTITY';
      end if;
      receipt := c.prepare_result_payload;
      if receipt is null then
        if s.session_phase <> 'PREPARING' then raise exception using errcode = '55000', message = 'DOCK_NOT_PREPARING'; end if;
        update public.dock_state set prepare_result_payload = item,
          prepare_status = case when result = 'THANH_CONG' then 'READY' else 'UNKNOWN' end,
          updated_at = clock_timestamp() where dock_id = d and card_id = card;
      elsif receipt <> item then raise exception using errcode = '22023', message = 'DOCK_RECOVERY_CONFLICT';
      end if;
    else
      if (item->>'request_id')::uuid <> sid or not s.activate_requested then
        raise exception using errcode = '55000', message = 'DOCK_COMMIT_IDENTITY';
      end if;
      receipt := s.commit_result_payload;
      if receipt is null then
        update public.dock_state set commit_result_payload = item, updated_at = clock_timestamp() where dock_id = d;
        s.commit_result_payload := item;
        if result <> 'THANH_CONG' then perform private.dock_lock_session(d,'COMMIT_FAILED'); end if;
      elsif receipt <> item then raise exception using errcode = '22023', message = 'DOCK_RECOVERY_CONFLICT';
      end if;
    end if;
    recovery_ack := recovery_ack || jsonb_build_array((item->>'request_id')::uuid);
  end loop;
  select * into s from public.dock_state where dock_id = d and card_id = 1;
  if s.session_phase = 'PREPARING' and s.activate_requested and s.commit_result_payload->>'result_code' = 'THANH_CONG'
    and not exists (select 1 from public.dock_state where dock_id = d and (prepare_status <> 'READY'
      or present <> 'PRESENT' or servo <> 'IDLE' or alarm <> 'STOPPED' or rf_link <> 'UP'
      or state_revision < (s.commit_result_payload->>'state_revision')::bigint
      or physical_snapshot->'cards'->(card_id - 1)->>'phase' <> 'AVAILABLE'
      or (physical_snapshot->'cards'->(card_id - 1)->>'allocation')::bigint <> allocation)) then
    update public.dock_state set session_phase = 'ACTIVE', phase = 'AVAILABLE', updated_at = clock_timestamp() where dock_id = d;
  end if;
  for item in select value from jsonb_array_elements(p_request->'return_events') loop
    card := (item->>'card_id')::smallint; eid := (item->>'event_id')::uuid; a := (item->>'allocation')::bigint;
    select * into c from public.dock_state where dock_id = d and card_id = card;
    ack := null;
    -- Dedup before current allocation: the last successful return remains replayable after next CAP.
    if c.last_return_event_id = eid then
      if c.last_return_allocation = a then ack := c.last_return_result; else ack := 'TU_CHOI'; end if;
    else
      select * into cmd from public.dock_commands where command_id = c.active_cap_id;
      if c.allocation <> a or c.bill_id is null or cmd.return_event_id is distinct from eid
        or c.phase not in ('OUT','RETURN_PENDING')
        or (c.pending_return_event_id is not null and c.pending_return_event_id <> eid) then
        ack := 'TU_CHOI';
        if c.allocation = a and c.bill_id is not null then
          update public.dock_state set phase = 'UNKNOWN', fault = 'CONFLICT', updated_at = clock_timestamp()
            where dock_id = d and card_id = card;
        end if;
      else
        update public.dock_state set phase = 'RETURN_PENDING', pending_return_event_id = eid,
          pending_return_allocation = a, release_confirmed = release_confirmed or (item->>'release_confirmed')::boolean,
          updated_at = clock_timestamp() where dock_id = d and card_id = card;
        -- Persist identity immediately; a delayed snapshot cannot cause loss of the pending event.
        -- Successful ACK still requires correlated physical phase, revision and STOPPED release proof.
        if (item->>'release_confirmed')::boolean and c.present = 'PRESENT' and c.servo = 'IDLE'
          and c.alarm = 'STOPPED' and c.rf_link = 'UP'
          and c.physical_snapshot->'cards'->(card - 1)->>'phase' = 'RETURN_PENDING'
          and (c.physical_snapshot->'cards'->(card - 1)->>'allocation')::bigint = a
          and c.state_revision >= (item->>'state_revision')::bigint then
          ack := 'DA_GHI_NHAN';
          update public.dock_state set bill_id = null, active_cap_id = null,
            last_return_event_id = eid, last_return_allocation = a, last_return_result = ack,
            awaiting_ready_revision = greatest(c.state_revision,(item->>'state_revision')::bigint),
            updated_at = clock_timestamp() where dock_id = d and card_id = card;
          -- Claimed commands keep waiting for their actual immutable device receipt.
          -- A delayed result is stored but cannot touch the cleared/new allocation mapping.
          update public.dock_commands set status = 'CANCELLED', result_code = 'TU_CHOI', reason = 'RETURN_PENDING',
            result_payload = jsonb_build_object('source','RETURN_SUPERSEDED'), finished_at = clock_timestamp()
            where dock_id = d and card_id = card and session_id = sid and allocation = a and status = 'PENDING';
        end if;
      end if;
    end if;
    if ack is not null then
      acks := acks || jsonb_build_array(jsonb_build_object('event_id',eid,'card_id',card,'allocation',a,'code',ack));
    end if;
  end loop;
  select * into s from public.dock_state where dock_id = d and card_id = 1;
  return private.dock_response(case when s.session_phase = 'LOCKED' then 'LOCKED' else 'OK' end)
    || jsonb_build_object('return_acks',acks,'results_ack',results_ack,'recovery_ack',recovery_ack);
end;
$$;

-- Helpers are owner-only. Never grant ALL FUNCTIONS: baseline helpers/grants stay untouched.
revoke all on function private.dock_fields(jsonb,text[],text[]), private.dock_request(jsonb,text[]),
  private.dock_uuid(jsonb,text,boolean), private.dock_uint(jsonb,text,bigint,bigint), private.dock_enum(jsonb,text,text[]),
  private.dock_response(text), private.dock_cards(text), private.dock_command_json(public.dock_commands),
  private.dock_device(), private.dock_lock(text), private.dock_lock_session(text,text),
  private.dock_owner(public.dock_state,jsonb), private.dock_lease(public.dock_state), private.dock_result(jsonb,boolean)
  from public, anon, authenticated;
revoke all on function public.rpc_dock_start_session(jsonb), public.rpc_dock_attach_device(jsonb),
  public.rpc_dock_prepare_card(jsonb), public.rpc_dock_activate(jsonb), public.rpc_dock_create_command(jsonb),
  public.rpc_dock_owner_heartbeat(jsonb), public.rpc_dock_invalidate(jsonb), public.rpc_dock_fetch(jsonb), public.rpc_dock_report(jsonb)
  from public, anon, authenticated;
grant execute on function public.rpc_dock_start_session(jsonb), public.rpc_dock_attach_device(jsonb),
  public.rpc_dock_prepare_card(jsonb), public.rpc_dock_activate(jsonb), public.rpc_dock_create_command(jsonb),
  public.rpc_dock_owner_heartbeat(jsonb), public.rpc_dock_invalidate(jsonb), public.rpc_dock_fetch(jsonb), public.rpc_dock_report(jsonb)
  to authenticated;
commit;
