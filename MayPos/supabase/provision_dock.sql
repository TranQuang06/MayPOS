-- ADMIN-ONLY psql script, NOT Dashboard SQL Editor syntax and NOT a migration.
-- Separately authorize hosted apply/provision after drift/backup review. Never supply secrets here.
-- Stop ALL old dock app/firmware clients first. Review unresolved legacy CAPs and physically
-- reconcile them before explicitly listing their UUIDs; this script does NOT erase old mappings.
-- Inspect first (read-only):
--   select card_id,bill_id,active_cap_id,phase from public.dock_state;
--   select command_id,status from public.dock_commands where op='CAP_THE';
-- psql "$APPROVED_DATABASE_URL" -X -v ON_ERROR_STOP=1 \
--   -v device_user_id=<reviewed-existing-auth-uuid> -v old_clients_stopped=true \
--   -v reconciled_legacy_cap_ids='["<each-unresolved-cap-uuid>"]' -f provision_dock.sql
-- Use reconciled_legacy_cap_ids='[]' ONLY when the guarded query finds none.
-- Reuse an existing dedicated device Auth user if appropriate; never add it to app_roles.
\set ON_ERROR_STOP on
\if :{?device_user_id}
\else
  \echo 'Required: device_user_id'
  \quit 2
\endif
\if :{?old_clients_stopped}
\else
  \echo 'Required: old_clients_stopped=true after stopping old clients'
  \quit 2
\endif
\if :{?reconciled_legacy_cap_ids}
\else
  \echo 'Required: reconciled_legacy_cap_ids JSON array after physical reconciliation'
  \quit 2
\endif
begin;
set local lock_timeout = '5s';
set local statement_timeout = '60s';
select set_config('dock.provision_device_user_id', :'device_user_id', true);
select set_config('dock.old_clients_stopped', :'old_clients_stopped', true);
select set_config('dock.reconciled_legacy_cap_ids', :'reconciled_legacy_cap_ids', true);
select pg_advisory_xact_lock(hashtextextended('dock-simple:DOCK_01',0));
-- Prevent a legacy writer during the final check. Operator authorization still requires
-- stopping old binaries before migration; this transaction cannot stop hardware already running.
lock table public.dock_state, public.dock_commands in share mode;
do $$
declare
  u uuid := current_setting('dock.provision_device_user_id')::uuid;
  reviewed jsonb := current_setting('dock.reconciled_legacy_cap_ids')::jsonb;
  unresolved jsonb;
begin
  if current_setting('dock.old_clients_stopped') <> 'true' then
    raise exception 'Stop old clients before cutover';
  end if;
  if u = '00000000-0000-0000-0000-000000000000'::uuid
    or not exists (select 1 from auth.users where id = u) then
    raise exception 'Dedicated existing Auth user required';
  end if;
  if exists (select 1 from private.app_roles where user_id = u) then
    raise exception 'Device account must NOT have an app_roles entry';
  end if;
  select coalesce(jsonb_agg(id order by id),'[]'::jsonb) into unresolved from (
    select active_cap_id as id from public.dock_state where active_cap_id is not null
    union
    select command_id from public.dock_commands where op = 'CAP_THE' and status in ('PENDING','CLAIMED','UNKNOWN')
  ) s;
  if jsonb_typeof(reviewed) <> 'array' or exists (
    select 1 from jsonb_array_elements(reviewed) x where jsonb_typeof(x) <> 'string'
      or x #>> '{}' !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
  ) then raise exception 'Expected canonical UUID array for reconciled legacy CAPs'; end if;
  if reviewed <> unresolved and
    (select coalesce(jsonb_agg(x order by x),'[]'::jsonb) from jsonb_array_elements(reviewed) x) <> unresolved then
    raise exception 'Unresolved legacy CAP set differs: physically review every CAP and provide exact IDs';
  end if;
  if exists (select 1 from public.dock_cards_simple) or exists (select 1 from public.dock_commands_simple) then
    raise exception 'Simple dock already provisioned; no reassignment or reset permitted';
  end if;
  insert into public.dock_cards_simple(dock_id,card_id,device_user_id)
    values ('DOCK_01',1,u),('DOCK_01',2,u);
end;
$$;
commit;
