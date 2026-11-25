// Day 6 - Lab 6.2: event hook receiver (Node.js 18+, Express)
//   npm install express
//   export HOOK_SECRET='{a long random value}'   # same value you register as the Authorization header secret
//   export LAB_PREFIX={px}                       # shared training org: only report events about YOUR objects
//   node server.mjs   -> :8082 (PORT). v1.6: public HTTPS URL https://{px}-event-hook.okta-lab.eeworx.dev/okta/events
//                       via the lab tunnel (lab-code/https-lab/participant/lab-tunnel.sh); ngrok/cloudflared still work.
import express from "express";
import { timingSafeEqual } from "node:crypto";
import fs from "node:fs";
import https from "node:https";

const app = express();
app.set("trust proxy", true);                         // behind Caddy / frp: honour X-Forwarded-*
app.use(express.json());
const SECRET = process.env.HOOK_SECRET || "";
const PREFIX = (process.env.LAB_PREFIX || "").trim().toLowerCase();
const seen = new Set();                                  // at-least-once delivery -> dedupe by eventId

function authorized(req) {
  const got = Buffer.from(req.get("authorization") || "");
  const want = Buffer.from(SECRET);
  return SECRET && got.length === want.length && timingSafeEqual(got, want);
}

// One-time verification: echo the challenge header back as {"verification": "..."}
app.get("/okta/events", (req, res) => {
  if (!authorized(req)) return res.sendStatus(401);
  res.json({ verification: req.get("x-okta-verification-challenge") });
});

// Delivery: acknowledge fast (Okta waits up to 3 s), then process.
app.post("/okta/events", (req, res) => {
  if (!authorized(req)) return res.sendStatus(401);
  res.sendStatus(200);
  for (const ev of req.body?.data?.events ?? []) {
    if (seen.has(ev.uuid)) { console.log(`duplicate ${ev.uuid} ignored`); continue; }
    seen.add(ev.uuid);
    const who = (ev.target || []).map((t) => t.alternateId).join(", ");
    // In a shared org a hook sees everyone's events; skip those that don't mention your prefix.
    if (PREFIX && !who.toLowerCase().includes(`${PREFIX}-`)) { console.log(`skipped ${ev.eventType} (not ${PREFIX}-*)`); continue; }
    console.log(`${ev.published} ${ev.eventType} -> ${who} (eventId ${ev.uuid})`);
  }
});

app.get("/healthz", (_req, res) => res.json({ status: "ok", app: "event-hook" }));

const PORT = Number(process.env.PORT || 8082);
const BASE = (process.env.APP_BASE_URL || "").replace(/\/+$/, "");
const tls = process.env.TLS_CERT_FILE && process.env.TLS_KEY_FILE;   // optional local HTTPS (mkcert)
const onListen = () => console.log(`Event hook listening on ${tls ? "https" : "http"}://localhost:${PORT}/okta/events` +
  (BASE ? `; register ${BASE}/okta/events in Okta` : ""));
if (tls) https.createServer({ cert: fs.readFileSync(process.env.TLS_CERT_FILE), key: fs.readFileSync(process.env.TLS_KEY_FILE) }, app).listen(PORT, onListen);
else app.listen(PORT, onListen);
