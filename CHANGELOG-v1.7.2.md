# Lab code v1.7.2 (26 Nov 2026): permissions claim on the Orders API server + clearer 403s

- Root cause of SPA "insufficient scope" on GET /api/orders: Elisha's access token from the Orders API
  authorization server (`aus1aar5e2ue7vQNB698`) had `scp` including `orders:read`, `groups` including
  Customers, and `department`, but **no `permissions` claim**. The Customers group already had
  `profile.permissions=["orders:read"]`. Okta omitted the claim because expression A
  (`user.getGroups(...).![profile.permissions]`) failed at mint time. The API's
  `@PreAuthorize("hasAuthority('PERM_orders:read')")` then returned 403, which Spring labels
  `insufficient_scope`.
- Fix (Orders AS only; `default` and Test Auth were not changed): `permissions`
  (`ocl1aar4u0fpDj53L698`, access token) and `app_permissions` (`ocl1aarci1oKAisgd698`, ID token)
  now use expression B, `user.isMemberOfGroupName(...)`, the same mapping already used as
  `permissions_static` on `default`. Sign out and in again so the new claim is in the token.
- day05-resource-server: 403 responses now include a JSON `error_description` that names the missing
  authority (e.g. `PERM_orders:read`) and lists the token's authorities; 401s from the filter chain
  also get a JSON body. The introspector maps both `scope` and `scp` to `SCOPE_*`. Request 401/403
  lines are logged (no tokens).
- day05-spa-client: the result pane shows HTTP status plus `error` / `error_description` from
  `WWW-Authenticate` or the body. Assets are cache-busted (`app.js?v=1.7.2`) and served with
  `Cache-Control: no-store`.
