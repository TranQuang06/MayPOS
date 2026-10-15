import assert from 'node:assert/strict';
import { config, request, password } from './hosted-session.mjs';
let checks = 0;
function check(condition, label) { assert.ok(condition, label); checks++; console.log(`PASS: ${label}`); }
try {
  const health = await request('/auth/v1/health');
  console.log(`Auth health HTTP ${health.status}`);
  check(health.status === 200, 'Hosted Auth responds with supplied publishable key');
  for (const route of ['/rest/v1/bill?select=id&limit=1', '/rest/v1/tien_trinh_bep?select=id&limit=1']) {
    const response = await request(route);
    console.log(`${route} HTTP ${response.status}`);
    check([401,403].includes(response.status) && response.body?.code === '42501', 'Anonymous business-table access denied');
  }
  if (!process.argv.includes('--public-only')) {
    for (const role of ['pos','kitchen','admin']) {
      const secret = await password(role);
      const login = await request('/auth/v1/token?grant_type=password', {method:'POST',data:{email:config.accounts[role],password:secret}});
      check(login.status===200 && typeof login.body?.access_token==='string', `${role} signs in through hosted Auth`);
      const token = login.body.access_token;
      try {
        const progress = await request('/rest/v1/tien_trinh_bep?select=id,ma_don,phien_ban&limit=1',{token});
        check(progress.status===200 && Array.isArray(progress.body), `${role} reads safe progress API`);
        if (role==='kitchen') {
          const raw = await request('/rest/v1/bill?select=id,tong_tien&limit=1',{token});
          check(raw.status===200 && Array.isArray(raw.body) && raw.body.length===0, 'Kitchen raw Bill read is filtered by RLS');
          const projection = await request('/rest/v1/rpc/rpc_doc_don_bep',{token,method:'POST',data:{}});
          check(projection.status===200 && Array.isArray(projection.body), 'Kitchen authorized read RPC is reachable');
          check(!JSON.stringify(projection.body).includes('tong_tien')&&!JSON.stringify(projection.body).includes('don_gia'), 'Kitchen projection contains no monetary fields');
          if (projection.body.length===0) console.log('LIMIT: no active orders; projection shape/field behavior on populated rows not exercised.');
        } else {
          const menu = await request('/rest/v1/mon?select=ma_mon,ten,gia&limit=1',{token});
          check(menu.status===200 && Array.isArray(menu.body), `${role} reads menu API`);
        }
      } finally {
        const logout = await request('/auth/v1/logout?scope=local',{token,method:'POST'});
        check(logout.status===204, `${role} test session signed out`);
      }
    }
  }
  console.log(`PASS: ${checks} hosted read-only checks. No menu, orders or role rows written.`);
  console.log('LIMIT: public-only does not test login. This script never tests write RPCs or Realtime WebSocket delivery.');
} catch (error) {
  console.error(`Hosted smoke failed: ${error.message}`);
  process.exitCode = 1;
}
