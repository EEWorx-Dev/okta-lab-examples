# Lab code v1.7.1 (25 Nov 2026): SPA refresh tokens on the Orders API authorization server

- SPA app `0oa1aaksgtqfuJMmc698` ("Lab Orders SPA (browser PKCE)"): Refresh Token grant enabled with
  `rotation_type: ROTATE` and leeway 30 seconds (required for a browser / public client). The trainer
  OIDC app `0oa1aa1tfuezsOtEa698`, the `default` authorization server, and the "Test Auth" server were
  not changed.
- Access policy rule "Orders lab grants" `0pr1aar5luiNP4K8p698` is unchanged. Okta rejects
  `refresh_token` in a custom authorization server rule's `grantTypes` (`E0000001`). Refresh tokens
  are issued when the app has the Refresh Token grant, the rule has a refresh token lifetime
  (already unlimited / 7-day window), and the request includes the built-in `offline_access` scope
  (`scp1aar5e30k5WXN9698` on `aus1aar5e2ue7vQNB698`).
- day05-spa-client: default scopes include `offline_access`. The refresh token is held in memory
  only (not `sessionStorage`). New buttons: **Refresh tokens** (`grant_type=refresh_token`, shows
  the new access token `exp` and that the refresh token rotated) and **Revoke refresh token**
  (`token_type_hint=refresh_token`; a later refresh should fail with `invalid_grant`). The existing
  **Revoke access token** behaviour is unchanged.
- trainer.env `SPA_SCOPES` now includes `offline_access` (see `trainer.env.example`).
- `OIDC-custom-claims-examples.md` section 8 documents the refresh demo (step 6).
