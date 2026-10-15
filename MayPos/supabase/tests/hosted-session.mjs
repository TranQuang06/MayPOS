import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
export const config = JSON.parse(await readFile(new URL('../client-config.json', import.meta.url), 'utf8'));
const endpoint = new URL(config.supabaseUrl);
assert.equal(endpoint.protocol, 'https:');
export async function request(route, {token, method = 'GET', data} = {}) {
  const response = await fetch(new URL(route, endpoint), {
    method, signal: AbortSignal.timeout(20000),
    headers: {apikey: config.publishableKey, ...(token ? {Authorization: `Bearer ${token}`} : {}), ...(data ? {'Content-Type': 'application/json'} : {})},
    ...(data ? {body: JSON.stringify(data)} : {})
  });
  const text = await response.text();
  let body;
  try { body = text ? JSON.parse(text) : null; } catch { body = null; }
  return {status: response.status, body};
}
export async function password(role) {
  const variable = `${role.toUpperCase()}_PASSWORD`;
  if (process.env[variable]) return process.env[variable];
  if (!process.stdin.isTTY) throw new Error(`Missing ${variable}: run in a terminal to enter password privately. Do not send passwords in chat.`);
  process.stdout.write(`Password for ${config.accounts[role]} (hidden): `);
  return new Promise((resolve, reject) => {
    let value = '';
    const previous = Boolean(process.stdin.isRaw);
    function finish() { process.stdin.removeListener('data', onData); process.stdin.setRawMode(previous); process.stdin.pause(); process.stdout.write('\n'); }
    function onData(buffer) {
      for (const char of buffer.toString('utf8')) {
        if (char === '\u0003') { finish(); reject(new Error('Cancelled')); return; }
        if (char === '\r' || char === '\n') { finish(); resolve(value); return; }
        if (char === '\u007f' || char === '\b') value = value.slice(0, -1);
        else if (char >= ' ') value += char;
      }
    }
    process.stdin.setRawMode(true); process.stdin.resume(); process.stdin.on('data', onData);
  });
}
