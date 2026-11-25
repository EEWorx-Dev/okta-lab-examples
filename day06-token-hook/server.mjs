// Day 6 - Lab 6.3: token inline hook that adds claims (Node.js 18+, Express)
//   npm install express
//   export HOOK_SECRET='{a long random value}'
//   node server.mjs   -> :8083 (PORT). v1.6: public HTTPS URL https://{px}-token-hook.okta-lab.eeworx.dev/okta/token
//                       via the lab tunnel (lab-code/https-lab/participant/lab-tunnel.sh); ngrok still works.
import express from "express";
import { timingSafeEqual } from "node:crypto";
import fs from "node:fs";
import https from "node:https";

const app = express();
app.set("trust proxy", true);                         // behind Caddy / frp: honour X-Forwarded-*
app.use(express.json());
const SECRET = process.env.HOOK_SECRET || "";
// Simulated external data store (e.g. a CRM or entitlement service)
const tiers = { "asha.rao@example.com": "gold" };

function authorized(req) {
  const got = Buffer.from(req.get("authorization") || "");
  const want = Buffer.from(SECRET);
  return SECRET && got.length === want.length && timingSafeEqual(got, want);
}

app.post("/okta/token", (req, res) => {
  if (!authorized(req)) return res.sendStatus(401);
  const data = req.body?.data ?? {};
  // Same lookup as Okta's guide (preferred_username in the ID token), with fallbacks
  const login = data.identity?.claims?.preferred_username ?? data.context?.user?.profile?.login ?? data.access?.claims?.sub;
  const tier = tiers[login?.toLowerCase()] ?? "standard";
  console.log(`token hook for ${login}: tier=${tier}`);
  // Respond well within 3 s. Paths are relative to the token; "add" a new claim.
  const commands = [{ type: "com.okta.access.patch", value: [{ op: "add", path: "/claims/customerTier", value: tier }] }];
  if (data.identity) {   // only patch the ID token when one is being minted (scope openid)
    commands.push({ type: "com.okta.identity.patch", value: [{ op: "add", path: "/claims/customerTier", value: tier }] });
  }
  res.json({ commands });
});

app.get("/healthz", (_req, res) => res.json({ status: "ok", app: "token-hook" }));

const PORT = Number(process.env.PORT || 8083);
const BASE = (process.env.APP_BASE_URL || "").replace(/\/+$/, "");
const tls = process.env.TLS_CERT_FILE && process.env.TLS_KEY_FILE;   // optional local HTTPS (mkcert)
const onListen = () => console.log(`Token hook listening on ${tls ? "https" : "http"}://localhost:${PORT}/okta/token` +
  (BASE ? `; register ${BASE}/okta/token in Okta` : ""));
if (tls) https.createServer({ cert: fs.readFileSync(process.env.TLS_CERT_FILE), key: fs.readFileSync(process.env.TLS_KEY_FILE) }, app).listen(PORT, onListen);
else app.listen(PORT, onListen);
