'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { createServer, secretMatches, extractLogin } = require('./server');

const SECRET = 'Basic dGVzdC1zZWNyZXQtZm9yLXRlc3Rz';
const logs = [];
let server, base;
test.before(async () => {
  server = createServer({ secret: SECRET, log: (m) => logs.push(m) });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  base = `http://127.0.0.1:${server.address().port}`;
});
test.after(() => server.close());

const payload = (sub) => ({ eventType: 'com.okta.oauth2.tokens.transform', data: { identity: { claims: { sub } }, context: { user: { profile: { login: sub } } } } });
const post = (body, auth) => fetch(`${base}/okta/token`, { method: 'POST',
  headers: { 'content-type': 'application/json', ...(auth ? { authorization: auth } : {}) }, body: JSON.stringify(body) });

test('healthz', async () => assert.strictEqual((await fetch(`${base}/healthz`)).status, 200));
test('wrong secret -> 401', async () => assert.strictEqual((await post(payload('a@b.c'), 'Basic nope')).status, 401));
test('missing secret -> 401', async () => assert.strictEqual((await post(payload('a@b.c'))).status, 401));
test('known user gets tier (case-insensitive)', async () => {
  const r = await post(payload('Elisha.Ebenezer@eeworx.dev'), SECRET);
  assert.strictEqual(r.status, 200);
  assert.deepStrictEqual(await r.json(), { commands: [{ type: 'com.okta.access.patch',
    value: [{ op: 'add', path: '/claims/customerTier', value: 'gold' }] }] });
});
test('unknown user gets standard', async () => {
  const j = await (await post(payload('nobody@example.com'), SECRET)).json();
  assert.strictEqual(j.commands[0].value[0].value, 'standard');
});
test('falls back to context.user.profile.login', () =>
  assert.strictEqual(extractLogin({ data: { context: { user: { profile: { login: 'x@y.z' } } } } }), 'x@y.z'));
test('secretMatches', () => {
  assert.ok(secretMatches(SECRET, SECRET));
  assert.ok(!secretMatches('x', SECRET));
  assert.ok(!secretMatches(undefined, SECRET));
});
test('logs have markers and never contain the secret', () => {
  const all = logs.join('\n');
  assert.ok(all.includes('=== HOOK REQUEST ==='));
  assert.ok(all.includes('=== HOOK RESPONSE ==='));
  assert.ok(all.includes('***MASKED***'));
  assert.ok(!all.includes(SECRET));
});
