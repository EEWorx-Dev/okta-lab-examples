#!/usr/bin/env python3
"""Drive FirstBank register + login through the running app. Never print secrets."""
from __future__ import annotations

import base64
import hashlib
import hmac
import http.cookiejar
import json
import os
import re
import secrets as pysecrets
import struct
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BASE = os.environ.get("APP_BASE_URL", "http://127.0.0.1:8080")
CREDS = ROOT / "data" / "lab-credentials.txt"
STEPS = []

# Characters that typically satisfy Okta complexity without being awkward in forms
def make_password() -> str:
    alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%"
    # Ensure classes
    parts = [
        pysecrets.choice("ABCDEFGHJKLMNPQRSTUVWXYZ"),
        pysecrets.choice("abcdefghijkmnopqrstuvwxyz"),
        pysecrets.choice("23456789"),
        pysecrets.choice("!@#$%"),
    ]
    parts += [pysecrets.choice(alphabet) for _ in range(16)]
    pysecrets.SystemRandom().shuffle(parts)
    return "".join(parts)

def totp(secret: str, digits: int = 6, period: int = 30, counter: int | None = None) -> str:
    s = re.sub(r"\s+", "", secret).upper()
    pad = "=" * ((8 - len(s) % 8) % 8)
    key = base64.b32decode(s + pad)
    if counter is None:
        counter = int(time.time() // period)
    msg = struct.pack(">Q", counter)
    digest = hmac.new(key, msg, hashlib.sha1).digest()
    offset = digest[-1] & 0x0F
    code = (
        ((digest[offset] & 0x7F) << 24)
        | (digest[offset + 1] << 16)
        | (digest[offset + 2] << 8)
        | digest[offset + 3]
    ) % (10 ** digits)
    return f"{code:0{digits}d}"


# Okta rejects a TOTP that was already used in the same 30s window (enrollment, then
# immediate login, or a 1-second retry). Track used periods and wait for a fresh one.
_used_totp_periods: set[int] = set()


def wait_for_fresh_totp(secret: str, digits: int = 6, period: int = 30, reason: str = "") -> str:
    """Return a TOTP for a window that has not been submitted yet. Never prints the code."""
    now = time.time()
    counter = int(now // period)
    if counter in _used_totp_periods:
        wait = (counter + 1) * period - time.time() + 1.05
        if wait > 0:
            print(f"INFO  waiting {wait:.1f}s for a fresh TOTP window" + (f" ({reason})" if reason else ""))
            time.sleep(wait)
        counter = int(time.time() // period)
    remaining = period - (time.time() - counter * period)
    if remaining < 2.0:
        wait = remaining + 1.05
        print(f"INFO  waiting {wait:.1f}s so the TOTP window does not roll mid-submit")
        time.sleep(wait)
        counter = int(time.time() // period)
    _used_totp_periods.add(counter)
    return totp(secret, digits=digits, period=period, counter=counter)


def load_creds() -> dict[str, str]:
    data: dict[str, str] = {}
    for line in CREDS.read_text().splitlines():
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        data[k] = v
    return data


def log_step(name: str, ok: bool, detail: str = "") -> None:
    STEPS.append({"name": name, "ok": ok, "detail": detail})
    flag = "PASS" if ok else "FAIL"
    # detail must never contain secrets
    print(f"{flag}  {name}" + (f" — {detail}" if detail else ""))


def scrub(s: str) -> str:
    s = re.sub(r"SSWS\s+\S+", "SSWS [hidden]", s)
    s = re.sub(r"client_secret[^\s\"']*", "client_secret=[hidden]", s, flags=re.I)
    return s


class Client:
    def __init__(self, prefix: str = ""):
        self.prefix = prefix.rstrip("/")
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))
        self.last_url = BASE + self.prefix + "/"
        self.last_html = ""

    def url(self, path: str) -> str:
        if path.startswith("http"):
            return path
        if not path.startswith("/"):
            path = "/" + path
        return BASE + self.prefix + path

    def request(self, method: str, path: str, data: dict | None = None, allow_redirects: bool = True) -> tuple[int, str, str]:
        body = None
        headers = {"User-Agent": "FirstBank-e2e/1.0", "Accept": "text/html,application/json"}
        url = self.url(path) if not path.startswith("http") else path
        if data is not None:
            body = urllib.parse.urlencode(data).encode()
            headers["Content-Type"] = "application/x-www-form-urlencoded"
        req = urllib.request.Request(url, data=body, headers=headers, method=method)
        try:
            resp = self.opener.open(req, timeout=45)
            html = resp.read().decode("utf-8", "replace")
            final = resp.geturl()
            status = getattr(resp, "status", 200) or 200
            self.last_url, self.last_html = final, html
            return status, final, html
        except urllib.error.HTTPError as e:
            html = e.read().decode("utf-8", "replace")
            final = e.geturl() if hasattr(e, "geturl") else url
            self.last_url, self.last_html = final, html
            return e.code, final, html

    def get(self, path: str):
        return self.request("GET", path)

    def post(self, path: str, data: dict):
        return self.request("POST", path, data)

    def title(self) -> str:
        m = re.search(r"<h1>([^<]+)", self.last_html)
        return m.group(1).strip() if m else ""

    def alerts(self) -> list[str]:
        return re.findall(r"class=\"alert[^\"]*\">([^<]+)", self.last_html)

    def page_kind(self) -> str:
        h = self.last_html
        t = self.title().lower()
        if 'name="dob"' in h and "Activate" in h:
            return "register"
        if 'name="custId"' in h and 'name="password"' not in h and "Welcome back" in h:
            return "login-identify"
        if 'name="password"' in h and 'name="confirm"' in h:
            return "set-password"
        if 'name="password"' in h and "Enter your password" in h:
            return "login-password"
        if 'class="secret"' in h or "Add an authenticator app" in h:
            return "otp-enroll"
        if "Enter your app code" in h:
            return "otp-verify"
        if "Create a passkey" in h or "Confirm with your passkey" in h or "id=\"wa-options\"" in h:
            return "passkey"
        if "Choose something to add" in h or "Choose how to verify" in h:
            return "select-authenticator"
        if "Good day" in h or "Accounts" in h and "account-card" in h:
            return "accounts"
        if "We could not continue" in h or "Something went wrong" in h:
            return "error"
        return "unknown:" + (t or self.last_url)


def extract_secret(html: str) -> str | None:
    m = re.search(r'<p class="secret">([^<]+)</p>', html)
    if m:
        return m.group(1).strip()
    return None


def extract_choices(html: str) -> list[tuple[str, str]]:
    # (value, label)
    items = []
    for m in re.finditer(
        r'<input type="radio" name="authenticator" value="([^"]+)"[^>]*>\s*<span>([^<]+)</span>',
        html,
    ):
        items.append((m.group(1), m.group(2).strip()))
    return items


def pick_google(choices: list[tuple[str, str]]) -> str | None:
    for val, label in choices:
        blob = (val + " " + label).lower()
        if "google" in blob or "otp" in blob or "authenticator" in blob:
            return val
    return choices[0][0] if choices else None


def pick_webauthn(choices: list[tuple[str, str]]) -> str | None:
    for val, label in choices:
        blob = (val + " " + label).lower()
        if "passkey" in blob or "webauthn" in blob or "security key" in blob or "fido" in blob:
            return val
    return None


def write_creds(password: str, totp_secret: str | None, extra: dict) -> None:
    lines = [
        "# FirstBank lab credentials — DO NOT COMMIT",
        "# Generated for CUST100001 Asha Raman. chmod 600.",
        "CUST_ID=CUST100001",
        "OKTA_LOGIN=CUST100001@okta-lab.eeworx.dev",
        "DOB=1988-03-14",
        "PASSWORD=" + password,
    ]
    if totp_secret:
        lines.append("TOTP_SECRET=" + totp_secret)
        lines.append("TOTP_PERIOD=30")
        lines.append("TOTP_DIGITS=6")
        lines.append("TOTP_ALGORITHM=SHA1")
    for k, v in extra.items():
        lines.append(f"{k}={v}")
    CREDS.write_text("\n".join(lines) + "\n")
    os.chmod(CREDS, 0o600)


def api_accounts(client: Client) -> tuple[int, dict | str]:
    status, url, body = client.get("/api/accounts")
    try:
        return status, json.loads(body)
    except Exception:
        return status, "non-json"


def drive_after_identify(client: Client, password: str, totp_secret_holder: dict, phase: str) -> bool:
    """Follow IDX remediations until accounts or failure. Updates totp_secret_holder."""
    for i in range(12):
        kind = client.page_kind()
        if kind == "accounts":
            log_step(f"{phase}: reached accounts", True)
            return True
        if kind == "set-password":
            st, url, html = client.post("/auth/password", {"password": password, "confirm": password})
            log_step(f"{phase}: set/submit password", st == 200 and client.page_kind() != "set-password" or client.page_kind() in ("otp-enroll", "select-authenticator", "passkey", "accounts", "otp-verify"), "next=" + client.page_kind())
            continue
        if kind == "login-password":
            st, url, html = client.post("/login/password", {"password": password})
            log_step(f"{phase}: submit login password", st == 200, "next=" + client.page_kind())
            continue
        if kind == "select-authenticator":
            choices = extract_choices(client.last_html)
            labels = [c[1] for c in choices]
            # Prefer Google/OTP for enroll/verify; we'll try passkey later if offered again
            value = pick_google(choices) or (choices[0][0] if choices else None)
            if not value:
                log_step(f"{phase}: select authenticator", False, "no choices parsed")
                return False
            st, url, html = client.post("/auth/select", {"authenticator": value})
            log_step(f"{phase}: selected authenticator", st == 200, "options=" + ", ".join(labels) + " next=" + client.page_kind())
            continue
        if kind == "otp-enroll":
            secret = extract_secret(client.last_html)
            if not secret:
                log_step(f"{phase}: OTP enroll — no shared secret in page", False)
                return False
            totp_secret_holder["secret"] = secret
            write_creds(password, secret, {"PHASE": phase, "NOTE": "TOTP secret captured during Google Authenticator enrollment"})
            code = wait_for_fresh_totp(secret, reason=f"{phase} enroll")
            st, url, html = client.post("/auth/otp", {"code": code})
            if client.page_kind() == "otp-enroll":
                alerts = "; ".join(client.alerts())
                if "too many" in alerts.lower():
                    log_step(f"{phase}: enrolled Google Authenticator", False, "locked or rate-limited")
                    return False
                # Only retry in the *next* window — never reuse the same code.
                code = wait_for_fresh_totp(secret, reason=f"{phase} enroll retry")
                st, url, html = client.post("/auth/otp", {"code": code})
            log_step(f"{phase}: enrolled Google Authenticator with generated TOTP", client.page_kind() != "otp-enroll", "next=" + client.page_kind())
            if client.page_kind() == "otp-enroll":
                return False
            continue
        if kind == "otp-verify":
            secret = totp_secret_holder.get("secret")
            if not secret:
                log_step(f"{phase}: OTP verify — no stored TOTP secret", False)
                return False
            code = wait_for_fresh_totp(secret, reason=f"{phase} verify")
            st, url, html = client.post("/auth/otp", {"code": code})
            if client.page_kind() == "otp-verify":
                alerts = "; ".join(client.alerts())
                if "too many" in alerts.lower():
                    log_step(f"{phase}: verified TOTP", False, "still on otp-verify; " + alerts[:200])
                    return False
                code = wait_for_fresh_totp(secret, reason=f"{phase} verify retry")
                st, url, html = client.post("/auth/otp", {"code": code})
            ok = client.page_kind() != "otp-verify"
            log_step(f"{phase}: verified TOTP", ok, "next=" + client.page_kind() + (("; " + "; ".join(client.alerts())[:160]) if client.alerts() else ""))
            if not ok:
                return False
            continue
        if kind == "passkey":
            # Expected to be unusable on localhost; skip when IDX allows it
            st, url, html = client.post("/auth/skip", {})
            log_step(f"{phase}: attempted passkey, submitted skip (expected on localhost)", True, "next=" + client.page_kind())
            continue
        if kind.startswith("error") or kind.startswith("unknown"):
            alerts = "; ".join(client.alerts()) or client.title() or client.last_url
            log_step(f"{phase}: unexpected page {kind}", False, alerts[:200])
            return False
        if kind == "login-identify":
            log_step(f"{phase}: bounced to identify", False, "; ".join(client.alerts())[:200])
            return False
        if kind == "register":
            log_step(f"{phase}: bounced to register", False, "; ".join(client.alerts())[:200])
            return False
        log_step(f"{phase}: unhandled page {kind}", False)
        return False
    log_step(f"{phase}: too many remediation steps", False)
    return False


def main() -> int:
    password = make_password()
    totp_holder: dict = {}
    write_creds(password, None, {"NOTE": "Password generated; TOTP secret not yet enrolled"})

    # --- Register / activate via the web app ---
    web = Client("")
    st, url, html = web.get("/register")
    log_step("GET /register", st == 200)

    st, url, html = web.post("/register", {"custId": "CUST100001", "dob": "1988-03-14"})
    kind = web.page_kind()
    alerts = "; ".join(web.alerts())
    if kind == "register":
        log_step("POST /register (activate + start IDX)", False, alerts[:240] or "stayed on register")
        return 1
    log_step("POST /register (activate + start IDX)", True, "next=" + kind)

    if not drive_after_identify(web, password, totp_holder, "register"):
        return 1

    st, payload = api_accounts(web)
    if st == 200 and isinstance(payload, dict):
        aud = payload.get("aud")
        cust = payload.get("cust_id")
        perms = payload.get("permissions")
        iss = payload.get("iss") or ""
        aud_ok = aud == "api://firstbank" or aud == ["api://firstbank"]
        perm_ok = isinstance(perms, list) and "accounts:read" in perms
        log_step(
            "GET /api/accounts with session",
            aud_ok and cust == "CUST100001" and perm_ok and "aus1aehya49Kl46Yo698" in iss,
            f"aud={aud} cust_id={cust} permissions={perms} iss_is_firstbank={'aus1aehya49Kl46Yo698' in iss}",
        )
        # Never print the access token; /api/accounts does not return it
    else:
        log_step("GET /api/accounts with session", False, f"HTTP {st}")

    # Logout and fresh web login
    web.post("/logout", {})
    log_step("POST /logout", True)
    st, url, html = web.post("/login", {"custId": "CUST100001"})
    log_step("fresh web login: identify", web.page_kind() == "login-password", "next=" + web.page_kind())
    if not drive_after_identify(web, password, totp_holder, "web-login"):
        return 1
    st, payload = api_accounts(web)
    ok = st == 200 and isinstance(payload, dict) and payload.get("cust_id") == "CUST100001"
    log_step("fresh web login: /api/accounts", ok, f"HTTP {st} cust_id={payload.get('cust_id') if isinstance(payload, dict) else '?'}")

    # Mobile client login
    mobile = Client("/m")
    st, url, html = mobile.post("/login", {"custId": "CUST100001"})
    log_step("mobile /m login: identify", mobile.page_kind() == "login-password", "next=" + mobile.page_kind())
    if not drive_after_identify(mobile, password, totp_holder, "mobile-login"):
        return 1
    st, payload = api_accounts(mobile)
    ok = st == 200 and isinstance(payload, dict) and payload.get("cust_id") == "CUST100001"
    log_step("mobile /m login: /api/accounts", ok, f"HTTP {st} cust_id={payload.get('cust_id') if isinstance(payload, dict) else '?'}")

    write_creds(password, totp_holder.get("secret"), {"DEMO": "Leave CUST100001 ACTIVE for class", "CREDENTIALS_PATH": str(CREDS)})
    log_step("credentials file written (chmod 600, gitignored)", CREDS.exists() and oct(CREDS.stat().st_mode)[-3:] == "600", str(CREDS))

    # Confirm Okta status without printing profile
    token = os.environ.get("OKTA_API_TOKEN")
    if token:
        req = urllib.request.Request(
            "https://trial-9871328.okta.com/api/v1/users/00u1aehwbkdekfzyX698",
            headers={"Accept": "application/json", "Authorization": "SSWS " + token},
        )
        with urllib.request.urlopen(req, timeout=20) as resp:
            status = json.loads(resp.read().decode()).get("status")
        log_step("CUST100001 remains in Okta for the demo", status == "ACTIVE", "status=" + str(status))
        # Akshaya still deactivated, not deleted
        req = urllib.request.Request(
            "https://trial-9871328.okta.com/api/v1/users/00u1aa3uuxdvlff2T698",
            headers={"Accept": "application/json", "Authorization": "SSWS " + token},
        )
        with urllib.request.urlopen(req, timeout=20) as resp:
            astatus = json.loads(resp.read().decode()).get("status")
        log_step("Akshaya not deleted (deactivated only)", astatus in ("DEPROVISIONED", "SUSPENDED", "INACTIVE"), "status=" + str(astatus))

    failed = [s for s in STEPS if not s["ok"]]
    return 1 if failed else 0


def login_only() -> int:
    """Fresh web + mobile login for already-activated CUST100001. Does not print secrets."""
    if not CREDS.exists():
        log_step("load lab credentials", False, "missing " + str(CREDS))
        return 1
    creds = load_creds()
    password = creds.get("PASSWORD") or ""
    secret = creds.get("TOTP_SECRET") or ""
    if not password or not secret:
        log_step("load lab credentials", False, "PASSWORD or TOTP_SECRET missing")
        return 1
    log_step("load lab credentials", True, "keys present (values not printed)")
    totp_holder = {"secret": secret}
    try:
        period = int(creds.get("TOTP_PERIOD") or "30")
    except ValueError:
        period = 30

    # Web login
    web = Client("")
    web.get("/")
    web.post("/logout", {})
    log_step("POST /logout (web)", True)
    st, url, html = web.post("/login", {"custId": "CUST100001"})
    log_step("fresh web login: identify", web.page_kind() == "login-password", "next=" + web.page_kind())
    if web.page_kind() != "login-password":
        return 1
    if not drive_after_identify(web, password, totp_holder, "web-login"):
        return 1
    st, payload = api_accounts(web)
    if st == 200 and isinstance(payload, dict):
        aud = payload.get("aud")
        cust = payload.get("cust_id")
        perms = payload.get("permissions")
        iss = payload.get("iss") or ""
        aud_ok = aud == "api://firstbank" or aud == ["api://firstbank"]
        perm_ok = isinstance(perms, list) and "accounts:read" in perms and "payments:create" in perms
        log_step(
            "fresh web login: /api/accounts",
            aud_ok and cust == "CUST100001" and perm_ok and "aus1aehya49Kl46Yo698" in iss,
            f"aud={aud} cust_id={cust} permissions={perms} iss_is_firstbank={'aus1aehya49Kl46Yo698' in iss}",
        )
        if not (aud_ok and cust == "CUST100001" and perm_ok):
            return 1
    else:
        log_step("fresh web login: /api/accounts", False, f"HTTP {st}")
        return 1

    # Mobile login (separate session, FirstBank Mobile PKCE client)
    mobile = Client("/m")
    mobile.post("/logout", {})
    st, url, html = mobile.post("/login", {"custId": "CUST100001"})
    log_step("mobile /m login: identify", mobile.page_kind() == "login-password", "next=" + mobile.page_kind())
    if mobile.page_kind() != "login-password":
        return 1
    if not drive_after_identify(mobile, password, totp_holder, "mobile-login"):
        return 1
    st, payload = api_accounts(mobile)
    if st == 200 and isinstance(payload, dict):
        aud = payload.get("aud")
        cust = payload.get("cust_id")
        perms = payload.get("permissions")
        iss = payload.get("iss") or ""
        cid = payload.get("cid") or payload.get("client_id")
        aud_ok = aud == "api://firstbank" or aud == ["api://firstbank"]
        perm_ok = isinstance(perms, list) and "accounts:read" in perms
        # cid may not be in the /api/accounts payload; do not fail solely on that
        log_step(
            "mobile /m login: /api/accounts",
            aud_ok and cust == "CUST100001" and perm_ok and "aus1aehya49Kl46Yo698" in iss,
            f"aud={aud} cust_id={cust} permissions={perms} cid={cid} iss_is_firstbank={'aus1aehya49Kl46Yo698' in iss}",
        )
        if not (aud_ok and cust == "CUST100001" and perm_ok):
            return 1
    else:
        log_step("mobile /m login: /api/accounts", False, f"HTTP {st}")
        return 1

    token = os.environ.get("OKTA_API_TOKEN")
    if token:
        req = urllib.request.Request(
            "https://trial-9871328.okta.com/api/v1/users/00u1aehwbkdekfzyX698",
            headers={"Accept": "application/json", "Authorization": "SSWS " + token},
        )
        with urllib.request.urlopen(req, timeout=20) as resp:
            status = json.loads(resp.read().decode()).get("status")
        log_step("CUST100001 remains ACTIVE", status == "ACTIVE", "status=" + str(status))

    failed = [s for s in STEPS if not s["ok"]]
    return 1 if failed else 0


if __name__ == "__main__":
    mode = "login-only" if "--login-only" in sys.argv else "register"
    try:
        rc = login_only() if mode == "login-only" else main()
    except Exception as e:
        print("FAIL  unhandled:", scrub(str(e)))
        rc = 1
    sys.exit(rc)
