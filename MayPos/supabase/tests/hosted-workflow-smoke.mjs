import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { config, request, password } from './hosted-session.mjs';

// Explicit opt-in: this is a real hosted business-flow test, not a mocked app.
if (!process.argv.includes('--write-test-data')) {
  console.log('Run with --write-test-data to create a marked test category, menu item and order on the configured project.');
  console.log('Existing data is not changed or deleted. Passwords are entered privately. Realtime is not tested here.');
  process.exit(0);
}
const tokens = new Map();
let checks = 0;
function check(condition, message) { assert.ok(condition, message); checks++; console.log(`PASS: ${message}`); }
async function rpc(role, name, data) {
  const result = await request(`/rest/v1/rpc/${name}`, {token:tokens.get(role), method:'POST',data});
  if (result.status!==200) throw new Error(`${name}: HTTP ${result.status}, ${result.body?.code ?? ''}, ${result.body?.message ?? 'No JSON result'}`);
  return result.body;
}
try {
  console.log(`Target: ${config.supabaseUrl}`);
  console.log('Creates only marked test data. No existing rows or roles will be edited/deleted.');
  // Authenticate every role before creating any test data.
  for (const role of ['admin','pos','kitchen']) {
    const secret = await password(role);
    const login = await request('/auth/v1/token?grant_type=password', {method:'POST',data:{email:config.accounts[role],password:secret}});
    check(login.status===200 && typeof login.body?.access_token==='string', `${role} signed in`);
    tokens.set(role,login.body.access_token);
  }
  const fixtureId = randomUUID();
  const itemCode = `SMOKE-${fixtureId}`;
  const category = await rpc('admin','rpc_luu_danh_muc',{p_ten:`[KIỂM THỬ] ${fixtureId}`,p_thu_tu:999});
  check(typeof category.id==='string','Admin creates marked test category');
  console.log(`Test category id: ${category.id}`);
  const menuPayload = {p_ma_mon:itemCode,p_id_danh_muc:category.id,p_ten:'[KIỂM THỬ] Cà phê sữa',p_gia:30000,p_anh:null,p_hien:true};
  const menu = await rpc('admin','rpc_luu_mon',menuPayload);
  check(menu.ma_mon===itemCode && Number(menu.gia)===30000,'Admin creates marked test item');
  console.log(`Test item code: ${itemCode}`);
  const confirmation = randomUUID();
  console.log(`Payment confirmation UUID: ${confirmation}`);
  const payment = {p_ma_xac_nhan:confirmation,p_mon:[{ma_mon:itemCode,ten_mon:menuPayload.p_ten,don_gia:30000,so_luong:2}],p_ghi_chu:`[KIỂM THỬ ${fixtureId}] Ít đường, không đá`,p_ma_the:null};
  const bill = await rpc('pos','rpc_xac_nhan_thanh_toan',payment);
  check(Number(bill.tong_tien)===60000 && bill.ma_the===null && typeof bill.ma_don==='string','POS pays snapshot with correct total, without dock');
  console.log(`Test order: ${bill.ma_don}`);
  const replay = await rpc('pos','rpc_xac_nhan_thanh_toan',payment);
  assert.deepEqual(replay,bill); checks++; console.log('PASS: same payment UUID returns the same result');
  const orders = await request(`/rest/v1/bill?ma_xac_nhan=eq.${confirmation}&select=id,ma_don,trang_thai,tong_tien`,{token:tokens.get('pos')});
  check(orders.status===200 && orders.body?.length===1 && orders.body[0].trang_thai==='DA_THANH_TOAN','Exactly one paid order exists for the test confirmation');
  const conflict = await request('/rest/v1/rpc/rpc_xac_nhan_thanh_toan',{token:tokens.get('pos'),method:'POST',data:{...payment,p_ghi_chu:'Changed test payload'}});
  check(conflict.status>=400 && conflict.body?.code==='22023','Same confirmation with different payload is rejected');
  const projection = await rpc('kitchen','rpc_doc_don_bep',{p_ma_don:bill.ma_don});
  check(projection.length===1 && projection[0].mon.length===1 && projection[0].mon[0].ten_mon===menuPayload.p_ten && projection[0].mon[0].so_luong===2 && projection[0].ghi_chu===payment.p_ghi_chu,'Kitchen receives complete Vietnamese order snapshot');
  check(!JSON.stringify(projection).includes('don_gia')&&!JSON.stringify(projection).includes('tong_tien'),'Populated kitchen projection contains no prices or total');
  const raw = await request(`/rest/v1/bill?ma_don=eq.${encodeURIComponent(bill.ma_don)}&select=id,tong_tien`,{token:tokens.get('kitchen')});
  check(raw.status===200 && Array.isArray(raw.body) && raw.body.length===0,'Kitchen RLS hides an existing order monetary row');
  const earlyComplete = await request('/rest/v1/rpc/rpc_hoan_tat_don',{token:tokens.get('pos'),method:'POST',data:{p_ma_don:bill.ma_don}});
  check(earlyComplete.status>=400 && earlyComplete.body?.code==='55000','POS cannot complete before kitchen done');
  const received = await rpc('kitchen','rpc_bep_nhan_don',{p_ma_don:bill.ma_don});
  check(received.bep_nhan_luc!==null && received.bep_xong_luc===null,'Kitchen receipt saved');
  const receivedAgain = await rpc('kitchen','rpc_bep_nhan_don',{p_ma_don:bill.ma_don});
  assert.deepEqual(receivedAgain,received); checks++; console.log('PASS: repeated receipt preserves timestamp/version');
  const done = await rpc('kitchen','rpc_bep_lam_xong',{p_ma_don:bill.ma_don});
  check(done.bep_xong_luc!==null && done.ket_thuc_luc===null,'Kitchen completion saved');
  const doneAgain = await rpc('kitchen','rpc_bep_lam_xong',{p_ma_don:bill.ma_don});
  assert.deepEqual(doneAgain,done); checks++; console.log('PASS: repeated kitchen completion preserves timestamp/version');
  const ready = await request(`/rest/v1/bill?ma_don=eq.${encodeURIComponent(bill.ma_don)}&select=trang_thai`,{token:tokens.get('pos')});
  check(ready.status===200 && ready.body?.[0]?.trang_thai==='BEP_DA_XONG','POS sees kitchen-done order');
  const complete = await rpc('pos','rpc_hoan_tat_don',{p_ma_don:bill.ma_don});
  check(complete.ket_thuc_luc!==null,'POS manually completes without card-return gate');
  const completedAgain = await rpc('pos','rpc_hoan_tat_don',{p_ma_don:bill.ma_don});
  assert.deepEqual(completedAgain,complete); checks++; console.log('PASS: repeated POS completion preserves result');
  const active = await rpc('kitchen','rpc_doc_don_bep',{});
  check(Array.isArray(active) && !active.some(order=>order.ma_don===bill.ma_don),'Completed test order leaves active kitchen snapshot');
  const ended = await request(`/rest/v1/tien_trinh_bep?ma_don=eq.${encodeURIComponent(bill.ma_don)}&select=ma_don,ket_thuc_luc,phien_ban`,{token:tokens.get('kitchen')});
  check(ended.status===200 && ended.body?.length===1 && ended.body[0].ket_thuc_luc!==null,'Kitchen can read ended progress for completion notifications');
  const lateDone = await rpc('kitchen','rpc_bep_lam_xong',{p_ma_don:bill.ma_don});
  check(lateDone.bep_xong_luc===done.bep_xong_luc,'Late kitchen retry preserves original done timestamp');
  const finalOrder = await request(`/rest/v1/bill?ma_don=eq.${encodeURIComponent(bill.ma_don)}&select=trang_thai`,{token:tokens.get('pos')});
  check(finalOrder.status===200 && finalOrder.body?.[0]?.trang_thai==='HOAN_TAT','Late kitchen retry cannot regress completed order');
  const hidden = await rpc('admin','rpc_luu_mon',{...menuPayload,p_hien:false});
  check(hidden.hien===false,'Only the newly created test menu item is hidden after success');
  console.log(`PASS: ${checks} hosted workflow checks. Test order ${bill.ma_don} remains marked in history; its menu item is hidden.`);
  console.log('LIMIT: Realtime WebSocket delivery and Java/Android UI are not exercised by this script.');
} catch (error) {
  console.error(`Workflow smoke failed: ${error.message}`);
  console.error('No automatic deletion. Any test data already created remains marked; use printed IDs to inspect it. Do not send passwords or tokens in chat.');
  process.exitCode = 1;
} finally {
  for (const [role,token] of tokens) {
    try {
      const response = await request('/auth/v1/logout?scope=local',{token,method:'POST'});
      if (response.status!==204) { console.error(`${role} test logout HTTP ${response.status}`); process.exitCode=1; }
    } catch { console.error(`${role} test logout failed`); process.exitCode=1; }
  }
}
