# node-token-hook: a minimal Node.js Okta token inline hook

Adds a `customerTier` claim to access tokens. Same secret, same claim and same tier data as the Java
`hooks-api` (`/okta/token`), but in about 100 lines of plain Node (no dependencies, Node 20+).

| File | Purpose |
|---|---|
| `server.js` | The hook: `POST /okta/token`, `GET /healthz`, request/response logging |
| `tiers.csv` | `login,tier` lookup (case-insensitive); anyone else gets `standard` |
| `server.test.js` | `node --test` tests |
| `sample-request.json` | A sample Okta token-hook payload |
| `Dockerfile` | Container image (node:22-alpine) |

## Run locally
```bash
export HOOK_SECRET="$(cat ~/Downloads/hooks-secret.txt)"  # full value, including the "Basic " prefix; never commit this file
node server.js                                            # listens on :8082 (override with PORT)
curl -i localhost:8082/healthz
node --test                                               # run the tests
```

## Try it with a sample request
```bash
curl -s -X POST localhost:8082/okta/token \
  -H 'Content-Type: application/json' -H "Authorization: $HOOK_SECRET" \
  -d @sample-request.json
# {"commands":[{"type":"com.okta.access.patch","value":[{"op":"add","path":"/claims/customerTier","value":"gold"}]}]}
```
A wrong or missing `Authorization` value returns `401`. The login is read from
`data.identity.claims.sub`, falling back to `data.context.user.profile.login`.

## What gets logged
Every call prints `=== HOOK REQUEST ===` (headers with Authorization masked as `***MASKED***`, plus the
full pretty-printed body) and `=== HOOK RESPONSE ===` (status and body). The secret is never logged.

## Okta setup
1. **Workflow > Inline Hooks > Add Inline Hook > Token**.
2. **Name:** `Day6 Node Token Hook`. **URL:** `https://node-hooks.okta-lab.eeworx.dev/okta/token`.
3. **Authentication field:** `Authorization`. **Authentication secret:** the full contents of the secret
   file, including `Basic `.
4. Save. (The Java hook and this one use the same secret.)
5. **Security > API > Authorization Servers > Orders** (`aus1aar5e2ue7vQNB698`) > **Access Policies** >
   edit the rule the SPA uses > **Use this inline hook** > pick `Day6 Node Token Hook` > save.
   Only one token inline hook can be attached per rule, so detach the Java one first.
6. Sign in again at https://spa.okta-lab.eeworx.dev/ and decode the new access token at jwt.io:
   it carries `customerTier`.
7. Clean up afterwards: set the rule's inline hook back to none.

## Deployment (VPS)
Runs as the `node-hooks` service in `~/okta-lab/lab-code/https-lab/vps/docker-compose.yml`, source in
`vps/node-hooks/`, secret in `vps/node-hooks.env`, routed by Caddy as `node-hooks.okta-lab.eeworx.dev`.
```bash
ssh mgw-server 'cd ~/okta-lab/lab-code/https-lab/vps && docker compose logs -f node-hooks'
```
