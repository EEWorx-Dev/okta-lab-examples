#!/usr/bin/env bash
# Rollback only FirstBank lab objects listed in data/created-ids.json.
# Does not deactivate or delete any pre-existing users, the trainer app,
# the default auth server, or Orders configuration.
#
# Akshaya Bombay (00u1aa3uuxdvlff2T698) was DEACTIVATED (not deleted) to free a
# trial slot and is NOT in this script. After demo users are removed, reactivate
# her with:
#   POST /api/v1/users/00u1aa3uuxdvlff2T698/lifecycle/activate?sendEmail=false
# Backup: /workspace/okta-labs/banking-lab/backup/user-akshaya-bombay-00u1aa3uuxdvlff2T698.json
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
if [[ -z "${OKTA_API_TOKEN:-}" ]]; then
  echo "OKTA_API_TOKEN is not set. Export it, then re-run." >&2
  exit 1
fi
python3 - << 'PY'
import json, os, urllib.request, urllib.error, pathlib

BASE = "https://trial-9871328.okta.com"
TOKEN = os.environ["OKTA_API_TOKEN"]
ids = json.loads(pathlib.Path("data/created-ids.json").read_text())

# Safety: never delete these known pre-existing user IDs
PROTECTED_USERS = {
    "00u1aa3uuxdvlff2T698", "00u19xaa33f4rB9pv698", "00u19y1gkpxE1Tkkh698",
    "00u1a0axa9yc8ZZ2b698", "00u1a8ldsihzpWQhz698", "00u1a8le8frHgPZE1698",
    "00u1a8lgkgnztzyuo698", "00u1a8lqadddmeMdM698", "00u1a8lz23otuLJMN698",
    "00u1a8m0qehYt6qzu698",
}
PROTECTED_APPS = {"0oa1aa1tfuezsOtEa698", "0oa1aap11kh4VkwIn698", "0oa1aaksgtqfuJMmc698", "0oa1abh6qd0xDfVR0698"}
PROTECTED_AS = {"aus1aa4pu14crKta4698", "aus1aar5e2ue7vQNB698", "default"}

def api(method, path, body=None):
    headers = {"Accept": "application/json", "Authorization": "SSWS " + TOKEN}
    data = None
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(
        BASE + path,
        headers=headers,
        data=data,
        method=method,
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return resp.status, resp.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()

def step(label, method, path, body=None):
    st, _ = api(method, path, body)
    print(f"{label}: HTTP {st}")
    return st

# 1) Apps: unassign group, deactivate, delete (web then mobile)
app = (ids.get("app") or {}).get("id")
mobile = (ids.get("mobileApp") or {}).get("id")
group = (ids.get("group") or {}).get("id")
for label, aid in (("web app", app), ("mobile app", mobile)):
    if not aid:
        continue
    if aid in PROTECTED_APPS:
        raise SystemExit("Refusing to delete a protected app: " + aid)
    if group:
        step(f"Unassign group from {label}", "DELETE", f"/api/v1/apps/{aid}/groups/{group}")
    step(f"Deactivate {label}", "POST", f"/api/v1/apps/{aid}/lifecycle/deactivate")
    step(f"Delete {label}", "DELETE", f"/api/v1/apps/{aid}")

# 2) Policies (FirstBank only)
rule = (ids.get("accessRule") or {}).get("id")
pol = (ids.get("accessPolicy") or {}).get("id")
erule = (ids.get("enrollmentRule") or {}).get("id")
epol = (ids.get("enrollmentPolicy") or {}).get("id")
if rule and pol:
    step("Delete access rule", "DELETE", f"/api/v1/policies/{pol}/rules/{rule}")
if pol:
    step("Delete access policy", "DELETE", f"/api/v1/policies/{pol}")
if erule and epol:
    step("Delete enrollment rule", "DELETE", f"/api/v1/policies/{epol}/rules/{erule}")
if epol:
    step("Delete enrollment policy", "DELETE", f"/api/v1/policies/{epol}")

# 3) Demo users only
for u in ids.get("users") or []:
    uid = u.get("id")
    if not uid:
        continue
    if uid in PROTECTED_USERS:
        print("SKIP protected user", uid)
        continue
    login = u.get("login") or u.get("custId")
    # deactivate first if activated, then delete
    step(f"Deactivate demo user {login}", "POST", f"/api/v1/users/{uid}/lifecycle/deactivate")
    step(f"Delete demo user {login}", "DELETE", f"/api/v1/users/{uid}")

# 4) Group last
if group:
    step("Delete FirstBank Customers group", "DELETE", f"/api/v1/groups/{group}")

# 5) Dedicated FirstBank authorization server last (never Orders or default)
aus = (ids.get("authorizationServer") or {}).get("id")
if aus:
    if aus in PROTECTED_AS:
        raise SystemExit("Refusing to delete a protected authorization server: " + aus)
    step("Deactivate FirstBank Banking AS", "POST", f"/api/v1/authorizationServers/{aus}/lifecycle/deactivate")
    step("Delete FirstBank Banking AS", "DELETE", f"/api/v1/authorizationServers/{aus}")

# 6) Restore Passkeys RP ID first (org-wide). Do this before deleting the custom domain.
# Backup is the method JSON from before the RP ID was registered. The pending
# fb.eeworx.dev RP ID is enabled=false until the _oktaverification TXT is added;
# restore anyway so class passkeys stay on the default Okta domain.
rpid = ids.get("webauthnRpId") or {}
backup_path = pathlib.Path(rpid.get("backup") or "/workspace/okta-labs/banking-lab/backup/webauthn-method-aut19xaa35dJ3QBEW698-before-rpid.json")
auth_id = rpid.get("authenticatorId") or "aut19xaa35dJ3QBEW698"
if backup_path.exists():
    body = json.loads(backup_path.read_text())
    body.pop("_links", None)
    step("Restore Passkeys WebAuthn method (remove pending custom RP ID)", "PUT", f"/api/v1/authenticators/{auth_id}/methods/webauthn", body)
else:
    print("SKIP RP ID restore: backup file not found at", backup_path)

# 7) Trusted Origin for https://fb.eeworx.dev
toid = (ids.get("trustedOrigin") or {}).get("id")
if toid:
    step("Delete Trusted Origin https://fb.eeworx.dev", "DELETE", f"/api/v1/trustedOrigins/{toid}")

# 8) Custom domain login.fb.eeworx.dev (now COMPLETED). Does not touch the default trial domain.
dom = (ids.get("customDomain") or {}).get("id")
if dom and dom != "default":
    step("Delete custom domain login.fb.eeworx.dev", "DELETE", f"/api/v1/domains/{dom}")

print("Rollback finished. Pre-existing users (including Akshaya, who was only deactivated), trainer app, Orders server, default auth server, Class-Lab Web App, and the Passkeys authenticator itself were not deleted.")
print("RP ID restore uses the backup method JSON (no custom rpId). If a custom RP ID was enabled, Elisha and Vishal would need to re-enroll passkeys anyway.")
print("To restore Akshaya: POST /api/v1/users/00u1aa3uuxdvlff2T698/lifecycle/activate?sendEmail=false")
PY
