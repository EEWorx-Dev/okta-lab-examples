'use strict';
// Minimal Okta token inline hook. Plain node:http, no dependencies.
const http = require('node:http');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');

function loadTiers(file) {
  const map = new Map();
  for (const raw of fs.readFileSync(file, 'utf8').split(/\r?\n/)) {
    const line = raw.trim();
    if (!line || line.startsWith('#')) continue;
    const [login, tier] = line.split(',').map((s) => s.trim());
    if (!login || !tier || login.toLowerCase() === 'login') continue;
    map.set(login.toLowerCase(), tier);
  }
  return map;
}

// Constant-time comparison: hash both sides so lengths always match.
function secretMatches(provided, expected) {
  if (typeof provided !== 'string' || !expected) return false;
  const a = crypto.createHash('sha256').update(provided).digest();
  const b = crypto.createHash('sha256').update(expected).digest();
  return crypto.timingSafeEqual(a, b);
}

function extractLogin(body) {
  const d = (body && body.data) || {};
  return (d.identity && d.identity.claims && d.identity.claims.sub) ||
    (d.context && d.context.user && d.context.user.profile && d.context.user.profile.login) ||
    null;
}

function buildPatch(tier) {
  return { commands: [{ type: 'com.okta.access.patch',
    value: [{ op: 'add', path: '/claims/customerTier', value: tier }] }] };
}

const pretty = (o) => JSON.stringify(o, null, 2);
const stamp = () => new Date().toISOString();

function createServer({ secret, tiersFile = path.join(__dirname, 'tiers.csv'), log = console.log } = {}) {
  const tiers = loadTiers(tiersFile);
  const send = (res, code, obj) => {
    const out = typeof obj === 'string' ? obj : JSON.stringify(obj);
    res.writeHead(code, { 'Content-Type': 'application/json' });
    res.end(out);
  };

  return http.createServer((req, res) => {
    const url = (req.url || '').split('?')[0];
    if (req.method === 'GET' && url === '/healthz') return send(res, 200, { status: 'UP' });
    if (!(req.method === 'POST' && url === '/okta/token')) return send(res, 404, { error: 'not found' });

    const chunks = [];
    let size = 0;
    req.on('data', (c) => { size += c.length; if (size > 1e6) req.destroy(); else chunks.push(c); });
    req.on('end', () => {
      const raw = Buffer.concat(chunks).toString('utf8');
      let body = null;
      try { body = JSON.parse(raw); } catch { /* handled below */ }
      const hasAuth = !!req.headers.authorization;
      log(`${stamp()} === HOOK REQUEST ===\n` + pretty({
        method: req.method, path: url,
        headers: { 'content-type': req.headers['content-type'], authorization: hasAuth ? '***MASKED***' : '(absent)' },
        body: body === null ? raw : body,
      }));

      let status, response;
      if (!secretMatches(req.headers.authorization, secret)) {
        status = 401; response = { error: 'unauthorized' };
      } else if (body === null) {
        status = 400; response = { error: 'invalid JSON' };
      } else {
        const login = extractLogin(body);
        const tier = (login && tiers.get(String(login).toLowerCase())) || 'standard';
        status = 200; response = buildPatch(tier);
      }
      log(`${stamp()} === HOOK RESPONSE ===\n` + pretty({ status, body: response }));
      send(res, status, response);
    });
  });
}

module.exports = { createServer, loadTiers, secretMatches, extractLogin, buildPatch };

if (require.main === module) {
  const secret = process.env.HOOK_SECRET;
  if (!secret) { console.error('HOOK_SECRET is required (full value incl. "Basic " prefix)'); process.exit(1); }
  const port = Number(process.env.PORT || 8082);
  const tiersFile = process.env.TIERS_FILE || path.join(__dirname, 'tiers.csv');
  createServer({ secret, tiersFile }).listen(port, '0.0.0.0', () =>
    console.log(`node-token-hook listening on :${port} (tiers: ${tiersFile})`));
}
