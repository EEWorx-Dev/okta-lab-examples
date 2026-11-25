# Day 3 findings — updated 25 Nov 2026, ~22:30 IST

Elisha decided: use only existing ACTIVE users (no new users or activations). Push stays off. No new admin roles. Trainer OIDC/SAML (and Lab Orders) policies were not changed.

## Pass / fail after this pass

| Lab | Result | Notes |
|---|---|---|
| 3.1 Enrollment | **Ready for class (API objects not pre-created per participant).** Guides no longer create users. `{px}-Sales` + enrollment policy is still a participant (or trainer-assisted) step. Whether Org Admin can save an enrollment policy is still untested with a participant token. |
| 3.2 GSP / app policy / zone | **Ready, with a role split.** Shared password-only policy and practice app exist. Sign-in must be checked live on localhost (see run-sheet). Catch-all on a *new* MFA policy must still be edited in the UI. |
| 3.3 System Log | **Ready, with safer steps.** Assignment is hands-on. Lockout is own-account only. Suspend is a trainer demo. Deny-push is “cancel the Verify challenge” or a demo (push still off). Not re-tested with real-user AuthN from the box (no passwords, will not lock anyone). |
| 3.4 Workflows | **Trainer demo / concept.** Role not assigned. Guides now start with the demo path. |

## Okta changes this pass (keep until after class)

| Object | Id | Change |
|---|---|---|
| `Class-Sales` group | `00g1aap3nhodaLQIj698` | Created, empty |
| `Class Lab apps` policy | `rst1aaoz4cg1pt39y698` | Created |
| `Class-password` rule | `rul1aap0k2jRIyG86698` | Priority 1, Password 1FA, re-auth 2 h — effective catch-all |
| System Catch-all Rule | `rul1aaoz4chTuiM87698` | Unchanged (API `E0000077`). Still phishing-resistant 2FA; not reached while Class-password is first |
| `Class-Lab Web App` | `0oa1aap11kh4VkwIn698` | Created, policy mapped, assigned to Class-Sales. Redirect http://localhost:8080/login/oauth2/code/okta |

**Not changed:** any existing user; Okta Verify push; admin roles; trainer OIDC `0oa1aa1tfuezsOtEa698`, trainer/sample SAML apps, Lab Orders API/SPA — all still on Any two factors `rst19xaa349MgKT6u698`. `edge-traefik-1` and edge/MGW not touched.

`claims.tester@eeworx.dev` is no longer in the org (10 users now: 9 ACTIVE + Akshaya PROVISIONED).

## What was fixed in sources (box)

- Labs 3.1–3.4 reworked for existing users; Sam/Erin mapped; catch-all warning kept; 3.3 safety; 3.4 demo-first.
- Trainer solutions, Day 3 flex activity, lab-code README + `lab-code/day03-policies/README.md`, CHANGELOG addendum.
- Run-sheet uses `edge-traefik-1` (not `mgw-traefik-1`).
- Printed guides regenerated from `_src/build.py` (see below).

## Still needs Elisha

- Optional console edit of the Class Lab apps system catch-all to Password 1FA.
- Live localhost sign-in check on Class-Lab Web App.
- Push, Workflows Administrator, and Org Admin for Govind — only if he later wants those; exact clicks are in the run-sheet. Labs already work without them.
- Do not switch the public trainer OIDC app unless he wants that demo to become password-only.

## Re-test notes

API checks passed: objects exist, practice app is on Class Lab apps, protected apps are still on Any two factors, Class-Sales has no members, no secrets were stored. Not done from the box: browser login, enrollment, lockout, suspend, Workflows console.

## Mac sync (25 Nov 2026, ~23:02 IST)
The Mac was online. Empty folders were created at `/Volumes/Code/eeworx/orbus/okta/lab/day03-policies` and `.../lab/guides`. Copying the files with CopyFromBox was not approved (and `lab/README.md` was refused as outside the allowed local-exec root). The files remain on the box; they have not been written onto the Mac yet.
