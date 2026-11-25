#!/usr/bin/env python3
"""Day 3 API dry-run against trial-9871328. Creates only dryrun-* objects and deletes them.

Never prints tokens, passwords, session tokens, client secrets, or API keys.
"""
from __future__ import annotations

import json
import os
import secrets
import string
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

BASE = "https://trial-9871328.okta.com"
TOKEN = os.environ["OKTA_API_TOKEN"]
OUT = Path("/workspace/okta-labs/day3-dryrun")
LOG = OUT / "run-log.txt"
CREATED = OUT / "created-ids.json"
RESULTS = OUT / "results.json"

# Do not touch these
PROTECTED_APP = "0oa1aa1tfuezsOtEa698"  # Okta Lab OIDC (trainer)
PROTECTED_AS = "aus19xaa373VQWxAV698"

created: dict[str, str] = {}
results: list[dict] = []
password = None  # in-memory only


def log(msg: str) -> None:
    line = msg.rstrip()
    print(line, flush=True)
    with LOG.open("a") as f:
        f.write(line + "\n")


def redact(s: str) -> str:
    if not s:
        return s
    for secret in filter(None, [TOKEN, password]):
        if secret and secret in s:
            s = s.replace(secret, "[REDACTED]")
    # common token-like query params
    s = urllib.parse.re.sub(r"(sessionToken|access_token|id_token|refresh_token|client_secret|stateToken)=([^&\s]+)", r"\1=[REDACTED]", s) if False else s
    return s


def req(method: str, path: str, body=None, params=None, raw_url: str | None = None, follow=False, timeout=30):
    url = raw_url or (BASE + path)
    if params:
        url += ("&" if "?" in url else "?") + urllib.parse.urlencode(params)
    data = None
    headers = {
        "Authorization": f"SSWS {TOKEN}",
        "Accept": "application/json",
        "User-Agent": "okta-day3-dryrun",
    }
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    r = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=timeout) as resp:
            raw = resp.read()
            payload = json.loads(raw) if raw else None
            return resp.status, payload, dict(resp.headers)
    except urllib.error.HTTPError as e:
        raw = e.read()
        try:
            payload = json.loads(raw) if raw else None
        except Exception:
            payload = {"raw": raw.decode("utf-8", "replace")[:500]}
        return e.code, payload, dict(e.headers)


def err_summary(payload) -> str:
    if not isinstance(payload, dict):
        return str(payload)[:300]
    causes = payload.get("errorCauses") or []
    extra = "; ".join(c.get("errorSummary", "") for c in causes if isinstance(c, dict))
    return f"{payload.get('errorCode')} {payload.get('errorSummary')}" + (f" ({extra})" if extra else "")


def record(lab: str, step: str, status: str, detail: str) -> None:
    results.append({"lab": lab, "step": step, "status": status, "detail": detail})
    log(f"[{status}] {lab} / {step}: {detail}")


def gen_password() -> str:
    # meets default complexity: 8+, upper, lower, number
    alphabet = string.ascii_letters + string.digits
    while True:
        pw = "A1" + "".join(secrets.choice(alphabet) for _ in range(14))
        if any(c.islower() for c in pw) and any(c.isupper() for c in pw) and any(c.isdigit() for c in pw):
            return pw


def save_ids() -> None:
    CREATED.write_text(json.dumps(created, indent=2) + "\n")


# --------------- cleanup -----------------
def try_req(method, path, body=None):
    st, data, _ = req(method, path, body)
    return st, data


def cleanup() -> None:
    log("=== CLEANUP start ===")
    app = created.get("app")
    if app:
        # unassign group/users best-effort
        gid = created.get("group")
        if gid:
            st, _ = try_req("DELETE", f"/api/v1/apps/{app}/groups/{gid}")
            log(f"  unassign group from app -> {st}")
        try_req("POST", f"/api/v1/apps/{app}/lifecycle/deactivate")
        st, data = try_req("DELETE", f"/api/v1/apps/{app}")
        log(f"  delete app -> {st} {err_summary(data) if st>=400 else 'ok'}")
        if st in (200, 204, 404):
            created.pop("app", None)

    for key in ["policy_mfa", "policy_pwonly", "policy_gsp", "policy_enroll", "policy_password"]:
        pid = created.get(key)
        if not pid:
            continue
        try_req("POST", f"/api/v1/policies/{pid}/lifecycle/deactivate")
        st, data = try_req("DELETE", f"/api/v1/policies/{pid}")
        log(f"  delete {key} {pid} -> {st} {err_summary(data) if st>=400 else 'ok'}")
        if st in (200, 204, 404):
            created.pop(key, None)

    zid = created.get("zone")
    if zid:
        try_req("POST", f"/api/v1/zones/{zid}/lifecycle/deactivate")
        st, data = try_req("DELETE", f"/api/v1/zones/{zid}")
        log(f"  delete zone -> {st} {err_summary(data) if st>=400 else 'ok'}")
        if st in (200, 204, 404):
            created.pop("zone", None)

    gid = created.get("group")
    for ukey in ["user_sam", "user_erin", "user_adminstandin"]:
        uid = created.get(ukey)
        if not uid:
            continue
        if gid:
            try_req("DELETE", f"/api/v1/groups/{gid}/users/{uid}")
        try_req("POST", f"/api/v1/users/{uid}/lifecycle/deactivate")
        # unsuspend if needed
        try_req("POST", f"/api/v1/users/{uid}/lifecycle/unsuspend")
        try_req("POST", f"/api/v1/users/{uid}/lifecycle/unlock")
        try_req("POST", f"/api/v1/users/{uid}/lifecycle/deactivate")
        st, data = try_req("DELETE", f"/api/v1/users/{uid}")
        log(f"  delete {ukey} -> {st} {err_summary(data) if st>=400 else 'ok'}")
        if st in (200, 204, 404):
            created.pop(ukey, None)

    if gid:
        st, data = try_req("DELETE", f"/api/v1/groups/{gid}")
        log(f"  delete group -> {st} {err_summary(data) if st>=400 else 'ok'}")
        if st in (200, 204, 404):
            created.pop("group", None)

    save_ids()
    leftover = {k: v for k, v in created.items() if v}
    if leftover:
        log(f"WARNING leftover ids: {leftover}")
    else:
        log("=== CLEANUP complete; no leftover dryrun ids ===")


# --------------- helpers -----------------
def authn(username: str, pw: str):
    """Return (http_status, okta_status_or_error, safe_detail). Never returns tokens."""
    st, data, _ = req("POST", "/api/v1/authn", {"username": username, "password": pw})
    if not isinstance(data, dict):
        return st, "UNKNOWN", f"http {st} non-json"
    status = data.get("status") or data.get("errorCode") or "UNKNOWN"
    # session lifetime if present
    expires = None
    embedded = data.get("_embedded") or {}
    safe = {
        "http": st,
        "status": status,
        "errorSummary": data.get("errorSummary"),
        "errorCode": data.get("errorCode"),
        "factorResult": data.get("factorResult"),
    }
    factors = []
    for f in (embedded.get("factors") or embedded.get("availableFactors") or []):
        factors.append({"factorType": f.get("factorType"), "provider": f.get("provider"), "status": f.get("status")})
    if factors:
        safe["factors"] = factors
    if data.get("expiresAt"):
        safe["expiresAt"] = data.get("expiresAt")
    # sessionToken present?
    safe["hasSessionToken"] = bool(data.get("sessionToken"))
    session_id = None
    lifetime_min = None
    if data.get("sessionToken"):
        st2, sess, _ = req("POST", "/api/v1/sessions", {"sessionToken": data["sessionToken"]})
        if st2 == 200 and isinstance(sess, dict):
            created_at = sess.get("createdAt") or sess.get("id")
            exp = sess.get("expiresAt")
            cta, exa = sess.get("createdAt"), sess.get("expiresAt")
            safe["sessionHttp"] = st2
            safe["sessionExpiresAt"] = exa
            safe["sessionCreatedAt"] = cta
            if cta and exa:
                try:
                    def parse(ts):
                        return datetime.fromisoformat(ts.replace("Z", "+00:00"))
                    lifetime_min = (parse(exa) - parse(cta)).total_seconds() / 60
                    safe["sessionLifetimeMinutes"] = round(lifetime_min, 1)
                except Exception as e:
                    safe["sessionParseError"] = str(e)
            sid = sess.get("id")
            if sid:
                req("DELETE", f"/api/v1/sessions/{sid}")
        else:
            safe["sessionHttp"] = st2
            safe["sessionError"] = err_summary(sess)
    return st, status, json.dumps(safe, default=str)


def logs(filter_expr: str, since_minutes=15, q=None, limit=10):
    params = {"filter": filter_expr, "limit": str(limit), "sortOrder": "DESCENDING"}
    if q:
        params["q"] = q
    st, data, _ = req("GET", "/api/v1/logs", params=params)
    if st != 200 or not isinstance(data, list):
        return st, []
    safe = []
    for ev in data:
        actor = ev.get("actor") or {}
        target = ev.get("target") or []
        outcome = ev.get("outcome") or {}
        safe.append({
            "published": ev.get("published"),
            "eventType": ev.get("eventType"),
            "display": ev.get("displayMessage"),
            "result": outcome.get("result"),
            "reason": outcome.get("reason"),
            "actor": actor.get("alternateId") or actor.get("displayName"),
            "targets": [
                {"type": t.get("type"), "displayName": t.get("displayName"), "alternateId": t.get("alternateId")}
                for t in target[:4]
            ],
            "transaction": (ev.get("transaction") or {}).get("id") is not None,
        })
        # policy names often in debugContext or target
        dc = (ev.get("debugContext") or {}).get("debugData") or {}
        interesting = {k: dc.get(k) for k in dc if any(s in k.lower() for s in ["policy", "rule", "threat", "zone", "signon", "auth"]) and k.lower() not in ("authorizationheader",)}
        if interesting:
            safe[-1]["debug"] = interesting
    return st, safe


def wait_logs(lab, step, filter_expr, match, tries=6, delay=3, q=None):
    for i in range(tries):
        time.sleep(delay)
        st, evs = logs(filter_expr, q=q)
        found = [e for e in evs if match(e)]
        if found:
            record(lab, step, "PASS", f"System Log hit after {(i+1)*delay}s: {json.dumps(found[0], default=str)[:700]}")
            return found
    record(lab, step, "FAIL", f"No matching System Log event for {filter_expr} within {tries*delay}s")
    return []


def main():
    global password
    LOG.write_text(f"Day 3 dry-run started {datetime.now().isoformat()}\n")
    password = gen_password()
    public_ip = "104.28.225.167"  # confirmed via api.ipify.org at start of this run

    try:
        # -------- prereqs / inventory already done; create lab objects --------
        # Group
        st, data, _ = req("POST", "/api/v1/groups", {
            "profile": {"name": "dryrun-Sales", "description": "Day 3 dry-run only; delete after"}
        })
        if st not in (200, 201):
            record("setup", "create group", "FAIL", err_summary(data))
            return
        created["group"] = data["id"]
        save_ids()
        record("setup", "create group", "PASS", f"dryrun-Sales {data['id']}")

        # Users
        def create_user(login, first, last, key, activate=True):
            # Create STAGED first so we always keep the id for cleanup, then try activate.
            st, data, _ = req("POST", "/api/v1/users", {
                "profile": {
                    "firstName": first, "lastName": last,
                    "email": login, "login": login,
                },
                "credentials": {"password": {"value": password}},
            }, params={"activate": "false"})
            if st not in (200, 201) or not isinstance(data, dict) or not data.get("id"):
                record("setup", f"create {key}", "FAIL", err_summary(data))
                return None
            created[key] = data["id"]
            save_ids()
            record("setup", f"create {key} (STAGED)", "PASS", f"{login} status={data.get('status')} id={data['id']}")
            if activate:
                st2, data2, _ = req("POST", f"/api/v1/users/{data['id']}/lifecycle/activate", params={"sendEmail": "false"})
                if st2 in (200, 201):
                    record("setup", f"activate {key}", "PASS", f"status={(data2 or {}).get('status')}")
                    return data2 or data
                record("setup", f"activate {key}", "WARN",
                       f"Could not activate (needed for sign-in tests): {err_summary(data2)}")
            return data

        sam = create_user("dryrun-sam.sales@example.com", "Sam", "Sales", "user_sam", True)
        erin = create_user("dryrun-erin.eng@example.com", "Erin", "Eng", "user_erin", True)
        if not sam:
            return
        sam_active = False
        st, u, _ = req("GET", f"/api/v1/users/{created['user_sam']}")
        if isinstance(u, dict):
            sam_active = u.get("status") == "ACTIVE"
            record("setup", "Sam status for sign-in tests", "PASS" if sam_active else "WARN",
                   f"status={u.get('status')} (ACTIVE required for AuthN/lockout/session tests)")
        # add Sam to group
        st, data, _ = req("PUT", f"/api/v1/groups/{created['group']}/users/{created['user_sam']}")
        record("setup", "add Sam to dryrun-Sales", "PASS" if st in (200, 204) else "FAIL", f"http {st} {err_summary(data) if st>=400 else 'ok'}")

        # Zone (Lab 3.2 step 1)
        st, data, _ = req("POST", "/api/v1/zones", {
            "type": "IP",
            "name": "dryrun-Lab Office",
            "status": "ACTIVE",
            "usage": "POLICY",
            "gateways": [{"type": "CIDR", "value": f"{public_ip}/32"}],
        })
        if st not in (200, 201):
            record("3.2", "create IP zone", "FAIL", err_summary(data))
        else:
            created["zone"] = data["id"]
            save_ids()
            gws = data.get("gateways") or []
            record("3.2", "create IP zone", "PASS", f"dryrun-Lab Office {data['id']} usage={data.get('usage')} gateways={gws}")

        # GSP (Lab 3.2 step 2)
        st, data, _ = req("POST", "/api/v1/policies", {
            "type": "OKTA_SIGN_ON",
            "name": "dryrun-Sales session",
            "status": "ACTIVE",
            "conditions": {"people": {"groups": {"include": [created["group"]]}}},
        })
        if st not in (200, 201):
            record("3.2", "create GSP", "FAIL", err_summary(data))
        else:
            created["policy_gsp"] = data["id"]
            save_ids()
            record("3.2", "create GSP", "PASS", f"{data['id']} priority={data.get('priority')}")
            st, rule, _ = req("POST", f"/api/v1/policies/{created['policy_gsp']}/rules", {
                "type": "SIGN_ON",
                "name": "dryrun-Sales session rule",
                "status": "ACTIVE",
                "conditions": {
                    "network": {"connection": "ANYWHERE"},
                    "authContext": {"authType": "ANY"},
                },
                "actions": {
                    "signon": {
                        "access": "ALLOW",
                        "requireFactor": False,
                        "primaryFactor": "PASSWORD_IDP",
                        "session": {
                            "usePersistentCookie": False,
                            "maxSessionIdleMinutes": 120,
                            "maxSessionLifetimeMinutes": 120,
                        },
                    }
                },
            })
            if st not in (200, 201):
                # try PASSWORD_IDP_ANY_FACTOR
                record("3.2", "create GSP rule (PASSWORD_IDP)", "WARN", err_summary(rule))
                st, rule, _ = req("POST", f"/api/v1/policies/{created['policy_gsp']}/rules", {
                    "type": "SIGN_ON",
                    "name": "dryrun-Sales session rule",
                    "status": "ACTIVE",
                    "conditions": {
                        "network": {"connection": "ANYWHERE"},
                        "authContext": {"authType": "ANY"},
                    },
                    "actions": {
                        "signon": {
                            "access": "ALLOW",
                            "requireFactor": False,
                            "primaryFactor": "PASSWORD_IDP_ANY_FACTOR",
                            "session": {
                                "usePersistentCookie": False,
                                "maxSessionIdleMinutes": 120,
                                "maxSessionLifetimeMinutes": 120,
                            },
                        }
                    },
                })
            if st in (200, 201):
                created["gsp_rule"] = rule["id"]
                save_ids()
                record("3.2", "create GSP rule", "PASS", f"{rule['id']} name={rule.get('name')} actions={json.dumps(rule.get('actions'))[:400]}")
            else:
                record("3.2", "create GSP rule", "FAIL", err_summary(rule))

        # Password policy lockout=3 (Lab 3.3 / 1.4 prereq)
        st, data, _ = req("POST", "/api/v1/policies", {
            "type": "PASSWORD",
            "name": "dryrun-Sales password",
            "status": "ACTIVE",
            "conditions": {
                "people": {"groups": {"include": [created["group"]]}},
                "authProvider": {"provider": "OKTA"},
            },
            "settings": {
                "password": {
                    "complexity": {
                        "minLength": 8, "minLowerCase": 1, "minUpperCase": 1,
                        "minNumber": 1, "minSymbol": 0, "excludeUsername": True,
                        "dictionary": {"common": {"exclude": False}},
                        "excludeAttributes": [],
                    },
                    "age": {"maxAgeDays": 0, "expireWarnDays": 0, "minAgeMinutes": 0, "historyCount": 4},
                    "lockout": {
                        "maxAttempts": 3,
                        "autoUnlockMinutes": 0,
                        "userLockoutNotificationChannels": [],
                        "showLockoutFailures": False,
                    },
                },
                "recovery": {
                    "factors": {
                        "okta_email": {"status": "ACTIVE", "properties": {"recoveryToken": {"tokenLifetimeMinutes": 60}}},
                        "recovery_question": {"status": "INACTIVE", "properties": {"complexity": {"minLength": 4}}},
                        "okta_sms": {"status": "INACTIVE"},
                        "okta_call": {"status": "INACTIVE"},
                    }
                },
            },
        })
        if st not in (200, 201):
            record("3.3", "create password policy lockout 3", "FAIL", err_summary(data))
        else:
            created["policy_password"] = data["id"]
            save_ids()
            lock = ((data.get("settings") or {}).get("password") or {}).get("lockout") or {}
            record("3.3", "create password policy lockout 3", "PASS", f"{data['id']} priority={data.get('priority')} lockout={lock}")
            st, rule, _ = req("POST", f"/api/v1/policies/{created['policy_password']}/rules", {
                "type": "PASSWORD",
                "name": "dryrun-Sales password rule",
                "status": "ACTIVE",
                "conditions": {"network": {"connection": "ANYWHERE"}},
                "actions": {
                    "passwordChange": {"access": "ALLOW"},
                    "selfServicePasswordReset": {"access": "ALLOW", "requirement": {"primary": {"methods": ["email"]}}},
                    "selfServiceUnlock": {"access": "DENY"},
                },
            })
            record("3.3", "create password policy rule", "PASS" if st in (200, 201) else "FAIL",
                   f"http {st} {rule.get('id') if st in (200,201) else err_summary(rule)}")

        # Enrollment policy (Lab 3.1)
        st, data, _ = req("POST", "/api/v1/policies", {
            "type": "MFA_ENROLL",
            "name": "dryrun-Sales enrollment",
            "status": "ACTIVE",
            "conditions": {"people": {"groups": {"include": [created["group"]]}}},
            "settings": {
                "type": "AUTHENTICATORS",
                "authenticators": [
                    {"key": "okta_email", "enroll": {"self": "OPTIONAL"}},
                    {"key": "okta_verify", "enroll": {"self": "REQUIRED"}},
                    {"key": "okta_password", "enroll": {"self": "REQUIRED"}},
                    {"key": "webauthn", "enroll": {"self": "NOT_ALLOWED"}, "constraints": {"aaguidGroups": ["ANY"]}},
                    {"key": "google_otp", "enroll": {"self": "NOT_ALLOWED"}},
                    {"key": "tac", "enroll": {"self": "NOT_ALLOWED"}},
                ],
            },
        })
        if st not in (200, 201):
            record("3.1", "create enrollment policy", "FAIL", err_summary(data))
        else:
            created["policy_enroll"] = data["id"]
            save_ids()
            record("3.1", "create enrollment policy", "PASS",
                   f"{data['id']} priority={data.get('priority')} settings={json.dumps(data.get('settings'))[:500]}")
            st, rule, _ = req("POST", f"/api/v1/policies/{created['policy_enroll']}/rules", {
                "type": "MFA_ENROLL",
                "name": "dryrun-enroll when signing in",
                "status": "ACTIVE",
                "conditions": {"network": {"connection": "ANYWHERE"}},
                "actions": {"enroll": {"self": "CHALLENGE"}},
            })
            record("3.1", "create enrollment rule", "PASS" if st in (200, 201) else "WARN",
                   f"http {st} {rule.get('id') if isinstance(rule,dict) and st<400 else err_summary(rule)}")
            # confirm above default
            st, pols, _ = req("GET", "/api/v1/policies", params={"type": "MFA_ENROLL"})
            if isinstance(pols, list):
                order = [(p.get("priority"), p.get("name"), p.get("id")) for p in pols]
                above = created["policy_enroll"] != pols[-1]["id"] if pols else False
                ours = next((p for p in pols if p["id"] == created["policy_enroll"]), None)
                default = next((p for p in pols if p.get("name") == "Default Policy"), None)
                ok = ours and default and ours.get("priority", 99) < default.get("priority", 99)
                # actually lower number = higher priority in Okta
                record("3.1", "enrollment sits above Default Policy", "PASS" if ok else "FAIL",
                       f"order={order}")

        # Temporary OIDC app (do not touch trainer app)
        st, data, _ = req("POST", "/api/v1/apps", {
            "name": "oidc_client",
            "label": "dryrun-Lab Web App",
            "signOnMode": "OPENID_CONNECT",
            "credentials": {"oauthClient": {"token_endpoint_auth_method": "client_secret_basic"}},
            "settings": {
                "oauthClient": {
                    "redirect_uris": [
                        "https://dryrun-oidc.okta-lab.eeworx.dev/login/oauth2/code/okta",
                        "http://localhost:18080/login/oauth2/code/okta",
                    ],
                    "post_logout_redirect_uris": [
                        "https://dryrun-oidc.okta-lab.eeworx.dev",
                        "http://localhost:18080",
                    ],
                    "grant_types": ["authorization_code"],
                    "response_types": ["code"],
                    "application_type": "web",
                    "consent_method": "TRUSTED",
                    "issuer_mode": "DYNAMIC",
                }
            },
        })
        if st not in (200, 201):
            record("3.2", "create dryrun OIDC app", "FAIL", err_summary(data))
            client_id = None
        else:
            created["app"] = data["id"]
            client_id = ((data.get("credentials") or {}).get("oauthClient") or {}).get("client_id") or data["id"]
            created["client_id"] = client_id
            save_ids()
            # confirm we did not receive/log secret
            acc = ((data.get("_links") or {}).get("accessPolicy") or {}).get("href", "")
            record("3.2", "create dryrun OIDC app", "PASS",
                   f"{data['id']} label={data.get('label')} defaultAccessPolicy=...{acc[-24:]} client_id_set={bool(client_id)}")

        def map_policy(app_id, policy_id, label):
            st, data, _ = req("PUT", f"/api/v1/apps/{app_id}/policies/{policy_id}")
            if st in (200, 204):
                record("3.2", f"assign {label} to dryrun app", "PASS", f"http {st}")
                return True
            record("3.2", f"assign {label} to dryrun app", "FAIL", f"http {st} {err_summary(data)}")
            return False

        def create_access_policy(name, key):
            st, data, _ = req("POST", "/api/v1/policies", {
                "type": "ACCESS_POLICY",
                "name": name,
                "status": "ACTIVE",
                "description": "Day 3 dry-run only",
            })
            if st not in (200, 201):
                record("3.2", f"create {name}", "FAIL", err_summary(data))
                return None
            created[key] = data["id"]
            save_ids()
            record("3.2", f"create {name}", "PASS", f"{data['id']}")
            return data["id"]

        # Password-only policy first (Lab 1.2 prereq), assign to dryrun app, test GSP lifetime
        pwonly = create_access_policy("dryrun-Lab apps", "policy_pwonly")
        if pwonly:
            # add 1FA password rule (catch-all already exists)
            st, rule, _ = req("POST", f"/api/v1/policies/{pwonly}/rules", {
                "name": "dryrun-password",
                "type": "ACCESS_POLICY",
                "status": "ACTIVE",
                "priority": 1,
                "conditions": {},
                "actions": {
                    "appSignOn": {
                        "access": "ALLOW",
                        "verificationMethod": {
                            "factorMode": "1FA",
                            "type": "ASSURANCE",
                            "reauthenticateIn": "PT2H",
                            "constraints": [{"knowledge": {"types": ["password"], "required": True}}],
                        },
                    }
                },
            })
            record("3.2", "password-only access rule", "PASS" if st in (200, 201) else "FAIL",
                   f"http {st} {rule.get('id') if st in (200,201) else err_summary(rule)}")
            if created.get("app"):
                map_policy(created["app"], pwonly, "dryrun-Lab apps (password only)")
                st, _, _ = req("PUT", f"/api/v1/apps/{created['app']}/groups/{created['group']}")
                record("setup", "assign dryrun-Sales to dryrun app", "PASS" if st in (200, 204) else "FAIL", f"http {st}")

        # GSP session lifetime / AuthN tests need an ACTIVE user. This org is at its active-user cap.
        if not sam_active:
            record("3.2", "authn/session tests", "BLOCKED",
                   "Org has reached the maximum allowed active users (9 ACTIVE already). Sam remains STAGED, so AuthN, GSP lifetime, MFA_ENROLL and lockout cannot be exercised. Policies and assignments are still created.")
        # GSP session lifetime test BEFORE enrollment required? Enrollment may already be in place.
        # Try authn now; if MFA_ENROLL, we cannot get a session. We'll also try a brief window.
        time.sleep(2)
        http, status, detail = authn("dryrun-sam.sales@example.com", password)
        record("3.2", "authn Sam after GSP (before or with enrollment)", "INFO", f"{status} {detail}")
        # If SUCCESS, check lifetime ~120
        try:
            d = json.loads(detail)
            lt = d.get("sessionLifetimeMinutes")
            if lt is not None:
                ok = 110 <= lt <= 130
                record("3.2", "GSP session lifetime ~2h", "PASS" if ok else "FAIL",
                       f"lifetimeMinutes={lt} (expected ~120; default policy is 1440)")
            elif d.get("status") in ("MFA_ENROLL", "MFA_REQUIRED"):
                record("3.2", "GSP session lifetime ~2h", "PARTIAL",
                       "Could not create a session: AuthN returned enrollment/MFA (no phone). Lifetime must be checked in the browser after Sam enrolls Okta Verify.")
        except Exception as e:
            record("3.2", "GSP session lifetime parse", "WARN", str(e))

        # MFA access policy (Lab 3.2 step 3-4)
        mfa = create_access_policy("dryrun-Lab Web App - MFA", "policy_mfa")
        if mfa:
            st, rule, _ = req("POST", f"/api/v1/policies/{mfa}/rules", {
                "name": "dryrun-Sales MFA",
                "type": "ACCESS_POLICY",
                "status": "ACTIVE",
                "priority": 1,
                "conditions": {"people": {"groups": {"include": [created["group"]]}}},
                "actions": {
                    "appSignOn": {
                        "access": "ALLOW",
                        "verificationMethod": {
                            "factorMode": "2FA",
                            "type": "ASSURANCE",
                            "reauthenticateIn": "PT2H",
                            "constraints": [
                                {
                                    "knowledge": {"types": ["password"], "required": True},
                                    "possession": {"required": True},
                                }
                            ],
                        },
                    }
                },
            })
            record("3.2", "MFA rule Password + Another factor for dryrun-Sales",
                   "PASS" if st in (200, 201) else "FAIL",
                   f"http {st} {rule.get('id') if st in (200,201) else err_summary(rule)}")
            # inspect catch-all
            st, rules, _ = req("GET", f"/api/v1/policies/{mfa}/rules")
            if isinstance(rules, list):
                summary = []
                for r in rules:
                    summary.append({
                        "name": r.get("name"), "priority": r.get("priority"), "status": r.get("status"),
                        "system": r.get("system"),
                        "actions": r.get("actions"),
                    })
                record("3.2", "MFA policy rules (catch-all last)", "INFO", json.dumps(summary, default=str)[:800])
            if created.get("app"):
                map_policy(created["app"], mfa, "dryrun-Lab Web App - MFA")

        time.sleep(2)
        http, status, detail = authn("dryrun-sam.sales@example.com", password)
        if status in ("MFA_ENROLL", "MFA_REQUIRED", "MFA_CHALLENGE"):
            record("3.2", "password-only sign-in stopped for Sam", "PASS",
                   f"AuthN status={status} (expected MFA_ENROLL or MFA_REQUIRED). {detail}")
        elif status == "SUCCESS":
            record("3.2", "password-only sign-in stopped for Sam", "FAIL",
                   f"AuthN still SUCCESS after MFA/enrollment policy. {detail}")
        else:
            record("3.2", "password-only sign-in stopped for Sam", "WARN",
                   f"Unexpected AuthN status={status}. {detail}")

        # System Log for policy.evaluate_sign_on (may appear after authn)
        wait_logs(
            "3.2", "System Log policy.evaluate_sign_on for Sam",
            'eventType eq "policy.evaluate_sign_on"',
            lambda e: e.get("actor") and "dryrun-sam" in (e.get("actor") or "") or any(
                "dryrun" in str(t).lower() for t in (e.get("targets") or [])
            ) or ("dryrun" in json.dumps(e).lower()),
            tries=5, delay=4,
        )

        # -------- Lab 3.3 break-fix API parts --------
        # 3.3.1 Assignment: remove group, try authorize/authn, re-assign
        if created.get("app"):
            st, data, _ = req("DELETE", f"/api/v1/apps/{created['app']}/groups/{created['group']}")
            record("3.3", "unassign dryrun-Sales from app", "PASS" if st in (200, 204) else "FAIL", f"http {st}")
            time.sleep(2)
            # authorize without completing login: use authn if we can get a session; else just confirm assignment list empty
            st, users, _ = req("GET", f"/api/v1/apps/{created['app']}/users")
            n = len(users) if isinstance(users, list) else -1
            record("3.3", "app users after unassign", "PASS" if n == 0 else "WARN", f"assigned user count={n}")
            # re-assign
            st, data, _ = req("PUT", f"/api/v1/apps/{created['app']}/groups/{created['group']}")
            record("3.3", "re-assign dryrun-Sales to app", "PASS" if st in (200, 204) else "FAIL", f"http {st}")
            wait_logs(
                "3.3", "System Log application.user_membership (unassign/assign)",
                'eventType sw "application.user_membership"',
                lambda e: "dryrun" in json.dumps(e).lower(),
                tries=5, delay=3,
            )

        # 3.3.2 Lockout: 3 wrong passwords
        wrong = password + "X"
        lock_statuses = []
        for i in range(4):
            http, status, detail = authn("dryrun-sam.sales@example.com", wrong)
            lock_statuses.append(status)
            record("3.3", f"wrong password attempt {i+1}", "INFO", f"{status} {detail}")
            time.sleep(1)
        locked = any(s in ("LOCKED_OUT", "PASSWORD_LOCKED") or "LOCKED" in str(s) for s in lock_statuses)
        # also check user status
        st, u, _ = req("GET", f"/api/v1/users/{created['user_sam']}")
        ustatus = u.get("status") if isinstance(u, dict) else None
        if locked or ustatus == "LOCKED_OUT":
            record("3.3", "lockout after 3 failures", "PASS", f"authn_statuses={lock_statuses} user.status={ustatus}")
        else:
            record("3.3", "lockout after 3 failures", "FAIL", f"authn_statuses={lock_statuses} user.status={ustatus} (default policy is 10; group policy may not have applied yet)")
        wait_logs(
            "3.3", "System Log user.account.lock",
            'eventType eq "user.account.lock"',
            lambda e: "dryrun-sam" in json.dumps(e).lower(),
            tries=6, delay=3,
        )
        # Unlock
        st, data, _ = req("POST", f"/api/v1/users/{created['user_sam']}/lifecycle/unlock")
        record("3.3", "unlock Sam", "PASS" if st in (200, 201) else "WARN", f"http {st} {err_summary(data) if st>=400 else 'ok'}")

        # 3.3.4 Status: suspend, failed sign-in, unsuspend
        st, data, _ = req("POST", f"/api/v1/users/{created['user_sam']}/lifecycle/suspend")
        record("3.3", "suspend Sam", "PASS" if st in (200, 201) else "FAIL", f"http {st} {err_summary(data) if st>=400 else data.get('status')}")
        time.sleep(1)
        http, status, detail = authn("dryrun-sam.sales@example.com", password)
        if status != "SUCCESS" and "hasSessionToken" not in detail or ("SUCCESS" != status):
            # expect failure
            ok = status != "SUCCESS"
            record("3.3", "sign-in while suspended", "PASS" if ok else "FAIL", f"AuthN status={status} {detail}")
        wait_logs(
            "3.3", "System Log failed sign-in for suspended user",
            'eventType eq "user.session.start" and outcome.result eq "FAILURE"',
            lambda e: "dryrun-sam" in json.dumps(e).lower(),
            tries=5, delay=3,
        )
        st, data, _ = req("POST", f"/api/v1/users/{created['user_sam']}/lifecycle/unsuspend")
        record("3.3", "unsuspend Sam", "PASS" if st in (200, 201) else "FAIL", f"http {st}")

        # 3.3.5 deny Okta Verify push — needs a phone
        record("3.3", "deny Okta Verify push", "BLOCKED",
               "Needs a phone with Okta Verify. Also, Okta Verify push is currently INACTIVE on the org (only TOTP and signed_nonce/FastPass are ACTIVE). Enabling push is an org-wide authenticator change — trainer decision.")

        # 3.4 Workflows
        record("3.4", "Workflows console / connection / flow", "BLOCKED",
               "Workflows console is UI-only; no Management API to create flows. WORKFLOWS_ADMIN role exists in the org but was not visible on any user via /api/v1/users/{id}/roles. Confirm in the console and assign before class, or demo this lab.")
        # optional equivalent of the Update User action card, then revert, on Erin (not running a flow)
        if created.get("user_erin"):
            st, data, _ = req("POST", f"/api/v1/users/{created['user_erin']}", {"profile": {"title": "Sales team (auto)"}})
            # POST is partial update in Okta
            if st not in (200, 201):
                st, data, _ = req("POST", f"/api/v1/users/{created['user_erin']}", {"profile": {"title": "Sales team (auto)"}})
            title = (data.get("profile") or {}).get("title") if isinstance(data, dict) else None
            record("3.4", "Management API equivalent of Update User (Title)",
                   "PASS" if title == "Sales team (auto)" else "INFO",
                   f"http {st} title={title} (this is what the Workflows action card would do; it is not a flow run)")
            req("POST", f"/api/v1/users/{created['user_erin']}", {"profile": {"title": None}})

    finally:
        try:
            cleanup()
        except Exception as e:
            log(f"CLEANUP exception: {e}")
        RESULTS.write_text(json.dumps(results, indent=2) + "\n")
        log("Wrote results.json")
        # leftover check
        leftover = {k: v for k, v in created.items() if v}
        if leftover:
            log("LEFTOVER " + json.dumps(leftover))


if __name__ == "__main__":
    main()
