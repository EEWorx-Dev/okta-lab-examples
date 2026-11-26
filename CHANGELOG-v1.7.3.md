# Lab code v1.7.3 (26 Nov 2026): channel-specific authorization (mobile read-only)

- **SPA (`day05-spa-client`):** `?client=mobile` (kept in `sessionStorage` across the OAuth redirect) uses the
  Orders Mobile (demo) public PKCE client `0oa1abh6qd0xDfVR0698` and requests only
  `openid profile email offline_access orders:read`. The default remains the web SPA
  `0oa1aaksgtqfuJMmc698` with the existing `config.js` scopes. A banner shows
  **Channel: Mobile (read-only)** or **Channel: Web**; "Switch to …" clears tokens and signs out.
  Cache-buster: `app.js?v=1.7.3`. Demo: https://spa.okta-lab.eeworx.dev/?client=mobile
- **Orders API access policy** "Mobile - read only" (`00p1abh35ve4BpHjb698`, priority 1) is assigned only to
  that mobile client. Rule "Mobile read-only grants" (`0pr1abh7ee5eK81t6698`) allows Authorization Code and
  scopes `openid profile email offline_access orders:read` only. Existing policy "Orders clients"
  (`00p1aarfekg1lFubs698`, now priority 2) is still assigned to the web SPA and the introspection client, scopes `*`.
- **Claims** `permissions` (`ocl1aar4u0fpDj53L698`, access token) and `app_permissions` (`ocl1aarci1oKAisgd698`, ID token)
  on the Orders API server now cap the mobile client to `orders:read` via `app.clientId`. The web SPA mapping is unchanged.
  Sign out and in again so the new claim is in the token. Then on the mobile channel, GET /api/orders is 200 and
  POST/DELETE are 403 even for Sales or FC Admins.
