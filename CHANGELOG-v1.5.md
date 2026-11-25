# Okta lab pack v1.5 (24 Nov 2026): daily structure, per-day agendas, quizzes and flex activities

v1.4 sources backed up in `_work/src_backup_v1.4/`, the v1.4 guides and changelog in `_work/v1.4-docs/`.
Participant guide 55 pages (was 52), trainer guide 55 pages (was 33). Lab count and lab-code.zip are unchanged from v1.4 (35 labs, 5 Optional/Stretch).

This revision is trainer-delivery only: no lab steps, timings of individual labs, or code were changed. Each Day 1–8 agenda table totals 240 minutes and keeps the existing per-lab minutes from the timing overview table.

## Trainer guide

### How to run the day
A new section after the timing overview describes the standard 10-part day (Welcome and recap 10, pre-check quiz 10, Concepts 40–60, trainer demo 15–20, break 10, hands-on labs 90–120 with a checkpoint after each, break 10, troubleshooting clinic 15, post-check quiz 10, wrap-up 5–10) and how to run it: switch talking and doing every 30–40 minutes, use the same five ungraded MCQs before and after, skip Optional/Stretch labs to keep pace, and use flex activities if labs finish early. Shared-org safety is restated (faults only on a volunteer's `{px}-` objects).

### Per-day agendas (Days 1–8)
Each day in this guide now starts with a 240-minute agenda table and notes. Core lab minutes match the existing timing table:

| Day | How the 240 minutes are allocated | Core labs (unchanged) |
|---|---|---|
| 1 | Welcome+intros+ground rules+access check 15; Concepts and demo interleaved 25; clinic 10; wrap 10. Labs stay at 140. | 1.1 30, 1.2 45, 1.3 45, 1.4 20 |
| 2 | Lecture-heavy: Concepts 55, demo 20, labs 90. Optional 2.4 stays outside the 4 hours. | 2.1 35, 2.2 30, 2.3 25 |
| 3 | Concepts 25, demo 15, labs 125. Demo 3.4 if Workflows access is missing. | 3.1 20, 3.2 40, 3.3 30, 3.4 35 |
| 4 | Concepts 15 (demo carries the lecture), labs 135. Lab 4.4 in groups of about five. | 4.1 45, 4.2 30, 4.3 30, 4.4 30 |
| 5 | Concepts 40, demo 15, labs 110. Optional 5.1 stays outside. | 5.2 40, 5.3 40, 5.4 30 |
| 6 | Fullest lab day: Concepts and demo interleaved 20, labs 150, wrap 5. Demo 6.3 if hooks run late. | 6.1 30, 6.2 40, 6.3 35, 6.4 45 |
| 7 | Concepts 40, demo 20 (includes Android Studio), labs 105. Optional 7.4 stays outside. | 7.1 25, 7.2 50, 7.3 30 |
| 8 | Lab 8.1 30; capstone build+debug 60 (presentations moved to their own slot); presentations 20 replace the post-check quiz; course wrap-up 20. Optional 8.2 stays outside. | 8.1 30, capstone 60 + 20 presentations (was 75 including presentations) |

### Daily quizzes
Each day has the same five ungraded MCQs for the pre-check and the post-check (Day 8 is pre-check only). Questions are referenced by bank ID (PRE-01 = Pre-Assessment Q1, POST-07 = Post-Assessment Q7). The trainer guide includes the question text, four options, the correct answer and a short rationale. Answers are not in the participant guide.

| Day | Questions | Notes |
|---|---|---|
| 1 | PRE-01, PRE-02, PRE-03, PRE-06, POST-07 | Authorization, OIDC ID token, SP-initiated SAML, group rules, SSPR |
| 2 | PRE-07, POST-09, PRE-08, POST-10, POST-11 | AD agent, attribute-level sourcing, OIN, Capabilities tab, custom OIDC app |
| 3 | PRE-09, PRE-10, POST-14, POST-16, POST-17 | MFA, global session policy, Tor blocklist, System Log filter, Workflows function cards |
| 4 | PRE-13, POST-18, POST-20, PRE-14, POST-19 | Management API, SSWS vs service app, 429, pagination |
| 5 | PRE-15, PRE-16, POST-21, POST-22, **NEW-D5-01** | `/authorize`, `openid`, access token, custom AS; NEW PKCE for public clients |
| 6 | PRE-18, PRE-17, POST-24, POST-25, POST-26 | System Log API, event vs inline hooks, token hook, hook verification, async design |
| 7 | PRE-19, POST-27, PRE-20, POST-30, **NEW-D7-01** | Native PKCE, token storage, redirect URI; NEW biometric unlock of stored tokens |
| 8 | POST-29, **NEW-D8-01**, **NEW-D8-02**, **NEW-D8-03**, **NEW-D8-04** | Refresh-token settings; NEW rotation, reuse detection, revocation, Direct Authentication |

### NEW MCQs (6), facts checked against official docs (all links HTTP 200)
- **NEW-D5-01.** Why a public client sends `code_challenge` to `/authorize` and `code_verifier` to `/token`. Source: https://developer.okta.com/docs/guides/implement-grant-type/authcodepkce/main/
- **NEW-D7-01.** Biometric unlock decrypts locally stored tokens (including the refresh token); it does not enroll the biometric as an Okta authenticator. Source: https://developer.okta.com/docs/guides/unlock-mobile-app-with-biometrics/main/
- **NEW-D8-01.** With rotation enabled, a successful refresh issues a new refresh token and invalidates the one just used. Source: https://developer.okta.com/docs/guides/refresh-tokens/main/
- **NEW-D8-02.** After the grace period, reuse of a spent refresh token invalidates the newest refresh token and all access tokens issued since authentication (`app.oauth2.as.token.detect_reuse` / `app.oauth2.token.detect_reuse`). Source: same.
- **NEW-D8-03.** Revoking a refresh token also revokes the associated access token. Source: https://developer.okta.com/docs/guides/revoke-tokens/main/
- **NEW-D8-04.** Direct Authentication lets a client verify factors directly (typically at `/token`) without a browser redirect to the Sign-In Widget; the app's sign-on policy must still be satisfied. Source: https://developer.okta.com/docs/concepts/direct-authentication/

### Flex activities bank
Three ready-to-run items at the end of each of Days 1–8 (duration and materials listed). Shared-org rule: inject faults only on a volunteer's `{px}-` objects and revert them.

| Day | Items |
|---|---|
| 1 | Break-it: redirect URI typo on `{px}-Lab Web App` (15). Whiteboard: bank with 40 apps and phishing-resistant MFA for admins (25). Team quiz game (10–15). |
| 2 | Break-it: `{px}-Sales` group rule typo or deactivated (15). Whiteboard: hospital AD/HR/EHR (25). Certification-style practice on directories and OIN (15; not official exam questions). |
| 3 | Break-it: MFA policy unassigned from `{px}-Lab Web App` (15). Whiteboard: telecom contractors, zones and Tor (25). Ask the architect: policies in real life (10). |
| 4 | Break-it: service-app token URL pointed at `{px}-as` instead of the org authorization server (15, local env only). Whiteboard: bank nightly joiner/leaver job (25). Certification-style practice on the Management API (15). |
| 5 | Break-it: Refresh Token grant / `offline_access` removed (15). Whiteboard: open banking, consent and revocation (25). Team quiz: ID token vs access token (10–15). |
| 6 | Break-it: event-hook tunnel URL or secret changed (15). Whiteboard: healthcare alerts on privileged changes (25). Certification-style practice on System Log and hooks (15). |
| 7 | Break-it: Android redirect URI case typo on `{px}-Lab Mobile` (15). Whiteboard: telecom self-care app (25). Ask the architect: mobile identity (10). |
| 8 | Break-it: refresh-token reuse with grace period 0 (15). Whiteboard: bank mobile app end-to-end (25). Team quiz: course final (15). |

Certification-style items are practice questions written for this guide; they are not official Okta exam questions and are not taken from Okta's exam.

## Participant guide
- About this guide: one paragraph on the standard daily agenda.
- Days 1–8 each open with a brief agenda table (section and minutes only, total 240). No quiz questions or answers. Day 8 notes that presentations replace the post-check quiz.

## Source and build
- New module `_src/s_delivery.py` (agendas, quizzes, flex bank).
- `_src/build.py` version string 1.5; renders How to run the day, per-day agendas, trainer quizzes with answers, flex activities, and participant agenda overviews.
- `_src/s_all.py`: v1.5 front-matter note, change log entry, timing assumption updated to point at the new structure.
- `_src/c_intro.py`: participant intro sentence about the daily agenda.
- Lab content modules and `lab-code/` were not changed.

## Link check
The five new documentation URLs above all returned HTTP 200. The placeholder `https://{yourOktaDomain}/oauth2/{authServerId}/v1/token` in a flex scenario is not a live link.
