begin;

create view public.dock_card_status with (security_invoker = true) as
select dock_id, card_id, current_bill_id, active_cap_command_id, picked_up_cap_id,
  needs_check, present, rf_online, alarm, servo_busy, servo_calibrated,
  last_seen_at, fault, last_return_cap_id,
  (extract(epoch from (statement_timestamp() - last_seen_at)) * 1000000)::bigint as age_us
from public.dock_cards_simple;

revoke all on public.dock_card_status from public, anon, authenticated;
grant select on public.dock_card_status to authenticated;
  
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

create or replace function public.rpc_dock_simple_confirm_card(p_card_id integer,p_expected_cap_id uuid default null) returns jsonb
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
  if c.present <> 'PRESENT' or c.last_seen_at is null or c.last_seen_at not between t - interval '5 seconds' and t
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
  update public.dock_cards_simple set current_bill_id = null, active_cap_command_id = null, picked_up_cap_id = null, needs_check = false, updated_at = t
    where dock_id = c.dock_id and card_id = c.card_id returning * into c;
  return jsonb_build_object('code','OK','server_time',to_char(clock_timestamp() at time zone 'UTC','YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),'card',to_jsonb(c));
end;
$$;

commit;
