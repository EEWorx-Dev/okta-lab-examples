# Day 5: Okta resource server, step by step

This folder builds the Day 5 **orders API** (the resource server behind the SPA) one small commit at a time,
so you can see exactly what each piece of Spring Security and Okta configuration adds.
The finished result mirrors [`../day05-resource-server`](../day05-resource-server): same package (`com.example.orders`),
same port (`8081`), same environment variables.

**Stack:** Spring Boot 4.1.3, Spring Security 7.1.x, Okta Spring Boot Starter 3.1.0, Java 17+, Maven 3.9+.

> This README grows with the code. At this commit it covers **Steps 01 to 01**.

## How to follow along

Every step is one commit on the `day05-progressions` branch, and each commit message starts with `Step NN:`.

```bash
git clone https://github.com/EEWorx-Dev/okta-lab-examples.git
cd okta-lab-examples
git checkout day05-progressions
git log --oneline --reverse -- day-05-resource-server-progressions   # one line per step

# Jump to a step (detached HEAD) by its message, no SHA needed:
git checkout $(git log day05-progressions --format=%h --grep='^Step 04:')
cd day-05-resource-server-progressions && mvn verify

# What changed in one step, or between two steps:
git show <sha> -- day-05-resource-server-progressions
git diff <shaOfStep03> <shaOfStep05> -- day-05-resource-server-progressions

git checkout day05-progressions   # back to the latest step
```

On GitHub, open any commit to see its diff, or compare two steps with
`https://github.com/EEWorx-Dev/okta-lab-examples/compare/<a>...<b>` (for example `<shaOfStep03>...<shaOfStep04>`).

**Run any step:** `mvn spring-boot:run` (or `mvn package && java -jar target/*.jar`) from this folder.
**Test any step:** `mvn verify`. Every step compiles and its tests pass, and none of the tests call Okta.

## Steps at a glance

| Step | What you learn | Files touched | Try it | Expected |
|---|---|---|---|---|
| [01](#step-01-plain-spring-boot-orders-api) | A plain REST API with no security | `pom.xml`, `OrdersController`, `OrderStore`, `Order`, `application.properties` | `curl -i localhost:8081/api/orders` | `200` for everyone, even `DELETE` |

## Step 01: Plain Spring Boot orders API

**Goal:** start from an API with no security at all, so every later step has something to protect.

- `GET /api/orders` lists orders from an in-memory store (seeded with `A-1001`).
- `POST /api/orders` with `{"item":"Pen","total":2.5}` creates one, `201`.
- `DELETE /api/orders/{id}` deletes one, `204`, or `404` if it doesn't exist.
- `GET /healthz` is a health check.
- `createdBy` is `anonymous`: nobody is signed in yet. The controller takes a `java.security.Principal`, which
  stays `null` until Step 03 fills it from the Okta token.

**Try it**

```bash
mvn spring-boot:run
curl -i localhost:8081/healthz
curl -i localhost:8081/api/orders
curl -i -X POST localhost:8081/api/orders -H 'Content-Type: application/json' -d '{"item":"Pen","total":2.5}'
curl -i -X DELETE localhost:8081/api/orders/A-1001
```

**Expected:** all four succeed for anyone. That's the problem the rest of the tutorial fixes.

**Test:** `OrdersApiTest` checks that `/healthz` and full create/read/delete work with no credentials.

## Okta settings these steps expect

These are the Day 5 lab settings. Use placeholders for your own org; never commit real values.

| Thing | Value |
|---|---|
| Authorization server | Custom AS, issuer `https://{yourOktaDomain}/oauth2/{ordersAuthServerId}` |
| Audience | `api://orders` |
| Scopes | `orders:read`, `orders:create`, `orders:delete` |
| `groups` claim (access token) | Groups filter, for example "Matches regex" `.*` |
| `permissions` claim (access token) | Expression `Arrays.flatten(user.getGroups({"group.profile.name": {"Sales", "Customers", "FC Admins"}, "operator": "EXACT"}).![profile.permissions])`, built from a `permissions` string-array attribute on each group. See [`../OIDC-custom-claims-examples.md`](../OIDC-custom-claims-examples.md) |
| Groups to permissions | Customers: `orders:read`. Sales: `orders:read`, `orders:create`. FC Admins: `orders:read`, `orders:create`, `orders:delete`, `admin` |
| Demo users | Elisha (Customers), Parth (Sales), Abhi and Shwetha (FC Admins), Vishal (no orders group) |
