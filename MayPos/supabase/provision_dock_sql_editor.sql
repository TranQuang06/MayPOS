-- ADMIN SQL Editor script, NOT a migration. Run the whole file once.
-- Approved 20/11/2026: add two rows for this device; backup waived for this step.
-- Operator confirmed old dock clients stopped and no unresolved legacy CAPs.
-- Refuse changed conditions; never overwrite, reset, or delete existing data.
begin;
set local lock_timeout = '5s';
set local statement_timeout = '60s';
select pg_advisory_xact_lock(hashtextextended('dock-simple:DOCK_01',0));
lock table public.dock_state, public.dock_commands in share mode;
lock table public.dock_cards_simple, public.dock_commands_simple in share row exclusive mode;

do $$
declare
  u constant uuid := '06bdc5cd-5920-483e-a24d-cab2b662f5d8';
begin
  if not exists (
    select 1 from auth.users where id = u and lower(email) = 'dock@gmail.com'
  ) then
    raise exception 'Expected existing dedicated Auth UID/email not found';
  end if;
  if exists (select 1 from private.app_roles where user_id = u) then
    raise exception 'Device account must NOT have an app_roles entry';
  end if;
  if not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'dock_cards_simple'
      and column_name = 'picked_up_cap_id'
  ) then
    raise exception 'Pickup migration 202611190002 is required before provisioning';
  end if;
  if exists (select 1 from public.dock_state where active_cap_id is not null)
    or exists (
      select 1 from public.dock_commands
      where op = 'CAP_THE' and status in ('PENDING','CLAIMED','UNKNOWN')
    ) then
    raise exception 'Legacy CAP requires physical review; provisioning aborted';
  end if;
  if exists (select 1 from public.dock_cards_simple)
    or exists (select 1 from public.dock_commands_simple) then
    raise exception 'Simple dock is not empty; no reassignment or reset permitted';
  end if;
  insert into public.dock_cards_simple(dock_id,card_id,device_user_id)
    values ('DOCK_01',1,u),('DOCK_01',2,u);
end;
$$;
commit;

-- Expected: two rows, present=UNKNOWN; bill/CAP/snapshot/proof all NULL.
select dock_id, card_id, device_user_id, present, current_bill_id,
       active_cap_command_id, last_seen_at, picked_up_cap_id
from public.dock_cards_simple
where dock_id = 'DOCK_01'
order by card_id;
