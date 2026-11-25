# Day 5 - 3-actor demo (Okta + Orders API + this browser SPA). Static files only; config.js is written at start
# from env (OKTA_ISSUER, SPA_CLIENT_ID, SPA_API_BASE, SPA_SCOPES). Nothing secret: a SPA is a public client.
FROM caddy:2-alpine
COPY site /srv
COPY entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh
EXPOSE 8085
ENTRYPOINT ["/entrypoint.sh"]
