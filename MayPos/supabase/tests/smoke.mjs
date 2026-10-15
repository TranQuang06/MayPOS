import assert from 'node:assert/strict';
import { readFile, mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { randomUUID } from 'node:crypto';
import EmbeddedPostgres from 'embedded-postgres';

// Test-only Supabase Auth surface. Never deploy this bootstrap to Supabase.
const directory = await mkdtemp(path.join(tmpdir(), 'pos-postgres-smoke-'));
const pg = new EmbeddedPostgres({ databaseDir: path.join(directory, 'db'), user: 'postgres', password: randomUUID(), port: 55439, persistent: false, initdbFlags: ['--encoding=UTF8', '--locale=C'], postgresFlags: ['-c', 'wal_level=logical'], onLog: () => {}, onError: value => console.error(value) });
const clients = [];
let assertions = 0;
const check = (value, message) => { assert.ok(value, message); assertions++; };
async function connection(role, user) {
  const client = pg.getPgClient();
  await client.connect(); clients.push(client);
  if (role) {
    await client.query(`set role ${role}`);
    await client.query("select set_config('request.jwt.claim.sub', $1, false)", [user ?? '']);
  }
  return client;
}
async function denied(client, sql, params, expected) {
  try { await client.query(sql, params); assert.fail('Expected database rejection'); }
  catch (error) { assert.equal(error.code, expected); assertions++; }
}
try {
  await pg.initialise(); await pg.start();
  const owner = await connection();
  console.log('Database:', (await owner.query('select version() as version')).rows[0].version);
  await owner.query(`create role anon nologin; create role authenticated nologin; create role service_role nologin;
    create schema auth; create table auth.users(id uuid primary key);
    create function auth.uid() returns uuid language sql stable as $$ select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid $$;
    grant usage on schema public, auth to anon, authenticated; grant execute on function auth.uid() to authenticated;`);
  const migration = await readFile(new URL('../migrations/202610150001_menu_orders_kitchen.sql', import.meta.url), 'utf8');
  await owner.query(migration);
  const ids = {pos: randomUUID(), kitchen: randomUUID(), admin: randomUUID(), unassigned: randomUUID()};
  for (const [role, id] of Object.entries(ids)) {
    await owner.query('insert into auth.users(id) values($1)', [id]);
    if (role !== 'unassigned') await owner.query('insert into private.app_roles(user_id, role) values($1,$2)', [id,role]);
  }
  const pos = await connection('authenticated',ids.pos);
  const pos2 = await connection('authenticated',ids.pos);
  const kitchen = await connection('authenticated',ids.kitchen);
  const admin = await connection('authenticated',ids.admin);
  const unknown = await connection('authenticated',ids.unassigned);
  const anon = await connection('anon');
  const category = (await admin.query("select public.rpc_luu_danh_muc(p_ten => 'Do uong') as result")).rows[0].result;
  await admin.query('select public.rpc_luu_mon($1,$2,$3,$4)', ['CAFE', category.id, 'Ca phe menu', 25000]);
  await denied(pos, "select public.rpc_luu_danh_muc(p_ten => 'Forbidden')", [], '42501');
  const confirmation = randomUUID();
  const items = [{ma_mon:'CAFE',ten_mon:'Cà phê sữa',don_gia:30000,so_luong:2},{ma_mon:'TRA',ten_mon:'Trà đào',don_gia:35000,so_luong:1}];
  const params = [confirmation, JSON.stringify(items),'Ít đường, không đá'];
  const paymentSql = 'select public.rpc_xac_nhan_thanh_toan($1,$2::jsonb,$3) as result';
  const concurrent = await Promise.all([pos.query(paymentSql,params),pos2.query(paymentSql,params)]);
  const bill = concurrent[0].rows[0].result;
  assert.deepEqual(bill, concurrent[1].rows[0].result); assertions++;
  check(bill.tong_tien===95000 && bill.ma_the===null,'Total uses Java snapshot and no dock label required');
  check(bill.mon.find(x=>x.ma_mon==='CAFE').don_gia===30000,'Menu price must not override snapshot');
  check(bill.ghi_chu==='Ít đường, không đá' && bill.mon.find(x=>x.ma_mon==='CAFE').ten_mon==='Cà phê sữa','Vietnamese names and notes survive PostgreSQL UTF8 round-trip');
  const replay = (await pos.query(paymentSql,[confirmation,JSON.stringify([...items].reverse()),'Ít đường, không đá'])).rows[0].result;
  assert.deepEqual(replay,bill); assertions++;
  await denied(pos,paymentSql,[confirmation,JSON.stringify(items),'Changed'],'22023');
  check(Number((await owner.query('select count(*) from public.bill where ma_xac_nhan=$1',[confirmation])).rows[0].count)===1,'Concurrent duplicate confirmation creates exactly one order');
  const projection = (await kitchen.query('select public.rpc_doc_don_bep() as result')).rows[0].result;
  check(projection.length===1 && projection[0].mon[0].so_luong>0,'Kitchen sees the paid complete order');
  check(!JSON.stringify(projection).includes('don_gia')&&!JSON.stringify(projection).includes('tong_tien'),'Kitchen projection must not expose monetary fields');
  for (const table of ['bill','chi_tiet_bill','mon','danh_muc_mon']) check((await kitchen.query(`select * from public.${table}`)).rowCount===0,`Kitchen RLS denies ${table}`);
  check((await kitchen.query('select * from public.tien_trinh_bep')).rowCount===1,'Kitchen can subscribe/read safe progress');
  await denied(kitchen,paymentSql,[randomUUID(),JSON.stringify(items),''],'42501');
  await denied(pos,'select public.rpc_bep_nhan_don($1)',[bill.ma_don],'42501');
  await denied(kitchen,'select public.rpc_bep_lam_xong($1)',[bill.ma_don],'55000');
  await denied(pos,'select public.rpc_hoan_tat_don($1)',[bill.ma_don],'55000');
  await denied(pos,"update public.bill set ghi_chu='unauthorized'",[],'42501');
  await denied(kitchen,"update public.tien_trinh_bep set bep_xong_luc=now()",[],'42501');
  const received = (await kitchen.query('select public.rpc_bep_nhan_don($1) as result',[bill.ma_don])).rows[0].result;
  assert.deepEqual(received,(await kitchen.query('select public.rpc_bep_nhan_don($1) as result',[bill.ma_don])).rows[0].result); assertions++;
  const done = (await kitchen.query('select public.rpc_bep_lam_xong($1) as result',[bill.ma_don])).rows[0].result;
  assert.deepEqual(done,(await kitchen.query('select public.rpc_bep_lam_xong($1) as result',[bill.ma_don])).rows[0].result); assertions++;
  check((await pos.query('select trang_thai from public.bill where id=$1',[bill.id_bill])).rows[0].trang_thai==='BEP_DA_XONG','Kitchen done updates order atomically');
  const complete = (await pos.query('select public.rpc_hoan_tat_don($1) as result',[bill.ma_don])).rows[0].result;
  check(complete.ket_thuc_luc!==null && complete.phien_ban===4,'Manual completion works without fake dock and marks progress ended');
  assert.deepEqual(complete,(await pos.query('select public.rpc_hoan_tat_don($1) as result',[bill.ma_don])).rows[0].result); assertions++;
  check((await kitchen.query('select public.rpc_doc_don_bep() as result')).rows[0].result.length===0,'Completed order leaves active kitchen snapshot');
  check((await kitchen.query('select * from public.tien_trinh_bep where id=$1',[complete.id])).rowCount===1,'Ended progress remains readable for completion notification');
  const late = (await kitchen.query('select public.rpc_bep_lam_xong($1) as result',[bill.ma_don])).rows[0].result;
  assert.equal(late.bep_xong_luc,done.bep_xong_luc); assertions++;
  check((await pos.query('select trang_thai from public.bill where id=$1',[bill.id_bill])).rows[0].trang_thai==='HOAN_TAT','Late kitchen retry does not regress completed order');
  await denied(pos,paymentSql,[randomUUID(),JSON.stringify([{...items[0],so_luong:0}]),''],'22023');
  check((await owner.query('select count(*) from public.bill')).rows[0].count==='1','Invalid payment leaves no partial order');
  check((await unknown.query('select * from public.bill')).rowCount===0,'Unassigned Auth user cannot read orders');
  await denied(unknown,'select public.rpc_doc_don_bep()',[],'42501');
  await denied(anon,'select public.rpc_doc_don_bep()',[],'42501');
  await denied(pos,'select * from private.app_roles',[],'42501');
  const publication=(await owner.query("select tablename from pg_publication_tables where pubname='supabase_realtime' and schemaname='public'")).rows;
  assert.deepEqual(publication.map(x=>x.tablename),['tien_trinh_bep']); assertions++;
  console.log(`PASS: ${assertions} behavioral/security assertions; actual payment -> kitchen receive -> kitchen done -> POS complete on PostgreSQL.`);
  console.log('LIMIT: local Auth fixture only; hosted Supabase Auth/PostgREST/Realtime not exercised.');
} catch (error) {
  console.error('SMOKE FAILED:', error);
  throw error;
} finally {
  await Promise.all(clients.map(client=>client.end().catch(()=>{})));
  await pg.stop().catch(()=>{});
  await rm(directory,{recursive:true,force:true,maxRetries:20,retryDelay:100});
}
