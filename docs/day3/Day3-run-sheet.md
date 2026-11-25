# Day 3 trainer run-sheet — 26 Nov 2026 (IST)

Security, Policies & Administration (Modules 5–7). 4 hours / 240 minutes.

**Existing-users edition.** The org is at its active-user cap. Day 3 uses only the nine ACTIVE accounts already in the org. Do not create or activate users. You did not approve Okta Verify push or new admin roles (Workflows Administrator, Org Admin for Govind); those stay off, and the labs handle both cases.

Updated 25 Nov 2026, about 22:30 IST, after org setup and a re-test of API-visible objects. `edge-traefik-1` and every edge/MGW container were not touched. Trainer OIDC, SAML and Lab Orders apps were left on **Any two factors**.

---

## Persona map (no new accounts)

| Lab name | Who it is tomorrow |
|---|---|
| You (admin) | The participant’s existing ACTIVE login |
| Sam (Sales test user) | The same person, after they add **only themselves** to `{px}-Sales` |
| Erin (Workflows stamp) | A consenting existing ACTIVE user, or the participant. Revert Title afterwards. Default: trainer demo. |

Do not use or modify the unprefixed `Sales` group (Parth is in it). Do not lock or suspend a classmate without their consent. Akshaya is PROVISIONED and cannot sign in until a seat is free — leave her alone.

---

## Timeline (240 min)

| # | Section | Min | What you do |
|---|---|---:|---|
| 1 | Welcome and recap | 10 | Yesterday: directory and apps. Today: who gets in, how they prove it, what to check when sign-in fails. Announce the cap: no new users; you are the test user; `{px}-` for groups/policies/zones/apps only. This org is Identity Engine. |
| 2 | Pre-check quiz | 10 | Same five questions as the post-check. Not graded. Read official A–D from the speaker notes or the quiz section below, **not** the rotated letters in the old printed trainer guide. |
| 3 | Concepts | 25 | Authenticators; enrollment vs GSP vs app sign-in vs password; zones and the blocklist; Admin Console map; System Log filters; Workflows event / function / action. Order of evaluation: **v4 deck slide 41** (Day 3 handout **06**). The exercise slide still says “Sam”; say “you, in `{px}-Sales`”. |
| 4 | Trainer demo | 15 | On **Class-Lab Web App** (localhost:8080), not on Okta Lab OIDC (trainer). Show Class Lab apps (password only), then a failed sign-in in the System Log. See “Trainer demo” below. Keep a second Super Admin session open. |
| 5 | Break | 10 | |
| 6 | Hands-on labs | 125 | 3.1 (20) → checkpoint → 3.2 (40) → checkpoint → 3.3 (30) → checkpoint → 3.4 (35, **your demo** unless you later assign Workflows Administrator). |
| 7 | Break | 10 | |
| 8 | Troubleshooting clinic | 15 | Policy on the wrong app; lockout applied too widely; System Log delay; the MFA policy catch-all left as phishing-resistant; role split (Org Admin vs App Admin). |
| 9 | Post-check quiz | 10 | Same five questions, official letters. |
| 10 | Wrap-up | 10 | Takeaways, one-line feedback, preview of Day 4. Remind people to delete only their `{px}-` objects, revert Title if they stamped one, and leave Class-* objects for you. |

---

## Org setup already done (reversible)

Created 25 Nov 2026. Not assigned to any trainer or Lab Orders app.

| Object | Id | Purpose |
|---|---|---|
| Group `Class-Sales` | `00g1aap3nhodaLQIj698` | Empty. Add a consenting volunteer only for your demo; remove them afterwards. |
| Auth policy `Class Lab apps` | `rst1aaoz4cg1pt39y698` | Password-only starting policy. |
| Rule `Class-password` | `rul1aap0k2jRIyG86698` | Priority 1, any user, Password 1FA, re-auth 2 h. **This is the effective catch-all.** |
| System Catch-all Rule | `rul1aaoz4chTuiM87698` | Still phishing-resistant 2FA. The API refuses to edit it (`E0000077`). Leave `Class-password` first and enabled. Optional UI: Security > Authentication Policies > Class Lab apps > Catch-all Rule > Password, 1 factor type. |
| App `Class-Lab Web App` | `0oa1aap11kh4VkwIn698` (client id is the same) | Redirect `http://localhost:8080/login/oauth2/code/okta`. Assigned to `Class-Sales` and to `Class Lab apps`. Copy the client secret from the app’s General tab; it is not stored anywhere. |

**Unchanged (still Any two factors `rst19xaa349MgKT6u698`):** Okta Lab OIDC (trainer) `0oa1aa1tfuezsOtEa698`, classic-saml and the other trainer/sample SAML apps, Lab Orders API, Lab Orders SPA, sample oidc client. Changing those would affect the public demo and the concurrent claims work — not done; not required if you demo on Class-Lab Web App.

**Cleanup after the course:** remove any volunteer from `Class-Sales`, unassign the group, deactivate and delete `Class-Lab Web App`, deactivate and delete `Class Lab apps`, delete `Class-Sales`.

---

## Live values

| Item | Value |
|---|---|
| Org | https://trial-9871328.okta.com |
| Admin console | https://trial-9871328-admin.okta.com |
| Default AS | `aus19xaa373VQWxAV698`, issuer https://trial-9871328.okta.com/oauth2/default |
| Public trainer OIDC (do not change its policy) | https://oidc.okta-lab.eeworx.dev — still Any two factors. `/healthz` was 200 on 25 Nov. |
| Practice sign-in | http://localhost:8080 against `Class-Lab Web App` |
| Okta Verify | ACTIVE (TOTP + FastPass). **Push INACTIVE** (left off). Phone INACTIVE. |
| Default password policy | Lockout after 10 — never edit it; participants use `{px}-Sales password` (3 attempts) on their group only. |

UI labels are those in the v1.6 guides (Identity Engine). If a menu has moved, use the console search box. Do not restart or change `edge-traefik-1` or any edge/MGW container.

---

## Trainer demo (15 min) — what you must check live

The box cannot do a browser sign-in and must not attempt passwords against real accounts.

1. Keep a second Super Admin session open.
2. From `lab-code/day01-spring-web-login`:

```bash
export OKTA_ISSUER=https://trial-9871328.okta.com/oauth2/default
export OKTA_CLIENT_ID=0oa1aap11kh4VkwIn698
export OKTA_CLIENT_SECRET='paste-from-admin-console'
mvn spring-boot:run
```

3. Add yourself (or a consenting volunteer) to `Class-Sales`, then open http://localhost:8080 and sign in with a **password only**. Confirm there is no FastPass/passkey demand. Remove the volunteer from `Class-Sales` if you used one, or leave yourself in only for the demo.
4. Show Reports > System Log for that sign-in (`policy.evaluate_sign_on`, and a failed sign-in if you type a wrong password once — do not repeat it to lockout on the default policy of 10).
5. Optional, if the UI allows: edit the Class Lab apps catch-all to Password, 1 factor, so it matches `Class-password`.

---

## Labs

### 3.1 Enrollment (20) — participants can do this with Org Admin (save may need you)

Create `{px}-Sales`, add **only themselves**. Enrollment policy `{px}-Sales enrollment`, OV Required, Email Optional, Phone Disabled, above Default. Do not change authenticators. If they cannot save the policy, you create it from their settings or they watch you.

### 3.2 GSP, app policy, zone (40) — Day 3 exercise

Zone `{px}-Lab Office`; GSP `{px}-Sales session` (password, 2 h) on `{px}-Sales` only; MFA policy `{px}-Lab Web App - MFA` with a Sales rule (Password + Another factor) and the **catch-all edited to Password 1FA**. Switch only their own app, after first putting it on **Class Lab apps**.

Sign in as themselves (they are Sam). Temporarily leave `{px}-Sales` to prove the catch-all is still password-only, then add themselves back. System Log: `policy.evaluate_sign_on`.

**Roles:** GSP and zones need Org Admin; the app and its sign-in policy need App Admin. **Govind** has only App Admin + Group Membership — he can do the app/policy steps, not the GSP or zone, unless you later grant Org Admin (not done). Others with only Org Admin need a partner or your demo for the app steps.

**Do not** point this lab at Okta Lab OIDC (trainer).

### 3.3 System Log (30)

1. **Assignment** — they unassign `{px}-Sales` from their app, fail sign-in, **re-assign immediately**.
2. **Lockout** — **their own account only**, second admin session already open, `{px}-Sales password` lockout = 3, unlock immediately. Never a classmate. They may skip and watch you.
3. **Suspend** — **your demo** (consenting volunteer, second admin, unsuspend immediately). Participants must not suspend themselves.
4. **Policy / Verify** — they cancel or dismiss the Okta Verify prompt if they get one. Push is off, so there is no phone “deny”. If they are not prompted, you demo the filter `eventType eq "user.session.start" and outcome.result eq "FAILURE"` and talk through `outcome.reason`.

Filters (v4 slide 49 / handout 14):

```
eventType eq "user.session.start" and outcome.result eq "FAILURE"
eventType eq "policy.evaluate_sign_on"
eventType eq "application.user_membership.add"
eventType eq "user.account.lock"
eventType eq "security.request.blocked"
```

### 3.4 Workflows (35) — trainer demo / concept

Participants will not have Workflows Administrator unless you later assign it (not done). You demo: event **User Added to Group** → **Continue If** group name equals `Class-Sales` (or a `{px}-Sales`) → **Update User** Title = `Sales team (auto)`. Use a consenting existing user, show the Title, **revert Title and group membership**. Teach event vs function vs action. If you later grant the role and build an Okta connection, they can build the same flow in a `{px}` folder and must revert Title.

---

## Still needs your approval (not done)

1. **Okta Verify push** — still INACTIVE. To turn it on later: Security > Authenticators > Okta Verify > Methods (or Actions > Edit) > enable Push, then save. That is org-wide. Lab 3.3 already works as “cancel the challenge / watch the demo”. Lab 8.2 would still want push.
2. **Workflows Administrator** — not assigned. To grant it later: Security > Administrators (or Settings > Administrators) > Add assignment > role **Workflows Administrator** > the people or a group you choose, then create/confirm one Okta connection in the Workflows console. The role has no Admin Console permissions. Lab 3.4 already runs as your demo without this.
3. **Org Admin for Govind** — not granted. To grant it later: assign Organization Administrator to `Govind.Kalria@firstcitizens.com` in the same Administrators screen. Until then he pairs with an Org Admin for GSP and zones, or watches you.
4. **Optional UI edit** of the Class Lab apps system catch-all to Password 1FA (API refused). Behavior is already password-only via `Class-password`.
5. **Do not** switch Okta Lab OIDC (trainer) or Lab Orders apps to Class Lab apps unless you later decide the public demo should be password-only — that would change FastPass/passkey demand on https://oidc.okta-lab.eeworx.dev.

---

## Quiz answers (official bank = v4 speaker notes)

Do not show these on the projector. The Day 3 handout has the notes stripped.

1. **PRE-09** True MFA? **D** Password plus an Okta Verify push approval. (A security question, B username+password, C two passwords.)
2. **PRE-10** Which OIE policy controls Okta sign-in and session lifetime? **A** Global session policy.
3. **POST-14** Reject Tor before any policy? **D** A dynamic zone for Tor anonymizers, added to the blocklist.
4. **POST-16** Failed sign-ins filter? **A** `eventType eq "user.session.start" and outcome.result eq "FAILURE"`.
5. **POST-17** Workflows card for branching / text / JSON? **B** Function cards.

The generated trainer guide now warns that its own A–D letters are rotated; use these official letters when you read from the deck.

---

## Who is in the org

| Login | Status | Roles | Notes |
|---|---|---|---|
| elisha.ebenezer@eeworx.dev | ACTIVE | Super Admin | You. Groups: Customers, sampl2, Everyone |
| pooja.dhoot@orbus.co.in | ACTIVE | Super Admin | Customers |
| Abhi.Gummaraju@firstcitizens.com | ACTIVE | Super Admin | FC Admins |
| parth.dubey@firstcitizens.com | ACTIVE | Org Admin | Also in unprefixed Sales — do not attach lab policies to that group |
| Akanksh.BA@firstcitizens.com | ACTIVE | Org Admin | |
| Shruti.SudeshShetty@firstcitizens.com | ACTIVE | Org Admin + Help Desk | |
| Vishal.KumarSingh@firstcitizens.com | ACTIVE | Org Admin | |
| Shwetha.Doddahanumaiah@firstcitizens.com | ACTIVE | Org Admin | Also FCI Test admin, FC Admins |
| Govind.Kalria@firstcitizens.com | ACTIVE | App Admin + Group Membership Admin | No Org Admin — cannot create GSP or zones |
| Akshaya.B@firstcitizens.com | PROVISIONED | — | Cannot sign in; do not activate (no seat) |

---

## Safety

- Second admin session open before any policy, lockout or group change.
- Never edit Default policies, Everyone, the unprefixed Sales group, or another person’s `{px}-` objects.
- Never set a catch-all to Deny. Never disable `Class-password` on Class Lab apps.
- Lockout only on the participant’s own account; unlock immediately. You demo suspend.
- Do not create or activate users.
- Do not put secrets, tokens or env values on slides or in chat.
- Do not touch `edge-traefik-1` or any edge/MGW container.
