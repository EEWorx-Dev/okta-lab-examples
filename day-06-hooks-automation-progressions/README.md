# Day 6: hooks and API automation, step by step

This folder continues the Day 5 **orders API** ([`../day-05-resource-server-progressions`](../day-05-resource-server-progressions),
Steps 01 to 11) with the Day 6 topics: **event hooks, token inline hooks, the System Log API and bulk provisioning**.
Each step is one small commit, numbered on from Day 5, so the same app keeps growing.

It covers the Java side of Labs 6.1 to 6.4. The Node.js samples the guide uses
([`../day06-event-hook`](../day06-event-hook), [`../day06-token-hook`](../day06-token-hook),
[`../day06-system-log`](../day06-system-log), [`../day06-bulk-provisioning`](../day06-bulk-provisioning)) do the same
jobs; the hook paths (`/okta/events`, `/okta/token`), the `HOOK_SECRET` value and the `customerTier` claim are the same, so
either one can sit behind the hook Okta calls.

**Stack:** Spring Boot 4.1.3, Spring Security 7.1.x, Okta Spring Boot Starter 3.1.0, Java 17+, Maven 3.9+. No new dependencies.

> This README grows with the code. At this commit it covers **no Day 6 step yet** (the Day 5 starting point).

## How to follow along

Every step is one commit on the `progressions` branch, and each commit message starts with `Step NN:`.
One branch holds every day: Day 5 (`day-05-resource-server-progressions`, Steps 01-11) comes first, then Day 6.

```bash
git clone https://github.com/EEWorx-Dev/okta-lab-examples.git
cd okta-lab-examples
git checkout progressions
git log --oneline --reverse -- day-06-hooks-automation-progressions   # one line per step

# Jump to a step (detached HEAD) by its message, no SHA needed:
git checkout $(git log progressions --format=%h --grep='^Step 13:')
cd day-06-hooks-automation-progressions && mvn verify

git show <sha> -- day-06-hooks-automation-progressions        # what one step changed
git checkout progressions                               # back to the latest step
```

**Run any step:** `mvn spring-boot:run` (or `mvn package && java -jar target/*.jar`) from this folder. Port `8081`, like Day 5.
**Test any step:** `mvn verify`. Every step compiles and its tests pass, and none of the tests call Okta.

## Where this starts: Day 5, Steps 01 to 11

The first three commits on this folder (`Day 6 baseline 1/3` to `3/3`) copy the Day 5 final state unchanged (only the
Maven `artifactId`, the application class comment and this README differ).
What you already have, from Day 5:

| Step | Day 5 topic |
|---|---|
| 01-02 | plain REST API, then Spring Security and your own `SecurityFilterChain` |
| 03-04 | Okta resource server (signature, `iss`, `aud`, `exp`) and `SCOPE_*` URL rules |
| 05-08 | `OktaAuthorities` (`PERM_*`, `ROLE_*`), `@PreAuthorize`, meta-annotations, ownership with `@orderGuard` |
| 09-11 | CORS for the SPA and `/whoami`, token introspection, the authorization matrix tests |

The Day 5 README explains each of them: [`../day-05-resource-server-progressions/README.md`](../day-05-resource-server-progressions/README.md).

## Day 6 steps

Nothing yet: at this commit the folder is the Day 5 final state (Step 11) copied into a new folder. Step 12 is the next commit.

## Okta settings these steps expect

Use placeholders for your own org; never commit real values (tokens, hook secrets, client secrets).

**From Day 5 (unchanged):**

| Thing | Value |
|---|---|
| Authorization server | Custom AS, issuer `https://{yourOktaDomain}/oauth2/{ordersAuthServerId}` |
| Audience | `api://orders` |
| Scopes | `orders:read`, `orders:create`, `orders:delete` |
| `groups` / `permissions` claims (access token) | as in the Day 5 README |
| Demo users | Elisha (Customers), Parth (Sales), Abhi and Shwetha (FC Admins), Vishal (no orders group) |

**Day 6 additions (each one is set up by the trainer in the shared org; Super Admin only):**

| Thing | Used from | Value |
|---|---|---|
| Event hook | Step 12-13 | URL `https://{publicHost}/okta/events`, authentication field `authorization`, secret = your `HOOK_SECRET`; events `user.lifecycle.create`, `user.lifecycle.deactivate` |
| Token inline hook | Step 14 | URL `https://{publicHost}/okta/token`, authentication field `authorization`, secret = your `HOOK_SECRET` |
| Access policy rule | Step 14-15 | on the orders authorization server: the rule's "Use this inline hook" = the token hook |
| API token or service app | Step 16-17 | `okta.logs.read` (Step 16); `okta.users.manage` + `okta.groups.manage` (Step 17, only with `--apply`) |

`{publicHost}` is wherever this app is reachable over HTTPS: the lab tunnel (`https://{px}-event-hook.okta-lab.eeworx.dev`
pointed at port 8081, or `PORT=8082`), ngrok, or the deployed orders API.
