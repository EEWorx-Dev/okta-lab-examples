# Lab code v1.7 (25 Nov 2026): OIDC custom claims + introspection examples
- New `OIDC-custom-claims-examples.md`: group attribute `permissions` -> access token claim `permissions` / ID token
  `app_permissions`, groups/department claims, introspection vs local JWT, revoke demo, demo script, Token Preview checks.
- day01-spring-web-login: shows idTokenClaims, userInfoClaims, accessTokenClaims, authorities; `/demo`, `/demo/create-order`
  (PERM_orders:create), `/demo/admin` (PERM_admin); `OKTA_SCOPES`.
- day05-resource-server: PERM_* from `permissions`; Example 1 `/introspect/orders` (introspection only);
  Example 2 `/api/orders` (local JWT) vs `/api/orders/verified`, POST, DELETE (JWT + introspection); CORS; INTROSPECT_CLIENT_ID/SECRET.
- New day05-spa-client: plain-JS Auth Code + PKCE SPA (Caddy static, :8085) with API buttons and /v1/revoke.
- https-lab: `spa` service (profile okta), Caddy route + on-demand TLS allowlist for spa / <px>-spa, smoke test, trainer.env.example,
  lab-tunnel.sh `spa` app (8085).
