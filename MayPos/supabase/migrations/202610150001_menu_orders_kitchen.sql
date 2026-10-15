-- Fresh installation only. Supabase supplies auth.users, auth.uid() and API roles.
-- Do not substitute local test Auth objects in a hosted project.
begin;

create schema if not exists private;
revoke all on schema private from public, anon, authenticated;
grant usage on schema private to authenticated;

create table private.app_roles (
  user_id uuid primary key references auth.users(id) on delete cascade,
  role text not null check (role in ('pos', 'kitchen', 'admin'))
);
alter table private.app_roles enable row level security;
revoke all on private.app_roles from public, anon, authenticated;

create function private.current_app_role() returns text
language sql stable security definer set search_path = ''
as $$ select r.role from private.app_roles r where r.user_id = (select auth.uid()) $$;
revoke all on function private.current_app_role() from public, anon, authenticated;
grant execute on function private.current_app_role() to authenticated;

create function private.require_role(p_roles text[]) returns void
language plpgsql stable security definer set search_path = ''
as $$
begin
  if not coalesce(private.current_app_role() = any(p_roles), false) then
    raise exception using errcode = '42501', message = 'APP_ROLE_FORBIDDEN';
  end if;
end;
$$;
revoke all on function private.require_role(text[]) from public, anon, authenticated;

create table public.danh_muc_mon (
  id uuid primary key default gen_random_uuid(),
  ten text not null check (length(btrim(ten)) between 1 and 200),
  thu_tu integer not null default 0 check (thu_tu >= 0),
  tao_luc timestamptz not null default now(),
  cap_nhat_luc timestamptz not null default now()
);
create table public.mon (
  ma_mon text primary key check (length(btrim(ma_mon)) between 1 and 64),
  id_danh_muc uuid not null references public.danh_muc_mon(id) on delete restrict,
  ten text not null check (length(btrim(ten)) between 1 and 200),
  gia numeric(12,0) not null check (gia >= 0),
  anh text check (length(anh) <= 2048),
  hien boolean not null default true,
  tao_luc timestamptz not null default now(),
  cap_nhat_luc timestamptz not null default now()
);
create index mon_danh_muc_idx on public.mon(id_danh_muc);
create sequence private.ma_don_seq as bigint;
revoke all on sequence private.ma_don_seq from public, anon, authenticated;
create table public.bill (
  id uuid primary key default gen_random_uuid(),
  ma_xac_nhan uuid not null unique,
  ma_don text not null unique,
  ghi_chu text not null default '' check (length(ghi_chu) <= 2000),
  tong_tien numeric(12,0) not null check (tong_tien >= 0),
  ma_the integer check (ma_the > 0),
  trang_thai text not null check (trang_thai in
    ('CHO_THANH_TOAN', 'DA_THANH_TOAN', 'BEP_DA_XONG', 'HOAN_TAT', 'DA_HUY')),
  tao_luc timestamptz not null default now(),
  cap_nhat_luc timestamptz not null default now(),
  thanh_toan_luc timestamptz,
  hoan_tat_luc timestamptz,
  huy_luc timestamptz,
  check (hoan_tat_luc is null or trang_thai = 'HOAN_TAT'),
  check (huy_luc is null or trang_thai = 'DA_HUY')
);
create index bill_thanh_toan_luc_idx on public.bill(thanh_toan_luc desc, id);
create table public.chi_tiet_bill (
  id uuid primary key default gen_random_uuid(),
  id_bill uuid not null references public.bill(id) on delete restrict,
  ma_mon text not null check (length(btrim(ma_mon)) between 1 and 64),
  ten_mon text not null check (length(btrim(ten_mon)) between 1 and 200),
  don_gia numeric(12,0) not null check (don_gia >= 0),
  so_luong integer not null check (so_luong between 1 and 9999),
  unique (id_bill, ma_mon)
);
create table public.tien_trinh_bep (
  id uuid primary key default gen_random_uuid(),
  id_bill uuid not null unique references public.bill(id) on delete restrict,
  ma_don text not null unique,
  ma_the integer check (ma_the > 0),
  bep_nhan_luc timestamptz,
  bep_xong_luc timestamptz,
  ket_thuc_luc timestamptz,
  phien_ban bigint not null default 1 check (phien_ban > 0),
  check (bep_xong_luc is null or (bep_nhan_luc is not null and bep_xong_luc >= bep_nhan_luc)),
  check (ket_thuc_luc is null or (bep_xong_luc is not null and ket_thuc_luc >= bep_xong_luc))
);
create index tien_trinh_bep_active_idx on public.tien_trinh_bep(ma_don) where ket_thuc_luc is null;

alter table public.danh_muc_mon enable row level security;
alter table public.mon enable row level security;
alter table public.bill enable row level security;
alter table public.chi_tiet_bill enable row level security;
alter table public.tien_trinh_bep enable row level security;
revoke all on public.danh_muc_mon, public.mon, public.bill,
  public.chi_tiet_bill, public.tien_trinh_bep from public, anon, authenticated;
grant select on public.danh_muc_mon, public.mon, public.bill,
  public.chi_tiet_bill, public.tien_trinh_bep to authenticated;
create policy pos_read on public.danh_muc_mon for select to authenticated
  using ((select private.current_app_role()) in ('pos', 'admin'));
create policy pos_read on public.mon for select to authenticated
  using ((select private.current_app_role()) in ('pos', 'admin'));
create policy pos_read on public.bill for select to authenticated
  using ((select private.current_app_role()) in ('pos', 'admin'));
create policy pos_read on public.chi_tiet_bill for select to authenticated
  using ((select private.current_app_role()) in ('pos', 'admin'));
-- Ended rows remain readable so subscribers can observe completion updates.
create policy approved_read on public.tien_trinh_bep for select to authenticated
  using ((select private.current_app_role()) in ('pos', 'admin', 'kitchen'));

create function private.payment_result(p_id uuid) returns jsonb
language sql stable security definer set search_path = ''
as $$
  select jsonb_build_object(
    'id_bill', b.id, 'ma_xac_nhan', b.ma_xac_nhan, 'ma_don', b.ma_don,
    'ghi_chu', b.ghi_chu, 'tong_tien', b.tong_tien, 'ma_the', b.ma_the,
    'tao_luc', b.tao_luc, 'thanh_toan_luc', b.thanh_toan_luc,
    'mon', (select jsonb_agg(jsonb_build_object('ma_mon', d.ma_mon,
      'ten_mon', d.ten_mon, 'don_gia', d.don_gia, 'so_luong', d.so_luong)
      order by d.ma_mon collate "C") from public.chi_tiet_bill d where d.id_bill = b.id))
  from public.bill b where b.id = p_id
$$;
revoke all on function private.payment_result(uuid) from public, anon, authenticated;

create function public.rpc_xac_nhan_thanh_toan(
  p_ma_xac_nhan uuid, p_mon jsonb, p_ghi_chu text default '', p_ma_the integer default null
) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare
  v_item jsonb;
  v_items jsonb;
  v_price numeric;
  v_count numeric;
  v_total numeric := 0;
  v_bill public.bill%rowtype;
  v_result jsonb;
  v_time timestamptz;
  v_sequence text;
begin
  perform private.require_role(array['pos', 'admin']);
  if p_ma_xac_nhan is null or p_mon is null or jsonb_typeof(p_mon) <> 'array' then
    raise exception using errcode = '22023', message = 'INVALID_PAYMENT_INPUT';
  end if;
  if jsonb_array_length(p_mon) not between 1 and 200
    or p_ghi_chu is null or length(p_ghi_chu) > 2000
    or (p_ma_the is not null and p_ma_the <= 0) then
    raise exception using errcode = '22023', message = 'INVALID_PAYMENT_INPUT';
  end if;
  for v_item in select value from jsonb_array_elements(p_mon) loop
    if jsonb_typeof(v_item) <> 'object'
      or not (v_item ?& array['ma_mon', 'ten_mon', 'don_gia', 'so_luong'])
      or (v_item - array['ma_mon', 'ten_mon', 'don_gia', 'so_luong']) <> '{}'::jsonb
      or jsonb_typeof(v_item->'ma_mon') <> 'string'
      or jsonb_typeof(v_item->'ten_mon') <> 'string'
      or jsonb_typeof(v_item->'don_gia') <> 'number'
      or jsonb_typeof(v_item->'so_luong') <> 'number' then
      raise exception using errcode = '22023', message = 'INVALID_ITEM_FIELDS';
    end if;
    if length(v_item->>'ma_mon') not between 1 and 64
      or btrim(v_item->>'ma_mon') = ''
      or length(v_item->>'ten_mon') not between 1 and 200
      or btrim(v_item->>'ten_mon') = '' then
      raise exception using errcode = '22023', message = 'INVALID_ITEM_TEXT';
    end if;
    v_price := (v_item->>'don_gia')::numeric;
    v_count := (v_item->>'so_luong')::numeric;
    if v_price < 0 or v_price > 999999999999 or v_price <> trunc(v_price)
      or v_count < 1 or v_count > 9999 or v_count <> trunc(v_count) then
      raise exception using errcode = '22023', message = 'INVALID_ITEM_AMOUNT';
    end if;
    v_total := v_total + v_price * v_count;
  end loop;
  if v_total > 999999999999 then
    raise exception using errcode = '22023', message = 'TOTAL_OUT_OF_RANGE';
  end if;
  if (select count(distinct value->>'ma_mon') from jsonb_array_elements(p_mon))
      <> jsonb_array_length(p_mon) then
    raise exception using errcode = '22023', message = 'DUPLICATE_ITEM_CODE';
  end if;
  select jsonb_agg(jsonb_build_object('ma_mon', value->>'ma_mon',
    'ten_mon', value->>'ten_mon', 'don_gia', (value->>'don_gia')::numeric,
    'so_luong', (value->>'so_luong')::integer) order by (value->>'ma_mon') collate "C")
    into v_items from jsonb_array_elements(p_mon);
  -- Serialize only matching confirmation IDs; hash collisions merely serialize unrelated requests.
  perform pg_advisory_xact_lock(hashtextextended(p_ma_xac_nhan::text, 0));
  select * into v_bill from public.bill where ma_xac_nhan = p_ma_xac_nhan;
  if found then
    v_result := private.payment_result(v_bill.id);
    if v_result->'mon' <> v_items or v_bill.ghi_chu <> p_ghi_chu
      or v_bill.ma_the is distinct from p_ma_the then
      raise exception using errcode = '22023', message = 'CONFIRMATION_PAYLOAD_CONFLICT';
    end if;
    return v_result;
  end if;
  v_time := clock_timestamp();
  v_sequence := nextval('private.ma_don_seq'::regclass)::text;
  insert into public.bill(ma_xac_nhan, ma_don, ghi_chu, tong_tien, ma_the, trang_thai,
    tao_luc, cap_nhat_luc, thanh_toan_luc)
  values (p_ma_xac_nhan,
    'DH' || to_char(v_time at time zone 'Asia/Ho_Chi_Minh', 'YYYYMMDD') || '-' ||
      lpad(v_sequence, greatest(4, length(v_sequence)), '0'),
    p_ghi_chu, v_total, p_ma_the, 'DA_THANH_TOAN', v_time, v_time, v_time)
  returning * into v_bill;
  insert into public.chi_tiet_bill(id_bill, ma_mon, ten_mon, don_gia, so_luong)
    select v_bill.id, value->>'ma_mon', value->>'ten_mon',
      (value->>'don_gia')::numeric, (value->>'so_luong')::integer
    from jsonb_array_elements(v_items);
  insert into public.tien_trinh_bep(id_bill, ma_don, ma_the)
    values (v_bill.id, v_bill.ma_don, v_bill.ma_the);
  return private.payment_result(v_bill.id);
end;
$$;

create function public.rpc_doc_don_bep(p_ma_don text default null) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare v_result jsonb;
begin
  perform private.require_role(array['pos', 'admin', 'kitchen']);
  select coalesce(jsonb_agg(jsonb_build_object(
    'ma_don', b.ma_don, 'ma_the', b.ma_the, 'ghi_chu', b.ghi_chu,
    'trang_thai', b.trang_thai, 'thanh_toan_luc', b.thanh_toan_luc,
    'bep_nhan_luc', t.bep_nhan_luc, 'bep_xong_luc', t.bep_xong_luc,
    'ket_thuc_luc', t.ket_thuc_luc, 'phien_ban', t.phien_ban,
    'mon', (select jsonb_agg(jsonb_build_object('ma_mon', d.ma_mon,
      'ten_mon', d.ten_mon, 'so_luong', d.so_luong) order by d.ma_mon collate "C")
      from public.chi_tiet_bill d where d.id_bill = b.id))
    order by b.thanh_toan_luc, b.ma_don), '[]'::jsonb)
  into v_result from public.bill b join public.tien_trinh_bep t on t.id_bill = b.id
  where (p_ma_don is null and t.ket_thuc_luc is null)
     or (p_ma_don is not null and b.ma_don = p_ma_don);
  return v_result;
end;
$$;

create function public.rpc_bep_nhan_don(p_ma_don text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare v_bill public.bill%rowtype; v_progress public.tien_trinh_bep%rowtype;
begin
  perform private.require_role(array['kitchen']);
  select * into v_bill from public.bill where ma_don = p_ma_don for update;
  if not found then raise exception using errcode = 'P0002', message = 'ORDER_NOT_FOUND'; end if;
  select * into strict v_progress from public.tien_trinh_bep where id_bill = v_bill.id for update;
  if v_progress.bep_nhan_luc is not null then return to_jsonb(v_progress); end if;
  if v_bill.trang_thai <> 'DA_THANH_TOAN' or v_progress.ket_thuc_luc is not null then
    raise exception using errcode = '55000', message = 'ORDER_NOT_RECEIVABLE';
  end if;
  update public.tien_trinh_bep set bep_nhan_luc = clock_timestamp(), phien_ban = phien_ban + 1
    where id = v_progress.id returning * into v_progress;
  return to_jsonb(v_progress);
end;
$$;

create function public.rpc_bep_lam_xong(p_ma_don text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare v_bill public.bill%rowtype; v_progress public.tien_trinh_bep%rowtype; v_time timestamptz;
begin
  perform private.require_role(array['kitchen']);
  select * into v_bill from public.bill where ma_don = p_ma_don for update;
  if not found then raise exception using errcode = 'P0002', message = 'ORDER_NOT_FOUND'; end if;
  select * into strict v_progress from public.tien_trinh_bep where id_bill = v_bill.id for update;
  if v_progress.bep_xong_luc is not null then return to_jsonb(v_progress); end if;
  if v_progress.bep_nhan_luc is null or v_progress.ket_thuc_luc is not null
    or v_bill.trang_thai <> 'DA_THANH_TOAN' then
    raise exception using errcode = '55000', message = 'ORDER_NOT_READY_FOR_KITCHEN_DONE';
  end if;
  v_time := clock_timestamp();
  update public.tien_trinh_bep set bep_xong_luc = v_time, phien_ban = phien_ban + 1
    where id = v_progress.id returning * into v_progress;
  update public.bill set trang_thai = 'BEP_DA_XONG', cap_nhat_luc = v_time where id = v_bill.id;
  return to_jsonb(v_progress);
end;
$$;

create function public.rpc_hoan_tat_don(p_ma_don text) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare v_bill public.bill%rowtype; v_progress public.tien_trinh_bep%rowtype; v_time timestamptz;
begin
  perform private.require_role(array['pos', 'admin']);
  select * into v_bill from public.bill where ma_don = p_ma_don for update;
  if not found then raise exception using errcode = 'P0002', message = 'ORDER_NOT_FOUND'; end if;
  select * into strict v_progress from public.tien_trinh_bep where id_bill = v_bill.id for update;
  if v_bill.trang_thai = 'HOAN_TAT' then return to_jsonb(v_progress); end if;
  if v_bill.trang_thai <> 'BEP_DA_XONG' or v_progress.bep_xong_luc is null then
    raise exception using errcode = '55000', message = 'ORDER_NOT_READY_FOR_COMPLETION';
  end if;
  v_time := clock_timestamp();
  update public.tien_trinh_bep set ket_thuc_luc = v_time, phien_ban = phien_ban + 1
    where id = v_progress.id returning * into v_progress;
  update public.bill set trang_thai = 'HOAN_TAT', hoan_tat_luc = v_time, cap_nhat_luc = v_time
    where id = v_bill.id;
  return to_jsonb(v_progress);
end;
$$;

create function public.rpc_luu_danh_muc(
  p_id uuid default null, p_ten text default null, p_thu_tu integer default 0
) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare v_row public.danh_muc_mon%rowtype;
begin
  perform private.require_role(array['admin']);
  if p_ten is null or length(p_ten) not between 1 and 200 or btrim(p_ten) = ''
    or p_thu_tu is null or p_thu_tu < 0 then
    raise exception using errcode = '22023', message = 'INVALID_CATEGORY';
  end if;
  if p_id is null then
    insert into public.danh_muc_mon(ten, thu_tu) values (p_ten, p_thu_tu) returning * into v_row;
  else
    update public.danh_muc_mon set ten = p_ten, thu_tu = p_thu_tu, cap_nhat_luc = clock_timestamp()
      where id = p_id returning * into v_row;
    if not found then raise exception using errcode = 'P0002', message = 'CATEGORY_NOT_FOUND'; end if;
  end if;
  return to_jsonb(v_row);
end;
$$;

create function public.rpc_luu_mon(
  p_ma_mon text, p_id_danh_muc uuid, p_ten text, p_gia numeric,
  p_anh text default null, p_hien boolean default true
) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare v_row public.mon%rowtype;
begin
  perform private.require_role(array['admin']);
  if p_ma_mon is null or length(p_ma_mon) not between 1 and 64 or btrim(p_ma_mon) = ''
    or p_id_danh_muc is null or p_ten is null or length(p_ten) not between 1 and 200
    or btrim(p_ten) = '' or p_gia is null or p_gia::text in ('NaN', 'Infinity', '-Infinity')
    or p_gia < 0 or p_gia > 999999999999 or p_gia <> trunc(p_gia)
    or (p_anh is not null and length(p_anh) > 2048) or p_hien is null then
    raise exception using errcode = '22023', message = 'INVALID_MENU_ITEM';
  end if;
  insert into public.mon(ma_mon, id_danh_muc, ten, gia, anh, hien)
    values (p_ma_mon, p_id_danh_muc, p_ten, p_gia, p_anh, p_hien)
    on conflict (ma_mon) do update set id_danh_muc = excluded.id_danh_muc,
      ten = excluded.ten, gia = excluded.gia, anh = excluded.anh, hien = excluded.hien,
      cap_nhat_luc = clock_timestamp()
    returning * into v_row;
  return to_jsonb(v_row);
end;
$$;

revoke all on function public.rpc_xac_nhan_thanh_toan(uuid, jsonb, text, integer) from public, anon, authenticated;
revoke all on function public.rpc_doc_don_bep(text) from public, anon, authenticated;
revoke all on function public.rpc_bep_nhan_don(text) from public, anon, authenticated;
revoke all on function public.rpc_bep_lam_xong(text) from public, anon, authenticated;
revoke all on function public.rpc_hoan_tat_don(text) from public, anon, authenticated;
revoke all on function public.rpc_luu_danh_muc(uuid, text, integer) from public, anon, authenticated;
revoke all on function public.rpc_luu_mon(text, uuid, text, numeric, text, boolean) from public, anon, authenticated;
grant execute on function public.rpc_xac_nhan_thanh_toan(uuid, jsonb, text, integer) to authenticated;
grant execute on function public.rpc_doc_don_bep(text) to authenticated;
grant execute on function public.rpc_bep_nhan_don(text) to authenticated;
grant execute on function public.rpc_bep_lam_xong(text) to authenticated;
grant execute on function public.rpc_hoan_tat_don(text) to authenticated;
grant execute on function public.rpc_luu_danh_muc(uuid, text, integer) to authenticated;
grant execute on function public.rpc_luu_mon(text, uuid, text, numeric, text, boolean) to authenticated;

-- Preserve other applications' publication members. Publish only this table from this migration.
do $$
begin
  if not exists (select 1 from pg_publication where pubname = 'supabase_realtime') then
    create publication supabase_realtime;
  end if;
  if not exists (select 1 from pg_publication where pubname = 'supabase_realtime' and puballtables)
    and not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime'
      and schemaname = 'public' and tablename = 'tien_trinh_bep') then
    alter publication supabase_realtime add table public.tien_trinh_bep;
  end if;
end;
$$;

commit;
