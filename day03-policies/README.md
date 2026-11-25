# Day 3 (existing-users edition)

There is no new application to build for Day 3. Policies, zones and groups are created in the Admin Console (or API). Sign-in still uses the Lab 1.2 Spring app, `day01-spring-web-login`.

This shared org is at its active-user cap. Do **not** create or activate users. You are the Sales test user.

## Personas

| Lab name | Who it is now |
|---|---|
| You (admin) | Your existing ACTIVE account |
| Sam | You, after you add only yourself to `{px}-Sales` |
| Erin | A consenting existing ACTIVE user (or you). Revert Title afterwards. If you have no Workflows access, this is a trainer demo. |

Do not use or change the unprefixed `Sales` group, and do not lock or suspend a classmate.

## Shared objects already in the org (trainer-created)

| Object | Id | Notes |
|---|---|---|
| Group `Class-Sales` | `00g1aap3nhodaLQIj698` | Empty until a consenting volunteer is added for the trainer demo; remove them afterwards. |
| Auth policy `Class Lab apps` | `rst1aaoz4cg1pt39y698` | Password, 1 factor. Effective rule: `Class-password` (priority 1). Assign only to your `{px}-Lab Web App` or to `Class-Lab Web App`. |
| App `Class-Lab Web App` | `0oa1aap11kh4VkwIn698` (client id is the same) | Trainer practice app. Redirect: `http://localhost:8080/login/oauth2/code/okta`. Not the public trainer OIDC app. Copy the client secret from the Admin Console General tab (it is not stored in this repo). |

Do **not** assign `Class Lab apps` to Okta Lab OIDC (trainer), the trainer SAML apps, or the Lab Orders apps.

## Trainer demo of sign-in (localhost)

```bash
cd lab-code/day01-spring-web-login
export OKTA_ISSUER=https://trial-9871328.okta.com/oauth2/default
export OKTA_CLIENT_ID=0oa1aap11kh4VkwIn698
export OKTA_CLIENT_SECRET='paste-from-admin-console'
# omit APP_BASE_URL so the app uses http://localhost:8080
mvn spring-boot:run
```

Open http://localhost:8080, sign in as yourself. Add yourself (or a volunteer) to `Class-Sales` first, or the app assignment will deny access.

## Cleanup (after class)

Unassign `Class-Sales` from `Class-Lab Web App`, deactivate and delete the app, deactivate and delete the `Class Lab apps` policy, delete `Class-Sales` once any volunteer has been removed. Participants delete only their own `{px}-` groups, policies, zones and apps.
