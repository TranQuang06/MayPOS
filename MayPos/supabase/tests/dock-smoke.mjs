import assert from 'node:assert/strict';
import { readFile, mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { randomUUID } from 'node:crypto';
import EmbeddedPostgres from 'embedded-postgres';

// No external URL, env connection, hosted HTTP, hardware or real account is accepted.
const directory = await mkdtemp(path.join(tmpdir(), 'pos-dock-simple-upgrade-'));
const pg = new EmbeddedPostgres({ databaseDir: path.join(directory, 'db'), user: 'postgres', password: randomUUID(), port: 55440, persistent: false, initdbFlags: ['--encoding=UTF8', '--locale=C'], postgresFlags: ['-c', 'wal_level=logical'], onLog: () => {}, onError: value => console.error(value) });
const clients = [];
let assertions = 0;
const check = (value, message) => { assert.ok(value, message); assertions++; };
const same = (actual, expected, message) => { assert.deepEqual(actual, expected, message); assertions++; };
async function connection(role, user) {
  const client = pg.getPgClient();
  await client.connect(); clients.push(client);
  await client.query("set statement_timeout = '8s'");
  if (role) {
    await client.query(`set role ${role}`);
    await client.query("select set_config('request.jwt.claim.sub',$1,false)", [user ?? '']);
  }
  return client;
}
async function denied(client, sql, params, expected) {
  await assert.rejects(client.query(sql, params), error => error.code === expected);
  assertions++;
}
const business = ['danh_muc_mon', 'mon', 'bill', 'chi_tiet_bill', 'tien_trinh_bep'];
const legacy = ['dock_state', 'dock_commands'];
const retired = ['start_session', 'attach_device', 'prepare_card', 'activate', 'create_command', 'owner_heartbeat', 'invalidate', 'fetch', 'report'].map(x => `rpc_dock_${x}`);
async function snapshot(owner, relations, functions, normalizeRetirement = false) {
  const rows = {};
  for (const table of [...business, ...legacy, 'private.app_roles']) {
    rows[table] = (await owner.query(`select to_jsonb(t) as row from ${table.includes('.') ? table : `public.${table}`} t order by to_jsonb(t)::text`)).rows;
  }
  const sequences = {};
  for (const sequence of ['private.ma_don_seq', 'private.dock_epoch_seq', 'public.dock_commands_command_order_seq']) {
    sequences[sequence] = (await owner.query(`select last_value,log_cnt,is_called from ${sequence}`)).rows;
  }
  const catalog = (await owner.query(`select jsonb_build_object(
    'relations',(select jsonb_agg(to_jsonb(x) order by x.oid) from
      (select oid,relname,relkind,relowner,relrowsecurity,relforcerowsecurity,relreplident,relacl,reloptions
       from pg_class where oid = any($1::oid[])) x),
    'columns',(select jsonb_agg(to_jsonb(x) order by x.attrelid,x.attnum) from
      (select attrelid,attnum,attname,atttypid,atttypmod,attnotnull,attidentity,attgenerated,attacl,
        (select pg_get_expr(adbin,adrelid) from pg_attrdef where adrelid = a.attrelid and adnum = a.attnum) as default_expr
       from pg_attribute a where attrelid = any($1::oid[]) and attnum > 0 and not attisdropped) x),
    'constraints',(select jsonb_agg(to_jsonb(x) order by x.oid) from
      (select oid,conrelid,conname,convalidated,pg_get_constraintdef(oid) as definition from pg_constraint where conrelid = any($1::oid[])) x),
    'indexes',(select jsonb_agg(to_jsonb(x) order by x.indexrelid) from
      (select indexrelid,indrelid,pg_get_indexdef(indexrelid) as definition from pg_index where indrelid = any($1::oid[])) x),
    'policies',(select jsonb_agg(to_jsonb(x) order by x.oid) from
      (select oid,polrelid,polname,polcmd,polroles,polpermissive,pg_get_expr(polqual,polrelid) as qual,
        pg_get_expr(polwithcheck,polrelid) as with_check from pg_policy where polrelid = any($1::oid[])) x),
    'user_triggers',(select jsonb_agg(pg_get_triggerdef(oid) order by oid) from pg_trigger where tgrelid = any($1::oid[]) and not tgisinternal),
    'functions',(select jsonb_agg(to_jsonb(x) order by x.oid) from
      (select p.oid,pg_get_functiondef(p.oid) as definition,p.proowner,
        (select jsonb_agg(to_jsonb(a) order by a.grantee,a.privilege_type,a.grantor) from aclexplode(coalesce(p.proacl,acldefault('f',p.proowner))) a
          where not ($3 and p.proname = any($4::text[]) and a.grantee = 'authenticated'::regrole and a.privilege_type = 'EXECUTE')) as acl
       from pg_proc p where p.oid = any($2::oid[])) x),
    'schema_acl',(select jsonb_agg(jsonb_build_object('name',nspname,'owner',nspowner,'acl',nspacl) order by nspname) from pg_namespace where nspname in ('public','private','auth')),
    'default_acl',(select jsonb_agg(to_jsonb(t) order by oid) from pg_default_acl t),
    'sequence_definition',(select jsonb_agg(to_jsonb(t) order by schemaname,sequencename) from pg_sequences t where sequencename in ('ma_don_seq','dock_epoch_seq','dock_commands_command_order_seq')),
    'publication',(select jsonb_agg(to_jsonb(t) order by pubname,schemaname,tablename) from pg_publication_tables t),
    'publication_definition',(select jsonb_agg(to_jsonb(t) order by oid) from pg_publication t)
    ) as value`, [relations, functions, normalizeRetirement, retired])).rows[0].value;
  return { rows, sequences, catalog };
}
try {
  await pg.initialise(); await pg.start();
  const owner = await connection();
  await owner.query(`create role anon nologin; create role authenticated nologin; create role service_role nologin;
    create schema auth; create table auth.users(id uuid primary key);
    create function auth.uid() returns uuid language sql stable as $$ select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid $$;
    grant usage on schema public,auth to anon,authenticated; grant execute on function auth.uid() to authenticated;`);
  for (const filename of ['202610150001_menu_orders_kitchen.sql', '202611180001_dock_control.sql']) {
    await owner.query(await readFile(new URL(`../migrations/${filename}`, import.meta.url), 'utf8'));
  }
  const ids = Object.fromEntries(['pos', 'kitchen', 'admin', 'device', 'stranger'].map(x => [x, randomUUID()]));
  for (const [role, id] of Object.entries(ids)) {
    await owner.query('insert into auth.users(id) values($1)', [id]);
    if (['pos', 'kitchen', 'admin'].includes(role)) await owner.query('insert into private.app_roles values($1,$2)', [id, role]);
  }
  const pos = await connection('authenticated', ids.pos);
  const pos2 = await connection('authenticated', ids.pos);
  const kitchen = await connection('authenticated', ids.kitchen);
  const admin = await connection('authenticated', ids.admin);
  const device = await connection('authenticated', ids.device);
  const device2 = await connection('authenticated', ids.device);
  const stranger = await connection('authenticated', ids.stranger);
  const anon = await connection('anon');
  const category = (await admin.query("select public.rpc_luu_danh_muc(p_ten=>'Nước') as result")).rows[0].result;
  await admin.query('select public.rpc_luu_mon($1,$2,$3,$4)', ['TRA', category.id, 'Trà menu', 12000]);
  const bills = [];
  for (let i = 0; i < 10; i++) {
    const bill = (await pos.query('select public.rpc_xac_nhan_thanh_toan($1,$2::jsonb,$3) as result',
      [randomUUID(), JSON.stringify([{ ma_mon: 'TRA', ten_mon: 'Trà snapshot', don_gia: 17000, so_luong: 2 }]), `Fixture local ${i}`])).rows[0].result;
    bills.push(bill);
    if (i !== 0) await kitchen.query('select public.rpc_bep_nhan_don($1)', [bill.ma_don]);
    if (i >= 2) await kitchen.query('select public.rpc_bep_lam_xong($1)', [bill.ma_don]);
    if (i === 9) await pos.query('select public.rpc_hoan_tat_don($1)', [bill.ma_don]);
  }
  // Populated legacy baseline includes a successful CAP receipt AND an unresolved CAP.
  const legacyCaps = [randomUUID(), randomUUID()];
  await owner.query("insert into public.dock_state(dock_id,card_id,device_user_id) values('DOCK_01',1,$1),('DOCK_01',2,$1)", [ids.device]);
  for (let i = 0; i < 2; i++) {
    await owner.query(`insert into public.dock_commands(command_id,dock_id,card_id,session_id,epoch,allocation,bill_id,op,return_event_id,
      created_by,created_at,expires_at,status,finished_at,request_payload,result_payload)
      values($1,'DOCK_01',$2,$3,1,1,$4,'CAP_THE',$5,$6,now()-interval '1 day',now()-interval '1 day'+interval '10 seconds',
      $7,now()-interval '1 day','{"legacy":"request"}','{"legacy":"receipt"}')`,
    [legacyCaps[i], i + 1, randomUUID(), bills[i + 2].id_bill, randomUUID(), ids.pos, i === 0 ? 'SUCCEEDED' : 'UNKNOWN']);
    await owner.query("update public.dock_state set bill_id=$1,active_cap_id=$2,phase='OUT',epoch=1,allocation=1,allocation_counter=1 where card_id=$3",
      [bills[i + 2].id_bill, legacyCaps[i], i + 1]);
  }
  await owner.query("select nextval('private.dock_epoch_seq')");
  const relations = (await owner.query("select c.oid from pg_class c join pg_namespace n on n.oid=c.relnamespace where n.nspname in ('private','public')")).rows.map(x => x.oid);
  const functions = (await owner.query("select p.oid from pg_proc p join pg_namespace n on n.oid=p.pronamespace where n.nspname in ('private','public')")).rows.map(x => x.oid);
  const baseline = await snapshot(owner, relations, functions, true);
  const beforeAcl = (await owner.query(`select oid,proname,proacl::text acl from pg_proc where oid=any($1::oid[]) order by oid`, [functions])).rows;
  const upgrade = await readFile(new URL('../migrations/202611190001_dock_simple.sql', import.meta.url), 'utf8');
  await owner.query(upgrade);
  same(await snapshot(owner, relations, functions), baseline, 'Forward upgrade preserves complete populated business/legacy catalog, ACL, rows, sequences and publication except expected old EXECUTE retirement');
  const afterAcl = (await owner.query(`select oid,proname,proacl::text acl from pg_proc where oid=any($1::oid[]) order by oid`, [functions])).rows;
  same(afterAcl.filter((row, i) => row.acl !== beforeAcl[i].acl).map(x => x.proname).sort(), [...retired].sort(), 'Exactly the nine expected old dock RPC ACLs change');
  for (const name of retired) {
    check(!(await owner.query("select has_function_privilege('authenticated',$1,'EXECUTE') allowed", [`public.${name}(jsonb)`])).rows[0].allowed, `${name} retired`);
    await denied(pos, `select public.${name}('{}'::jsonb)`, [], '42501');
  }
  same((await owner.query('select count(*) from public.dock_cards_simple')).rows[0].count, '0', 'Migration does not provision accounts or state');
  same((await owner.query('select count(*) from public.dock_commands_simple')).rows[0].count, '0', 'No legacy command copied into new queue');
  await denied(owner, upgrade, [], '42P07'); await owner.query('rollback');
  same(await snapshot(owner, relations, functions), baseline, 'Migration collision rolls back without rebuilding baseline');
  const surface = (await owner.query(`select proname,pg_get_function_identity_arguments(oid) args,prosecdef,proconfig from pg_proc
    where pronamespace='public'::regnamespace and proname like 'rpc_dock_simple_%' order by proname`)).rows;
  same(surface.map(x => x.proname), ['rpc_dock_simple_confirm_card', 'rpc_dock_simple_fetch', 'rpc_dock_simple_report', 'rpc_dock_simple_submit'], 'Exactly four new RPCs, no aliases/overloads');
  check(surface.every(x => x.prosecdef && x.proconfig.includes('search_path=""')), 'All new RPCs are SECURITY DEFINER with empty search_path');
  same(surface.find(x => x.proname.endsWith('fetch')).args, '', 'Fetch has genuinely empty typed argument list');
  same(surface.find(x => x.proname.endsWith('submit')).args, 'p_command_id uuid, p_card_id integer, p_op text, p_bill_id uuid', 'Submit typed flat contract');
  same((await owner.query("select count(*) from information_schema.tables where table_schema='public' and table_type='BASE TABLE'")).rows[0].count, '9', 'Only two new technical tables');
  // Execute the real admin SQL body with bound local fixture settings, never credentials.
  // psql metacommands/substitution remain CLI-only; SQL guards/transaction are exercised here.
  const provision = await readFile(new URL('../provision_dock.sql', import.meta.url), 'utf8');
  const provisionBody = provision.slice(provision.indexOf("select pg_advisory_xact_lock("));
  check(provisionBody.startsWith('select pg_advisory_xact_lock(') && provision.includes('\\if :{?reconciled_legacy_cap_ids}'), 'Provision source requires explicit guarded cutover inputs');
  async function provisionLocal(uid, reviewed, stopped = 'true') {
    await owner.query('begin');
    try {
      await owner.query("select set_config('dock.provision_device_user_id',$1,true),set_config('dock.reconciled_legacy_cap_ids',$2,true),set_config('dock.old_clients_stopped',$3,true)", [uid, JSON.stringify(reviewed), stopped]);
      await owner.query(provisionBody);
    } catch (error) { await owner.query('rollback'); throw error; }
  }
  await assert.rejects(provisionLocal(ids.device, [], 'false'), /Stop old clients/); assertions++;
  await assert.rejects(provisionLocal(ids.pos, legacyCaps), /app_roles/); assertions++;
  await assert.rejects(provisionLocal(ids.device, []), /Unresolved legacy CAP set differs/); assertions++;
  same((await owner.query('select count(*) from public.dock_cards_simple')).rows[0].count, '0', 'Failed cutover guard provisions nothing');
  await provisionLocal(ids.device, [...legacyCaps].reverse());
  await assert.rejects(provisionLocal(ids.device, legacyCaps), /already provisioned/); assertions++;
  const state = async () => (await pos.query('select * from public.dock_cards_simple order by card_id')).rows;
  const command = async id => (await pos.query('select * from public.dock_commands_simple where command_id=$1', [id])).rows[0];
  const submit = async (card, op, bill = null, id = randomUUID(), client = pos) => (await client.query('select public.rpc_dock_simple_submit($1,$2,$3,$4) value', [id, card, op, bill])).rows[0].value;
  const fetch = async (client = device) => (await client.query('select public.rpc_dock_simple_fetch() value')).rows[0].value;
  const report = async (status = null, results = [], returns = [], client = device) => (await client.query('select public.rpc_dock_simple_report($1::jsonb,$2::jsonb,$3::jsonb) value', [status === null ? null : JSON.stringify(status), JSON.stringify(results), JSON.stringify(returns)])).rows[0].value;
  const confirm = async (card, expected = null, client = pos) => (await client.query('select public.rpc_dock_simple_confirm_card($1,$2) value', [card, expected])).rows[0].value;
  const physical = { cards: [1, 2].map(card_id => ({ card_id, present: 'PRESENT', rf_online: true, alarm: 'OFF', servo_busy: false, servo_calibrated: true, fault: null, picked_up_cap_id: null })) };
  const result = (id, status = 'DONE', reason = 'NONE') => ({ command_id: id, status, reason });
  const returned = (id, card_id = 1) => ({ card_id, returned_cap_id: id });
  const ageQueue = async id => owner.query("update public.dock_commands_simple set created_at=created_at-interval '11 seconds',expires_at=expires_at-interval '11 seconds' where command_id=$1", [id]);
  const ageSent = async (id, seconds) => owner.query("update public.dock_commands_simple set sent_at=clock_timestamp()-($2::text || ' seconds')::interval where command_id=$1", [id, seconds]);
  const initial = await state();
  check(initial.every(c => c.present === 'UNKNOWN' && c.rf_online === null && c.alarm === 'UNKNOWN' && c.last_seen_at === null && !c.servo_calibrated && !c.needs_check), 'Initial rows preserve unknown observations, not false readiness');
  // Upgrade an already-used 001 installation, not merely empty freshly created tables.
  const oldPhysical = structuredClone(physical);
  for (const card of oldPhysical.cards) delete card.picked_up_cap_id;
  await report(oldPhysical);
  const oldDone = (await submit(1, 'CAP', bills[7].id_bill)).command;
  await fetch(); await report(null, [result(oldDone.command_id)]);
  const oldQueued = (await submit(2, 'CAP', bills[8].id_bill)).command;
  const simpleRelations = (await owner.query("select oid from pg_class where oid in ('public.dock_cards_simple'::regclass,'public.dock_commands_simple'::regclass,'public.dock_commands_simple_command_order_seq'::regclass)")).rows.map(x => x.oid);
  const simpleSecurity = async () => (await owner.query(`select oid,proname,proowner,proacl,prosecdef,proconfig,
    pg_get_function_identity_arguments(oid) args,pg_get_function_result(oid) result from pg_proc
    where pronamespace='public'::regnamespace and proname like 'rpc_dock_simple_%' order by oid`)).rows;
  const oldSecurity = await simpleSecurity();
  const oldTechnical = await snapshot(owner, simpleRelations, []);
  const oldCards = await state();
  const oldReceipts = (await owner.query('select * from public.dock_commands_simple order by command_order')).rows;
  const pickupUpgrade = await readFile(new URL('../migrations/202611190002_dock_pickup.sql', import.meta.url), 'utf8');
  await owner.query(pickupUpgrade);
  same(await simpleSecurity(), oldSecurity, 'Pickup replaces only the four bodies, preserving OIDs, signatures, owner, ACL and SECURITY DEFINER/search_path');
  const newTechnical = await snapshot(owner, simpleRelations, []);
  same(newTechnical.catalog.columns.filter(x => x.attname !== 'picked_up_cap_id'), oldTechnical.catalog.columns, 'Pickup preserves every existing technical column/default/ACL');
  same(newTechnical.catalog.constraints.filter(x => x.conname !== 'dock_cards_simple_pickup_matches_cap'), oldTechnical.catalog.constraints, 'Pickup preserves existing technical constraints');
  for (const key of ['columns', 'constraints']) delete oldTechnical.catalog[key], delete newTechnical.catalog[key];
  same(newTechnical, oldTechnical, 'Pickup preserves technical tables, indexes, policies, RLS, grants, sequence and publications');
  same((await state()).map(({ picked_up_cap_id, ...row }) => row), oldCards, 'Queued and DONE existing card mappings and observations survive pickup upgrade exactly');
  check((await state()).every(c => c.picked_up_cap_id === null && !c.needs_check), 'Existing DONE is conservative normal waiting, not fabricated pickup or needs_check');
  same((await owner.query('select * from public.dock_commands_simple order by command_order')).rows, oldReceipts, 'Pickup upgrade preserves existing queued and final receipts byte-for-byte');
  same(await snapshot(owner, relations, functions), baseline, 'Pickup upgrade leaves complete business/legacy baseline unchanged');
  await denied(owner, pickupUpgrade, [], '42701'); await owner.query('rollback');
  same(await simpleSecurity(), oldSecurity, 'Pickup migration collision rolls back without changing function security');
  // Upgrade populated 002 state, including durable cloud pickup proof lost by an STM reset.
  const upgradeTaken = structuredClone(physical);
  Object.assign(upgradeTaken.cards[0], { present: 'ABSENT', picked_up_cap_id: oldDone.command_id });
  await report(upgradeTaken);
  const beforeReturnCards = await state();
  const beforeReturnReceipts = (await owner.query('select * from public.dock_commands_simple order by command_order')).rows;
  const preservedFunctions = [...functions, ...oldSecurity.map(x => x.oid)];
  const beforeReturnUpgrade = await snapshot(owner, [...relations, ...simpleRelations], preservedFunctions);
  const beforeReturnAuth = (await owner.query('select * from auth.users order by id')).rows;
  const returnUpgrade = await readFile(new URL('../migrations/202611260001_dock_return_reconciliation.sql', import.meta.url), 'utf8');
  await owner.query(returnUpgrade);
  same(await simpleSecurity(), oldSecurity, 'Return reconciliation preserves every RPC OID, signature, owner, grant and security setting');
  const afterReturnUpgrade = await snapshot(owner, [...relations, ...simpleRelations], preservedFunctions);
  const reportOid = String(oldSecurity.find(x => x.proname === 'rpc_dock_simple_report').oid);
  same(afterReturnUpgrade.catalog.functions.filter(x => String(x.oid) !== reportOid), beforeReturnUpgrade.catalog.functions.filter(x => String(x.oid) !== reportOid), 'Return upgrade changes no other function definition or ACL');
  check(afterReturnUpgrade.catalog.functions.find(x => String(x.oid) === reportOid).definition !== beforeReturnUpgrade.catalog.functions.find(x => String(x.oid) === reportOid).definition, 'Return upgrade replaces the real PostgreSQL report function body');
  delete beforeReturnUpgrade.catalog.functions; delete afterReturnUpgrade.catalog.functions;
  same(afterReturnUpgrade, beforeReturnUpgrade, 'Return upgrade preserves all populated business/legacy rows, table definitions, indexes, RLS, grants, sequences and publications');
  same(await state(), beforeReturnCards, 'Return upgrade preserves queued mapping and DONE mapping with existing pickup proof byte-for-byte');
  same((await owner.query('select * from public.dock_commands_simple order by command_order')).rows, beforeReturnReceipts, 'Return upgrade preserves complete command/receipt history');
  same((await owner.query('select * from auth.users order by id')).rows, beforeReturnAuth, 'Return upgrade preserves Auth users');
  await owner.query(await readFile(new URL('../migrations/202612070001_dock_card_status.sql', import.meta.url), 'utf8'));
  same(await simpleSecurity(), oldSecurity, 'Status upgrade preserves RPC signatures, ownership and grants');
  const legacyHomeUpgrade = await readFile(new URL('../migrations/202612070003_dock_legacy_home.sql', import.meta.url), 'utf8');
  const refusesLegacyUpgrade = async reason => {
    await assert.rejects(owner.query(legacyHomeUpgrade), e => e.code === '55000' && e.message === reason);
    assertions++;
    await owner.query('rollback');
  };
  await refusesLegacyUpgrade('DOCK_HOME_MIGRATION_REQUIRED');
  await owner.query(await readFile(new URL('../migrations/202612070002_dock_reset_cards.sql', import.meta.url), 'utf8'));
  same((await simpleSecurity()).filter(x => x.proname !== 'rpc_dock_simple_reset_cards'), oldSecurity,
    'HOME preserves existing RPC signatures, ownership and grants');
  same(await state(), beforeReturnCards, 'Installing the reset action does not reset live mappings or observations');
  same((await owner.query('select * from public.dock_commands_simple order by command_order')).rows, beforeReturnReceipts, 'Installing reset does not finalize or remove pending commands');
  // Seed an old HOME receipt around cutover without disturbing the populated CAP fixtures.
  const oldHomeId = '00000000-0000-4000-8000-000000000003';
  await owner.query(`insert into public.dock_commands_simple(command_id,dock_id,card_id,op,created_by,created_at,expires_at,request_payload)
    select $1::uuid,'DOCK_01',1,'HOME',$2,t,t+interval '10 seconds',
      jsonb_build_object('command_id',$1::uuid,'card_id',1,'op','HOME','bill_id',null,'expected_cap_1',null,'expected_cap_2',null)
    from (select clock_timestamp() t) clock`, [oldHomeId, ids.pos]);
  await refusesLegacyUpgrade('DOCK_HOME_PENDING');
  const markSent = id => owner.query("update public.dock_commands_simple set status='SENT',sent_at=clock_timestamp() where command_id=$1", [id]);
  await markSent(oldHomeId);
  await refusesLegacyUpgrade('DOCK_HOME_PENDING');
  await report(null, [result(oldHomeId, 'UNKNOWN', 'MCU_RESET')]);
  const newHomeId = () => `444f434b-${randomUUID().slice(9,14)}8${randomUUID().slice(15)}`;
  const collisionId = newHomeId();
  await submit(1, 'STOP', null, collisionId);
  await refusesLegacyUpgrade('DOCK_RESERVED_COMMAND_PENDING');
  await markSent(collisionId);
  await report(null, [result(collisionId)]);
  const beforeLegacyRows = (await owner.query('select * from public.dock_commands_simple order by command_order')).rows;
  const beforeLegacySecurity = await simpleSecurity();
  await owner.query(legacyHomeUpgrade);
  same(await simpleSecurity(), beforeLegacySecurity, 'Legacy HOME preserves RPC identity and privileges');
  same(await state(), beforeReturnCards, 'Legacy HOME upgrade leaves existing mappings and proof intact');
  same((await owner.query('select * from public.dock_commands_simple order by command_order')).rows, beforeLegacyRows,
    'Legacy HOME upgrade preserves old command records and final receipts exactly');
  same((await report(null, [result(oldHomeId, 'DONE', 'HOME_DONE')])).rejected_results,
    [{command_id:oldHomeId, reason:'FINAL_MISMATCH'}], 'Retired HOME cannot acquire a new completion after upgrade');
  // Explicit returns still take precedence without requiring a new physical observation.
  same((await report(null, [], [returned(oldDone.command_id)])).returns_ack[0].code, 'APPLIED', 'Pre-upgrade DONE still accepts an explicit matching return');
  await ageQueue(oldQueued.command_id); await fetch();
  check((await state()).every(c => c.active_cap_command_id === null && c.picked_up_cap_id === null), 'Old queued expiry and old DONE return clear only their own mappings/proof');
  // Restore only these local fixture observations for the unchanged 001 regressions below.
  await owner.query("update public.dock_cards_simple set present='UNKNOWN',rf_online=null,alarm='UNKNOWN',servo_busy=false,servo_calibrated=false,last_seen_at=null,fault=null");
  await denied(anon, 'select * from public.dock_card_status', [], '42501');
  for (const client of [pos, admin, device]) {
    same((await client.query('select age_us from public.dock_card_status order by card_id')).rows,
      [{age_us: null}, {age_us: null}], 'Visible unobserved cards have no age');
    await denied(client, 'update public.dock_card_status set needs_check=false', [], '42501');
  }
  for (const client of [kitchen, stranger]) {
    same((await client.query('select * from public.dock_card_status')).rowCount, 0, 'View enforces underlying caller RLS');
    same((await client.query('select * from public.dock_cards_simple')).rowCount, 0, 'Kitchen/unassigned cannot read dock cards');
    same((await client.query('select * from public.dock_commands_simple')).rowCount, 0, 'Kitchen/unassigned cannot read queue');
    await denied(client, 'select public.rpc_dock_simple_fetch()', [], '42501');
    await denied(client, 'select public.rpc_dock_simple_submit($1,1,$2)', [randomUUID(), 'STOP'], '42501');
    await denied(client, 'select public.rpc_dock_simple_confirm_card(1)', [], '42501');
    await denied(client, "select public.rpc_dock_simple_report(null,'[]','[]')", [], '42501');
  }
  await denied(anon, 'select * from public.dock_cards_simple', [], '42501');
  await denied(anon, 'select public.rpc_dock_simple_fetch()', [], '42501');
  await denied(device, 'select public.rpc_dock_simple_submit($1,1,$2)', [randomUUID(), 'CALL'], '42501');
  await denied(device, 'select public.rpc_dock_simple_confirm_card(1)', [], '42501');
  for (const client of [pos, admin]) {
    await denied(client, 'select public.rpc_dock_simple_fetch()', [], '42501');
    await denied(client, "select public.rpc_dock_simple_report(null,'[]','[]')", [], '42501');
  }
  for (const client of [pos, device, admin]) {
    await denied(client, "update public.dock_cards_simple set needs_check=false", [], '42501');
    await denied(client, 'delete from public.dock_commands_simple', [], '42501');
    await denied(client, "select nextval('public.dock_commands_simple_command_order_seq')", [], '42501');
  }
  for (const table of business) same((await device.query(`select * from public.${table}`)).rowCount, 0, `Device cannot read ${table}`);
  await denied(device, 'select public.rpc_doc_don_bep()', [], '42501');
  await denied(device, 'select public.rpc_xac_nhan_thanh_toan($1,$2)', [randomUUID(), '[]'], '42501');
  same((await device.query('select count(*) from public.dock_cards_simple')).rows[0].count, '2', 'Dedicated user reads own two cards without app role');
  same((await admin.query('select count(*) from public.dock_cards_simple')).rows[0].count, '2', 'Admin reads dock state');
  same((await owner.query('select count(*) from private.app_roles where user_id=$1', [ids.device])).rows[0].count, '0', 'Device never receives business role');
  const testCall = (await submit(1, 'CALL')).command;
  const testStop = (await submit(1, 'STOP')).command;
  same((await command(testCall.command_id)).reason, 'SUPERSEDED', 'STOP supersedes only queued CALL');
  same((await fetch()).command.command_id, testStop.command_id, 'STOP works before any physical snapshot');
  await report(null, [result(testStop.command_id)]);
  same((await state())[0].last_seen_at, null, 'Receipt-only report does not manufacture UART freshness');
  await assert.rejects(submit(1, 'CAP', bills[2].id_bill), error => error.code === '55000'); assertions++;
  await report(physical);
  const firstSeen = (await state())[0].last_seen_at;
  await report(null);
  same((await state())[0].last_seen_at, firstSeen, 'Null/stale UART status never refreshes last_seen');
  const duplicateStatus = { cards: [physical.cards[0], physical.cards[0]] };
  await assert.rejects(report(duplicateStatus), error => error.code === '22023'); assertions++;
  const lyingRf = structuredClone(physical); lyingRf.cards[1].rf_online = false;
  await assert.rejects(report(lyingRf), error => error.code === '22023'); assertions++;
  const missingPickup = structuredClone(physical); delete missingPickup.cards[0].picked_up_cap_id;
  await assert.rejects(report(missingPickup), error => error.code === '22023'); assertions++;
  for (const invalidPickup of [17, true, '', {}, 'ABCDEF00-0000-0000-0000-000000000000', '00000000-0000-0000-0000-00000000000z']) {
    const invalid = structuredClone(physical); invalid.cards[0].picked_up_cap_id = invalidPickup;
    await assert.rejects(report(invalid), error => error.code === '22023'); assertions++;
  }
  await assert.rejects(report(null, Array(5).fill(result(randomUUID()))), error => error.code === '22023'); assertions++;
  await assert.rejects(report(null, [], Array(3).fill(returned(randomUUID()))), error => error.code === '22023'); assertions++;
  await denied(pos, 'select public.rpc_dock_simple_submit($1,1,$2)', [randomUUID(), 'CAP'], '22023');
  await denied(pos, 'select public.rpc_dock_simple_submit($1,3,$2)', [randomUUID(), 'STOP'], '22023');
  await assert.rejects(submit(1, 'CAP', bills[0].id_bill), error => error.code === '55000'); assertions++;
  await assert.rejects(submit(1, 'CAP', bills[9].id_bill), error => error.code === '55000'); assertions++;
  // Missing card2 cannot block CAP on a freshly ready card1.
  Object.assign(physical.cards[1], { present: 'ABSENT', rf_online: false, alarm: 'UNKNOWN', servo_calibrated: false });
  await report(physical);
  const capId = randomUUID();
  const duplicate = await Promise.all([submit(1, 'CAP', bills[2].id_bill, capId), submit(1, 'CAP', bills[2].id_bill, capId, pos2)]);
  same(duplicate.map(x => x.code).sort(), ['EXISTING', 'OK'], 'Concurrent identical CAP UUID creates one durable command');
  same(duplicate[0].command, duplicate[1].command, 'Concurrent dedup returns same command');
  const cap = duplicate[0].command;
  check(typeof cap.command_order === 'string' && /^[1-9][0-9]*$/.test(cap.command_order), 'Command order is decimal string, never JSON float');
  check(/Z$/.test(duplicate[0].server_time) && !Number.isNaN(Date.parse(duplicate[0].server_time)), 'server_time is ISO UTC');
  await assert.rejects(submit(1, 'CAP', bills[3].id_bill, capId), error => error.code === '22023'); assertions++;
  await report(physical);
  const pickup = (id, card = 1, present = 'ABSENT') => {
    const status = structuredClone(physical);
    Object.assign(status.cards[card - 1], { present, picked_up_cap_id: id });
    return status;
  };
  await report(pickup(capId));
  same((await state())[0].picked_up_cap_id, null, 'Matching but never SENT CAP cannot acquire pickup proof');
  same((await state())[0].active_cap_command_id, capId, 'Raw presence snapshot cannot clear reservation');
  await assert.rejects(submit(1, 'CALL'), error => error.code === '55000'); assertions++;
  const claims = await Promise.all([fetch(), fetch(device2)]);
  same(claims.filter(x => x.code === 'OK').length, 1, 'Concurrent fetch claims at most once');
  const claim = claims.find(x => x.code === 'OK').command;
  same(claim.command_id, capId, 'Claim identifies CAP');
  check(claim.remaining_ms > 0 && claim.remaining_ms <= 10000 && typeof claim.command_order === 'string', 'Claim contains finite original TTL and string order');
  same((await command(capId)).status, 'SENT', 'Claim commits SENT before delivery');
  same((await fetch()).command, null, 'Lost claim HTTP response never replays SENT');
  await ageQueue(capId); await fetch();
  same((await command(capId)).status, 'SENT', 'SENT deadline does not expire/free/requeue dispatched CAP');
  await assert.rejects(confirm(1, capId), error => error.code === '55000'); assertions++;
  same((await report(null, [], [returned(capId, 2)])).returns_ack[0].code, 'STALE', 'Wrong card return cannot free CAP');
  const unsafe = await report(null, [result(capId, 'FAILED', 'SENSOR_TIMEOUT')]);
  same(unsafe.rejected_results, [{ command_id: capId, reason: 'UNSAFE_CAP_FAILURE' }], 'Ambiguous post-servo failure never auto-frees CAP');
  await report(null, [result(capId)]);
  same((await state())[0].current_bill_id, bills[2].id_bill, 'DONE CAP holds mapping until return/check');
  check((await state())[0].picked_up_cap_id === null && !(await state())[0].needs_check, 'DONE without take is normal waiting, never pickup or needs_check');
  await ageSent(capId, 120); await fetch();
  same((await command(capId)).status, 'DONE', 'Human waiting beyond30/60 seconds cannot turn final servo DONE into timeout');
  const finalReceipt = await command(capId);
  same((await report(null, [result(capId)])).results_ack, [capId], 'Identical final receipt is ACKed');
  const mixed = await report(physical, [result(capId, 'UNKNOWN', 'MCU_RESET'), result(randomUUID())]);
  same(mixed.rejected_results.map(x => x.reason), ['FINAL_MISMATCH', 'UNKNOWN_COMMAND'], 'Per-item rejection does not roll back healthy physical observation');
  same(await command(capId), finalReceipt, 'Conflicting result never mutates immutable final receipt');
  check((await state())[0].last_seen_at >= firstSeen, 'Physical observation commits despite final mismatch');
  await report(pickup(capId, 2));
  same((await state())[1].picked_up_cap_id, null, 'Pickup for the wrong card cannot claim another card CAP');
  await report(pickup(capId));
  same((await state())[0].picked_up_cap_id, capId, 'Current same-card SENT CAP pickup proof persists after DONE');
  const stillOut = structuredClone(physical); stillOut.cards[0].present = 'ABSENT';
  await report(stillOut);
  same((await state())[0].picked_up_cap_id, capId, 'Null pickup while still ABSENT never erases persisted proof');
  await report(pickup(randomUUID()));
  same((await state())[0].picked_up_cap_id, capId, 'Stale pickup does not replace current proof, yet healthy snapshot is accepted');
  await denied(owner, 'update public.dock_cards_simple set picked_up_cap_id=$1 where card_id=1', [randomUUID()], '23514');
  same(await command(capId), finalReceipt, 'Pickup observations never rewrite immutable servo receipt');
  const call1 = (await submit(1, 'CALL', bills[2].id_bill)).command;
  same((await fetch()).command.command_id, call1.command_id, 'Business CALL follows done kitchen/current mapping');
  const queuedCall = (await submit(1, 'CALL', bills[2].id_bill)).command;
  const stop = (await submit(1, 'STOP')).command;
  same((await command(call1.command_id)).status, 'SENT', 'STOP never fabricates result of dispatched CALL');
  same((await command(queuedCall.command_id)).reason, 'SUPERSEDED', 'STOP terminalizes queued CALL as FAILED/SUPERSEDED');
  same((await fetch()).command.command_id, stop.command_id, 'STOP claim priority over normal commands');
  await report(null, [result(stop.command_id), result(call1.command_id, 'UNKNOWN', 'RF_TIMEOUT')]);
  check(!(await state())[0].needs_check, 'CALL UNKNOWN does not set CAP needs_check');
  same((await report(null, [], [returned(capId)])).returns_ack, [{ card_id: 1, returned_cap_id: capId, code: 'APPLIED' }], 'Matching original CAP return clears mapping');
  same((await state())[0].current_bill_id, null, 'Return removes mapping, not business data');
  same((await state())[0].picked_up_cap_id, null, 'Matching return clears pickup proof with mapping');
  await denied(owner, 'update public.dock_cards_simple set picked_up_cap_id=$1 where card_id=1', [capId], '23514');
  same((await report(null, [], [returned(capId)])).returns_ack[0].code, 'STALE', 'Duplicate return is safe after mapping clears');
  await report(physical);
  const nextCap = (await submit(1, 'CAP', bills[3].id_bill)).command;
  await report(pickup(capId));
  check((await state())[0].picked_up_cap_id === null && (await state())[0].active_cap_command_id === nextCap.command_id, 'Previous CAP pickup cannot mark or clear a replacement CAP');
  same((await report(null, [], [returned(capId)])).returns_ack[0].code, 'STALE', 'Old return cannot free a new CAP');
  same((await report(null, [result(capId)])).results_ack, [capId], 'Old receipt remains replayable without touching new mapping');
  same((await state())[0].active_cap_command_id, nextCap.command_id, 'Stale return/result preserves new reservation');
  same((await report(null, [result(nextCap.command_id)])).rejected_results[0].reason, 'NOT_SENT', 'Device cannot complete unclaimed command');
  same((await report(null, [], [returned(nextCap.command_id)])).returns_ack[0].code, 'STALE', 'Queued CAP cannot be released by invented return edge');
  await fetch();
  await report(pickup(nextCap.command_id));
  same((await state())[0].picked_up_cap_id, nextCap.command_id, 'Actual take may be observed during the finite servo cycle while SENT');
  await report(null, [result(nextCap.command_id, 'FAILED', 'NOT_CALIBRATED')]);
  same((await state())[0].active_cap_command_id, null, 'Definitive pre-effect CAP failure frees reservation');
  same((await state())[0].picked_up_cap_id, null, 'Definitive failure clears proof atomically with mapping');
  await report(physical);
  const unknownCap = (await submit(1, 'CAP', bills[4].id_bill)).command;
  await fetch();
  await report(null, [result(unknownCap.command_id, 'UNKNOWN', 'MCU_RESET')]);
  await report(physical);
  await report(pickup(unknownCap.command_id, 1, 'PRESENT'));
  const unknownReceipt = await command(unknownCap.command_id);
  check((await state())[0].needs_check && !(await state())[1].needs_check, 'UNKNOWN CAP isolates needs_check to its own card');
  same((await state())[0].active_cap_command_id, unknownCap.command_id, 'First PRESENT plus pickup cannot close an unproven UNKNOWN cycle in one report');
  await assert.rejects(confirm(1, randomUUID()), error => error.code === '55000'); assertions++;
  await assert.rejects(confirm(1), error => error.code === '55000'); assertions++;
  const rfDownCall = (await submit(2, 'CALL')).command;
  same((await fetch()).command.command_id, rfDownCall.command_id, 'RF DOWN/absent card2 test CALL is allowed independently');
  await report(null, [result(rfDownCall.command_id, 'UNKNOWN', 'RF_TIMEOUT')]);
  check(!(await state())[1].needs_check, 'Test CALL unknown never locks second card');
  await confirm(1, unknownCap.command_id);
  same(await command(unknownCap.command_id), unknownReceipt, 'Manual check preserves UNKNOWN receipt');
  same((await state())[0].needs_check, false, 'Correct per-card CAS clears needs_check');
  same((await state())[0].picked_up_cap_id, null, 'Exceptional CAS confirmation clears proof without rewriting UNKNOWN receipt');
  await assert.rejects(confirm(1, unknownCap.command_id), error => error.code === '55000'); assertions++;
  same((await confirm(1)).code, 'OK', 'No-current-CAP confirmation requires null expected ID');
  // Exercise each CAP freshness/calibration/servo/RF gate without broadening test CALL gates.
  for (const patch of [{ present: 'ABSENT' }, { servo_busy: true }, { servo_calibrated: false }, { rf_online: false, alarm: 'UNKNOWN' }, { alarm: 'ON' }]) {
    const invalid = structuredClone(physical); Object.assign(invalid.cards[0], patch);
    await report(invalid);
    await assert.rejects(submit(1, 'CAP', bills[4].id_bill), error => error.code === '55000'); assertions++;
  }
  await report(physical);
  for (const seconds of [-6, 60]) {
    await owner.query("update public.dock_cards_simple set last_seen_at=clock_timestamp()+$1*interval '1 second' where card_id=1", [seconds]);
    const age = (await pos.query(`select age_us, pg_typeof(age_us)::text as type,
      (extract(epoch from statement_timestamp()) - extract(epoch from last_seen_at)) * 1000000 as expected
      from public.dock_card_status where card_id=1`)).rows[0];
    same(age.type, 'bigint', 'Age is a signed PostgreSQL bigint');
    same(Number(age.age_us), Number(age.expected), 'Age retains microseconds relative to this query');
    check(seconds < 0 ? Number(age.age_us) > 5000000 : Number(age.age_us) < 0, 'Stale and future observations remain distinguishable');
    await assert.rejects(submit(1, 'CAP', bills[4].id_bill), error => error.message === 'DOCK_CARD_NOT_READY'); assertions++;
    await assert.rejects(confirm(1), error => error.message === 'DOCK_MANUAL_CHECK_NOT_SAFE'); assertions++;
  }
  await report(physical);
  const pending = (await submit(1, 'CAP', bills[4].id_bill)).command;
  await ageQueue(pending.command_id);
  await owner.query('update public.dock_cards_simple set picked_up_cap_id=$1 where card_id=1', [pending.command_id]);
  same((await fetch()).code, 'EMPTY', 'Expired QUEUED CAP never dispatches');
  same((await command(pending.command_id)).status, 'EXPIRED', 'Queued expiry gets final receipt');
  same((await state())[0].current_bill_id, null, 'Only definitely unclaimed expiry clears mapping');
  same((await state())[0].picked_up_cap_id, null, 'Expiry clears proof atomically even for an inconsistent device observation');
  same((await submit(1, 'CAP', bills[4].id_bill, pending.command_id)).code, 'EXISTING', 'Dedup precedes expired state gates');
  const orphan = (await submit(1, 'CAP', bills[4].id_bill)).command;
  await fetch(); await ageSent(orphan.command_id, 61);
  same((await fetch()).code, 'EMPTY', 'Orphan SENT is never re-delivered');
  same((await command(orphan.command_id)).status, 'UNKNOWN', 'SENT older60s becomes UNKNOWN');
  check((await state())[0].needs_check && (await state())[0].current_bill_id === bills[4].id_bill, 'Orphan CAP retains mapping and needs_check');
  await report(physical); await confirm(1, orphan.command_id);
  // ESP restart reads own SENT then reports UNKNOWN, with no UART replay.
  const restartCap = (await submit(1, 'CAP', bills[5].id_bill)).command;
  await fetch();
  same((await device.query("select command_id from public.dock_commands_simple where status='SENT'")).rows.map(x => x.command_id), [restartCap.command_id], 'Device can reconcile its own SENT after startup');
  await report(null, [result(restartCap.command_id, 'UNKNOWN', 'ESP_RESTART')]);
  same((await fetch()).command, null, 'Startup UNKNOWN receipt does not requeue effect');
  await report(physical); await confirm(1, restartCap.command_id);
  // Manual exception on stale SENT changes only that unreceipted command to UNKNOWN.
  const staleSent = (await submit(1, 'CAP', bills[5].id_bill)).command;
  await fetch();
  await assert.rejects(confirm(1, staleSent.command_id), error => error.code === '55000'); assertions++;
  await ageSent(staleSent.command_id, 31);
  await confirm(1, staleSent.command_id);
  same((await command(staleSent.command_id)).status, 'UNKNOWN', 'Manual check of SENT after30s records UNKNOWN, never fake DONE');
  const doneCap = (await submit(1, 'CAP', bills[6].id_bill)).command;
  await fetch(); await report(null, [result(doneCap.command_id)]);
  const doneReceipt = await command(doneCap.command_id);
  await confirm(1, doneCap.command_id);
  same(await command(doneCap.command_id), doneReceipt, 'Manual check after lost return edge preserves DONE receipt');
  // Bill still in kitchen received (not done): CAP allowed; business CALL denied; STOP allowed.
  const cooking = (await submit(1, 'CAP', bills[1].id_bill)).command;
  await fetch(); await report(null, [result(cooking.command_id)]);
  await assert.rejects(submit(1, 'CALL', bills[1].id_bill), error => error.code === '55000'); assertions++;
  const cookingStop = (await submit(1, 'STOP', bills[1].id_bill)).command;
  same((await fetch()).command.command_id, cookingStop.command_id, 'STOP does not require kitchen done');
  await report(null, [result(cookingStop.command_id)]);
  await confirm(1, cooking.command_id);
  // Competing distinct CAPs serialize exactly one reservation, without automatically switching card.
  await report(physical);
  const races = await Promise.allSettled([submit(1, 'CAP', bills[7].id_bill), submit(1, 'CAP', bills[8].id_bill, randomUUID(), pos2)]);
  same(races.filter(x => x.status === 'fulfilled').length, 1, 'Distinct simultaneous CAPs have one winner');
  check(races.some(x => x.status === 'rejected' && x.reason.code === '55000'), 'Losing CAP receives explicit eligibility error');
  const winner = races.find(x => x.status === 'fulfilled').value.command;
  await fetch(); await report(null, [result(winner.command_id, 'UNKNOWN', 'RESULT_TIMEOUT')]);
  await report(physical); await confirm(1, winner.command_id);
  // Different cards cannot reserve the same bill concurrently.
  Object.assign(physical.cards[1], { present: 'PRESENT', rf_online: true, alarm: 'OFF', servo_calibrated: true });
  await report(physical);
  const billRace = await Promise.allSettled([submit(1, 'CAP', bills[7].id_bill), submit(2, 'CAP', bills[7].id_bill, randomUUID(), pos2)]);
  same(billRace.filter(x => x.status === 'fulfilled').length, 1, 'Concurrent same-bill CAP across cards reserves once');
  const billWinner = billRace.find(x => x.status === 'fulfilled').value.command;
  await fetch(); await report(null, [result(billWinner.command_id, 'UNKNOWN', 'RESULT_TIMEOUT')]);
  await report(physical); await confirm(billWinner.card_id, billWinner.command_id);
  // Adversarial report ordering and independent submits must not invert command/card locks.
  const work = [(await submit(1, 'CALL')).command, (await submit(2, 'CALL')).command];
  await Promise.all([fetch(), fetch(device2)]);
  const receipts = work.map(x => result(x.command_id));
  const simultaneous = await Promise.all([
    report(physical, receipts), report(null, [...receipts].reverse(), [], device2),
    submit(1, 'STOP', null, randomUUID(), pos2), confirm(2)
  ]);
  check(simultaneous.every(x => x.code === 'OK'), 'Concurrent opposite-order reports/submit/confirm complete without deadlock');
  const finalStop = (await fetch()).command;
  await report(null, [result(finalStop.command_id)]);
  // Consumer-visible regression: physical return ends card use, never the paid bill.
  const businessBeforeReturns = (await snapshot(owner, relations, functions)).rows;
  await report(physical);
  const kitchenActive = (await submit(1, 'CAP', bills[1].id_bill)).command;
  await fetch();
  await report(physical, [result(kitchenActive.command_id, 'UNKNOWN', 'MCU_RESET')]);
  check((await state())[0].active_cap_command_id === kitchenActive.command_id && (await state())[0].needs_check, 'Initial PRESENT without pickup proof cannot release a paid kitchen-active bill mapping');
  await report(pickup(randomUUID(), 1, 'PRESENT'));
  await report(pickup(kitchenActive.command_id, 2, 'PRESENT'));
  same((await state())[0].picked_up_cap_id, null, 'Null, stale and wrong-card observations cannot fabricate current pickup proof');
  await report(pickup(kitchenActive.command_id, 1, 'PRESENT'));
  same((await state())[0].active_cap_command_id, kitchenActive.command_id, 'One contradictory PRESENT/pickup observation cannot both establish proof and release the card');
  const provenButNotReturned = (await state())[0];
  await report(null, [result(kitchenActive.command_id, 'UNKNOWN', 'MCU_RESET')]);
  same((await state())[0], provenButNotReturned, 'Result-only report cannot reconcile even when stored presence is PRESENT and cloud pickup proof exists');
  await report({ cards: physical.cards.map(c => ({ ...c, present: c.card_id === 1 ? 'UNKNOWN' : c.present })) });
  same((await state())[0].active_cap_command_id, kitchenActive.command_id, 'UNKNOWN presence cannot close a proven pickup cycle');
  const busyReturn = structuredClone(physical); busyReturn.cards[0].servo_busy = true;
  await report(busyReturn);
  same((await state())[0].active_cap_command_id, kitchenActive.command_id, 'PRESENT during an active servo cycle defers return reconciliation');
  await report(pickup(kitchenActive.command_id));
  same((await state())[0].active_cap_command_id, kitchenActive.command_id, 'ABSENT retains the mapping even with matching durable cloud pickup proof');
  const resetReceipt = await command(kitchenActive.command_id);
  const resetReturn = await report(physical);
  const resetCard = (await state())[0];
  check(resetCard.current_bill_id === null && resetCard.active_cap_command_id === null && resetCard.picked_up_cap_id === null && !resetCard.needs_check, 'Fresh idle PRESENT after STM reset frees card using prior cloud proof despite null device proof');
  same(resetCard.last_return_cap_id, kitchenActive.command_id, 'Reconciled return records the exact completed card-use CAP');
  same(resetReturn.returns_ack, [], 'Automatic reconciliation does not invent an explicit device-return acknowledgement');
  same(await command(kitchenActive.command_id), resetReceipt, 'Reset return preserves the UNKNOWN servo receipt byte-for-byte');
  same((await snapshot(owner, relations, functions)).rows, businessBeforeReturns, 'Physical return leaves the paid kitchen-active bill and every business/legacy row byte-for-byte unchanged');
  // A late old event racing a new allocation cannot release or mark the replacement.
  const replacementRace = await Promise.all([
    submit(1, 'CAP', bills[7].id_bill),
    report(pickup(kitchenActive.command_id, 1, 'PRESENT'), [], [returned(kitchenActive.command_id)], device2)
  ]);
  const replacement = replacementRace[0].command;
  check((await state())[0].active_cap_command_id === replacement.command_id && (await state())[0].picked_up_cap_id === null, 'Concurrent new CAP survives a late previous-CAP pickup/return report');
  await fetch();
  await report(pickup(kitchenActive.command_id, 1, 'PRESENT'));
  await report(pickup(replacement.command_id, 2, 'PRESENT'));
  await report(physical);
  check((await state())[0].active_cap_command_id === replacement.command_id && (await state())[0].picked_up_cap_id === null, 'Stale/wrong-card proof and subsequent PRESENT cannot release a SENT replacement CAP');
  same((await report(null, [], [returned(replacement.command_id)])).returns_ack[0].code, 'APPLIED', 'Explicit matching return still frees a SENT CAP when the entire take upload was missed');
  same((await report(null, [], [returned(replacement.command_id)])).returns_ack[0].code, 'STALE', 'Duplicate explicit return stays harmless after reconciliation upgrade');
  await report(null, [result(replacement.command_id)]);
  // Each card reconciles only its own observation and CAP; an absent sibling stays out.
  await report(physical);
  const independent = [(await submit(1, 'CAP', bills[7].id_bill)).command, (await submit(2, 'CAP', bills[8].id_bill)).command];
  await fetch(); await fetch();
  const bothTaken = structuredClone(physical);
  for (let i = 0; i < 2; i++) Object.assign(bothTaken.cards[i], { present: 'ABSENT', picked_up_cap_id: independent[i].command_id });
  await report(bothTaken, independent.map(c => result(c.command_id)));
  for (const contradictoryProof of [kitchenActive.command_id, independent[1].command_id, independent[0].command_id]) {
    const contradictoryReturn = structuredClone(bothTaken);
    Object.assign(contradictoryReturn.cards[0], { present: 'PRESENT', picked_up_cap_id: contradictoryProof });
    await report(contradictoryReturn);
    const protectedReplacement = (await state())[0];
    check(protectedReplacement.active_cap_command_id === independent[0].command_id && protectedReplacement.picked_up_cap_id === independent[0].command_id,
      'PRESENT with stale, wrong-card or matching nonnull device pickup cannot release an already-proven replacement CAP');
  }
  const onlyFirstReturned = structuredClone(physical); onlyFirstReturned.cards[1].present = 'ABSENT';
  await report(onlyFirstReturned);
  const independentState = await state();
  check(independentState[0].active_cap_command_id === null && independentState[0].last_return_cap_id === independent[0].command_id, 'Idle PRESENT reconciles returned card1 independently');
  check(independentState[1].active_cap_command_id === independent[1].command_id && independentState[1].picked_up_cap_id === independent[1].command_id, 'Returning card1 cannot release the still-ABSENT card2');
  same((await report(physical, [], [returned(independent[1].command_id, 2)])).returns_ack[0].code, 'APPLIED', 'Explicit return retains APPLIED precedence when the same status also qualifies for automatic reconciliation');
  // Complete a real allocated bill in an isolated SQL transaction, then return it as device.
  // Rollback only the fixture business transition so the comprehensive baseline stays intact.
  const completedCap = (await submit(1, 'CAP', bills[8].id_bill)).command;
  await fetch(); await report(pickup(completedCap.command_id), [result(completedCap.command_id)]);
  const completionClient = await connection('authenticated', ids.pos);
  await completionClient.query('begin');
  try {
    await completionClient.query('select public.rpc_hoan_tat_don($1)', [bills[8].ma_don]);
    const completedBusiness = async () => {
      const rows = {};
      for (const table of business) rows[table] = (await completionClient.query(`select to_jsonb(t) as row from public.${table} t order by to_jsonb(t)::text`)).rows;
      return rows;
    };
    const completedBefore = await completedBusiness();
    check(completedBefore.bill.some(x => x.row.id === bills[8].id_bill && x.row.trang_thai === 'HOAN_TAT'), 'Completed-bill return regression uses a genuinely completed bill');
    await completionClient.query("select set_config('request.jwt.claim.sub',$1,true)", [ids.device]);
    await report(physical, [], [], completionClient);
    const completedCard = (await completionClient.query('select * from public.dock_cards_simple where card_id=1')).rows[0];
    check(completedCard.active_cap_command_id === null && completedCard.current_bill_id === null && completedCard.last_return_cap_id === completedCap.command_id, 'An old completed bill outside the serving list cannot prevent return reconciliation');
    await completionClient.query("select set_config('request.jwt.claim.sub',$1,true)", [ids.pos]);
    same(await completedBusiness(), completedBefore, 'Return leaves the completed bill, progress and details byte-for-byte unchanged');
  } finally { await completionClient.query('rollback'); }
  await report(physical);
  same((await state())[0].active_cap_command_id, null, 'The persisted pre-transaction pickup also reconciles normally after fixture rollback');
  const resetSql = 'select public.rpc_dock_simple_reset_cards($1,$2,$3) value';
  const reset = async (cap1, cap2, id = newHomeId(), client = pos) => (await client.query(resetSql, [cap1, cap2, id])).rows[0].value;
  const refuses = async (request, reason, code = '55000') => {
    await assert.rejects(request, e => e.code === code && e.message === reason);
    assertions++;
  };
  const refusesReset = (cap1, cap2, reason) => refuses(reset(cap1, cap2), reason);
  for (const client of [anon, kitchen, device, stranger]) await denied(client, resetSql, [null, null, randomUUID()], '42501');
  same((await owner.query("select has_function_privilege('service_role','public.rpc_dock_simple_reset_cards(uuid,uuid,uuid)','execute') as allowed")).rows[0].allowed,
    false, 'HOME has no service role grant');
  await refuses(reset(null, null, null), 'DOCK_INVALID_COMMAND', '22023');
  await refuses(reset(null, null, '00000000-0000-0000-0000-000000000000'), 'DOCK_INVALID_COMMAND', '22023');
  await refuses(reset(null, null, oldHomeId), 'DOCK_INVALID_COMMAND', '22023');
  await refuses(reset(null, null, '444f434b-1234-4000-8000-000000000001'), 'DOCK_INVALID_COMMAND', '22023');
  await refuses(reset(null, null, '444f434b-1234-8000-7000-000000000001'), 'DOCK_INVALID_COMMAND', '22023');
  await refuses(reset(null, null, collisionId), 'DOCK_COMMAND_PAYLOAD_CONFLICT', '22023');
  for (const op of ['CAP', 'CALL', 'STOP']) await refuses(submit(1, op, bills[7].id_bill, newHomeId()), 'DOCK_INVALID_COMMAND', '22023');
  await refuses(submit(1, 'HOME'), 'DOCK_INVALID_COMMAND', '22023');

  const cap1 = (await submit(1, 'CAP', bills[7].id_bill)).command.command_id;
  await refusesReset(cap1, null, 'DOCK_COMMAND_STILL_IN_FLIGHT');
  await fetch(); await report(null, [result(cap1, 'UNKNOWN', 'MCU_RESET')]);
  // A competing POS reserves card 2 under the same transaction lock as reset.
  await pos2.query('begin');
  const cap2 = (await submit(2, 'CAP', bills[8].id_bill, randomUUID(), pos2)).command.command_id;
  const staleReset = refusesReset(cap1, null, 'DOCK_CAP_CAS_MISMATCH');
  await pos2.query('commit');
  await staleReset;
  same((await state()).map(c => c.active_cap_command_id), [cap1, cap2], 'Stale pair CAS cannot clear either the original or replacement mapping');
  await refusesReset(null, cap2, 'DOCK_CAP_CAS_MISMATCH');
  await fetch();
  await refusesReset(cap1, cap2, 'DOCK_COMMAND_STILL_IN_FLIGHT');
  await ageSent(cap2, 31);
  for (const unsafe of ["present='ABSENT'", "present='UNKNOWN'", 'servo_busy=true', 'servo_calibrated=false', 'rf_online=false',
    "alarm='UNKNOWN'", "alarm='ON'", 'last_seen_at=null', "last_seen_at=clock_timestamp()-interval '6 seconds'",
    "last_seen_at=clock_timestamp()+interval '1 minute'"]) {
    await owner.query(`update public.dock_cards_simple set ${unsafe} where card_id=2`);
    const before = await state();
    await refusesReset(cap1, cap2, 'DOCK_MANUAL_CHECK_NOT_SAFE');
    same(await state(), before, 'Unsuitable second card rolls back the entire reset');
    await report(physical);
  }
  const oldSent = [cap2];
  for (const [card, op] of [[1, 'CALL'], [2, 'STOP']]) {
    const id = (await submit(card, op, op === 'CALL' ? bills[7].id_bill : null)).command.command_id;
    await refusesReset(cap1, cap2, 'DOCK_COMMAND_STILL_IN_FLIGHT');
    await fetch();
    await refusesReset(cap1, cap2, 'DOCK_COMMAND_STILL_IN_FLIGHT');
    same((await command(cap2)).status, 'SENT', 'Blocked reset does not finalize eligible old SENT commands');
    await ageSent(id, 31);
    oldSent.push(id);
  }
  await report(pickup(cap1, 1, 'PRESENT'));
  const beforeReset = await state();
  const doneHistory = await command(cap1);
  const preservedCard = ({current_bill_id, active_cap_command_id, picked_up_cap_id, needs_check, updated_at, ...rest}) => rest;
  const homeId = newHomeId();
  const homeDone = id => result(id, 'DONE', 'HOME_DONE');
  const repeated = await Promise.all([reset(cap1, cap2, homeId, admin), reset(cap1, cap2, homeId, pos2)]);
  same(repeated.map(x => x.code).sort(), ['EXISTING', 'OK'], 'Concurrent identical HOME requests create one command');
  same(repeated[0].command, repeated[1].command, 'HOME dedup returns the same current receipt');
  const { command_order: homeOrder } = repeated[0].command;
  check(/^[1-9][0-9]*$/.test(homeOrder) && typeof homeOrder === 'string', 'HOME order is a decimal string');
  same(repeated[0].command, {command_id:homeId, command_order:homeOrder, card_id:1, op:'HOME', bill_id:null, status:'QUEUED', reason:null},
    'Queued HOME uses card 1 as its dock-wide address, with no bill');
  same(await state(), beforeReset, 'Queuing HOME does not clear either mapping, proof, needs_check, or observations');
  await refuses(reset(cap1, null, homeId), 'DOCK_COMMAND_PAYLOAD_CONFLICT', '22023');
  await refuses(reset(cap1, cap2, cap1), 'DOCK_INVALID_COMMAND', '22023');
  await refuses(submit(1, 'STOP', null, homeId), 'DOCK_INVALID_COMMAND', '22023');
  same((await report(null, [homeDone(homeId)])).rejected_results, [{command_id:homeId, reason:'NOT_SENT'}],
    'Unsent HOME DONE cannot release either link');
  same(await state(), beforeReset, 'Premature DONE changes neither card');
  same(await command(cap1), doneHistory, 'Existing final receipt is untouched');
  for (const id of oldSent) {
    same((await command(id)).result_payload, {status:'UNKNOWN',reason:'MANUAL_RESET'}, 'Old SENT CAP/CALL/STOP is terminal without inventing completion');
    same((await report(null, [result(id)])).rejected_results, [{command_id:id, reason:'FINAL_MISMATCH'}], 'Late result cannot replace the reset receipt');
  }
  const blockedDuringHome = async () => {
    await refusesReset(cap1, cap2, 'DOCK_COMMAND_STILL_IN_FLIGHT');
    await refuses(submit(2, 'CAP', bills[7].id_bill), 'DOCK_HOME_PENDING');
    await refuses(submit(1, 'CALL'), 'DOCK_HOME_PENDING');
    await refuses(confirm(2, cap2), 'DOCK_HOME_PENDING');
  };
  await blockedDuringHome();
  const priorityStop = (await submit(2, 'STOP')).command.command_id;
  const claimedStop = (await fetch()).command;
  same([claimedStop.command_id, claimedStop.op, claimedStop.card_id], [priorityStop, 'STOP', 2],
    'Ordinary STOP preserves its wire operation and priority over queued HOME');
  same((await report(null, [result(priorityStop)])).results_ack, [priorityStop], 'Ordinary STOP still accepts legacy DONE/NONE');
  same((await command(priorityStop)).status, 'DONE', 'Ordinary STOP DONE/NONE stays DONE');
  const claimedHome = (await fetch()).command;
  same({id:claimedHome.command_id, card:claimedHome.card_id, op:claimedHome.op}, {id:homeId, card:1, op:'STOP'},
    'Device claims a dock-wide HOME as a legacy STOP on card 1');
  await ageSent(homeId, 31);
  await blockedDuringHome();
  same((await reset(cap1, cap2, homeId)).command.status, 'SENT', 'Same UUID reports current HOME status even when another HOME would be rejected');
  const sentStop = (await submit(1, 'STOP')).command.command_id;
  same((await fetch()).command.command_id, sentStop, 'STOP still passes while HOME is SENT and HOME does not replay');
  await report(physical, [result(sentStop)]);
  same((await state()).map(c => c.active_cap_command_id), [cap1, cap2],
    'Status with cleared device pickup proof before the HOME receipt does not reconcile tracked links');
  const beforeDone = await state();
  same((await report(null, [homeDone(homeId)])).results_ack, [homeId], 'SENT HOME DONE/HOME_DONE is acknowledged');
  const afterReset = await state();
  check(afterReset.every(c => c.current_bill_id === null && c.active_cap_command_id === null && c.picked_up_cap_id === null && !c.needs_check),
    'HOME DONE removes both links, pickup proof and needs_check atomically');
  same(afterReset.map(preservedCard), beforeDone.map(preservedCard), 'HOME DONE preserves observations, device identity and the last real return');
  same((await reset(cap1, cap2, homeId)).command.status, 'DONE', 'Dedup returns final HOME despite old expected CAPs');
  await refusesReset(cap1, cap2, 'DOCK_CAP_CAS_MISMATCH');

  const next = [(await submit(1, 'CAP', bills[7].id_bill)).command.command_id, (await submit(2, 'CAP', bills[8].id_bill)).command.command_id];
  await fetch(); await fetch();
  const nextTaken = pickup(next[0], 1, 'PRESENT');
  nextTaken.cards[1].picked_up_cap_id = next[1];
  await report(nextTaken, [...next.map(id => result(id)), homeDone(homeId)]);
  const links = async () => (await state()).map(({ current_bill_id, active_cap_command_id, picked_up_cap_id, needs_check }) =>
    ({ current_bill_id, active_cap_command_id, picked_up_cap_id, needs_check }));
  same((await links()).map(c => c.active_cap_command_id), next, 'Old HOME DONE replay never releases new mappings');
  const beforeFailure = await links();
  const unconfirmedHome = (await reset(...next)).command.command_id;
  await fetch();
  for (let attempt = 0; attempt < 2; attempt++) {
    same((await report(physical, [result(unconfirmedHome)])).results_ack, [unconfirmedHome],
      'Legacy STOP DONE/NONE for HOME is acknowledged, including exact retry');
    same(await links(), beforeFailure, 'Unconfirmed HOME cannot release links, even when pickup proof disappears');
  }
  const unconfirmed = await command(unconfirmedHome);
  same([unconfirmed.op, unconfirmed.status, unconfirmed.reason, unconfirmed.result_payload],
    ['HOME', 'UNKNOWN', 'DOCK_HOME_UNCONFIRMED', {status:'DONE',reason:'NONE'}],
    'Logical HOME is uncertain while the raw legacy device payload remains available for retry ACK');
  same((await report(null, [homeDone(unconfirmedHome)])).rejected_results,
    [{command_id:unconfirmedHome, reason:'FINAL_MISMATCH'}], 'A changed receipt cannot override final uncertainty');
  same(await links(), beforeFailure, 'No late completion can release links after legacy DONE/NONE');
  for (const terminal of ['FAILED', 'UNKNOWN', 'EXPIRED', 'RESULT_TIMEOUT']) {
    const id = (await reset(...next)).command.command_id;
    if (terminal === 'EXPIRED') {
      await ageQueue(id);
      same((await fetch()).command, null, 'Expired HOME is never dispatched');
    } else {
      same((await fetch()).command.command_id, id, 'Fresh HOME attempt is dispatchable again');
      if (terminal === 'RESULT_TIMEOUT') {
        await ageSent(id, 61);
        same((await fetch()).command, null, 'Orphaned HOME is never dispatched again');
      } else {
        await report(physical, [result(id, terminal, terminal === 'FAILED' ? 'NOT_CALIBRATED' : 'MCU_RESET')]);
      }
    }
    const receipt = await command(id);
    same(receipt.status, terminal === 'RESULT_TIMEOUT' ? 'UNKNOWN' : terminal, 'HOME not-DONE records its own terminal outcome');
    if (receipt.status === 'UNKNOWN') await report(physical);
    same(await links(), beforeFailure, 'Non-DONE HOME and ambiguous post-HOME telemetry preserve links and pickup proof');
    same((await report(null, [homeDone(id)])).rejected_results, [{command_id:id, reason:'FINAL_MISMATCH'}],
      'Late DONE after non-DONE HOME cannot clear either link');
  }

  const conflictHome = (await reset(...next)).command.command_id;
  await fetch();
  // The public writers forbid replacement while HOME is pending. Force one as the owner to exercise the completion CAS.
  const replaced = independent[1].command_id;
  await owner.query('update public.dock_cards_simple set active_cap_command_id=$1,picked_up_cap_id=null where card_id=2', [replaced]);
  const beforeConflict = await links();
  for (let attempt = 0; attempt < 2; attempt++) {
    same((await report(physical, [homeDone(conflictHome)])).results_ack, [conflictHome], 'Physical DONE is acknowledged even when the pair CAS cannot commit');
    same(await links(), beforeConflict, 'A replacement on either card rejects the entire HOME CAS');
  }
  const conflict = (await reset(...next, conflictHome)).command;
  same([conflict.status, conflict.reason], ['UNKNOWN', 'DOCK_CAP_CAS_MISMATCH'], 'A physical DONE is not exposed as reset success after CAS mismatch');

  const partialHome = (await reset(next[0], replaced)).command.command_id;
  await fetch();
  same((await report(null, [], [returned(next[0])])).returns_ack[0].code, 'APPLIED', 'Independent explicit return is allowed while HOME is pending');
  same((await state()).map(c => c.active_cap_command_id), [null, replaced], 'An explicit return only clears its own card before HOME DONE');
  await report(null, [homeDone(partialHome)]);
  same((await state()).map(c => c.active_cap_command_id), [null, null], 'HOME DONE accepts one independently cleared card and clears the other');
  const emptyHome = (await reset(null, null)).command.command_id;
  await fetch();
  const beforeEmpty = await state();
  await report(null, [homeDone(emptyHome)]);
  same((await command(emptyHome)).status, 'DONE', 'Manual HOME also works when neither card is assigned');
  same(await state(), beforeEmpty, 'HOME DONE does not rewrite already clear cards');
  same(await snapshot(owner, relations, functions), baseline, 'All dock flows leave business/legacy rows, schema, ACLs, sequence and publications unchanged');
  console.log(`PASS: ${assertions} local simple-dock upgrade/security/concurrency assertions.`);
  console.log('LIMIT: isolated embedded PostgreSQL/Auth fixture and real provision SQL body only; no hosted apply/provision/drift/backup, psql CLI, Auth/JWT/PostgREST/Realtime, UART/RF or hardware proof.');
} finally {
  await Promise.all(clients.map(client => client.end().catch(() => {})));
  await pg.stop().catch(() => {});
  await rm(directory, { recursive: true, force: true, maxRetries: 20, retryDelay: 100 });
}
