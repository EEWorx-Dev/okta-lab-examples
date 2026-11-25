// Offline mock of a few Okta Management API endpoints, for practising pagination, 429 handling
// and idempotent re-runs without touching a real org (and without using up the 10 active users).
//   node mock-okta.mjs   ->  http://localhost:9000   (export OKTA_DOMAIN=http://localhost:9000 OKTA_TOKEN=test)
// Behaviour: every 4th request returns 429 with X-Rate-Limit-Reset 2 s ahead; lists page with Link rel="next".
import http from "node:http";
const users = new Map(); let seq = 0, calls = 0;
const groups = new Map([["00gSALES", new Set()]]);
const send = (res, code, body, headers = {}) => { res.writeHead(code, { "Content-Type": "application/json", ...headers }); res.end(body === undefined ? "" : JSON.stringify(body)); };
const rl = () => ({ "X-Rate-Limit-Limit": "50", "X-Rate-Limit-Remaining": "10", "X-Rate-Limit-Reset": String(Math.floor(Date.now() / 1000) + 2) });
http.createServer((req, res) => {
  let raw = ""; req.on("data", (c) => (raw += c)); req.on("end", () => {
    const u = new URL(req.url, "http://localhost:9000"); calls++;
    if (!req.headers.authorization) return send(res, 401, { errorCode: "E0000011", errorSummary: "Invalid token provided", errorId: "mock-401" });
    if (calls % 4 === 0) return send(res, 429, { errorCode: "E0000047", errorSummary: "API call exceeded rate limit due to too many requests.", errorId: "mock-429" }, rl());
    let m;
    if (req.method === "GET" && u.pathname === "/api/v1/users") {
      const all = [...users.values()]; const limit = Number(u.searchParams.get("limit") || 200); const after = Number(u.searchParams.get("after") || 0);
      const page = all.slice(after, after + limit); const h = rl();
      if (after + limit < all.length) h.Link = `<http://localhost:9000/api/v1/users?limit=${limit}&after=${after + limit}>; rel="next"`;
      return send(res, 200, page, h);
    }
    if (req.method === "GET" && (m = u.pathname.match(/^\/api\/v1\/users\/(.+)$/))) {
      const key = decodeURIComponent(m[1]); const hit = [...users.values()].find((x) => x.id === key || x.profile.login === key);
      return hit ? send(res, 200, hit, rl()) : send(res, 404, { errorCode: "E0000007", errorSummary: `Not found: Resource not found: ${key} (User)`, errorId: "mock-404" }, rl());
    }
    if (req.method === "POST" && u.pathname === "/api/v1/users") {
      const body = JSON.parse(raw || "{}");
      if ([...users.values()].some((x) => x.profile.login === body.profile?.login))
        return send(res, 400, { errorCode: "E0000001", errorSummary: "Api validation failed: login", errorCauses: [{ errorSummary: "login: An object with this field already exists in the current organization" }], errorId: "mock-400" }, rl());
      const id = `00umock${String(++seq).padStart(3, "0")}`;
      const user = { id, status: u.searchParams.get("activate") === "false" ? "STAGED" : "ACTIVE", profile: body.profile };
      users.set(id, user); return send(res, 200, user, rl());
    }
    if (req.method === "PUT" && (m = u.pathname.match(/^\/api\/v1\/groups\/([^/]+)\/users\/([^/]+)$/))) {
      if (!groups.has(m[1])) return send(res, 404, { errorCode: "E0000007", errorSummary: "Not found", errorId: "mock-404g" });
      groups.get(m[1]).add(m[2]); return send(res, 204, undefined, rl());
    }
    send(res, 404, { errorCode: "E0000022", errorSummary: "The endpoint does not support the provided HTTP method", errorId: "mock-x" });
  });
}).listen(9000, () => console.log("mock Okta on http://localhost:9000 (group id 00gSALES)"));
