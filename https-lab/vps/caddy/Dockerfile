# Caddy with DNS-01 providers for the wildcard *.okta-lab.eeworx.dev certificate.
# googleclouddns: eeworx.dev (or a delegated okta-lab.eeworx.dev zone) in Google Cloud DNS
# cloudflare:     the zone on Cloudflare
FROM caddy:2.11-builder AS compile
RUN xcaddy build \
    --with github.com/caddy-dns/googleclouddns \
    --with github.com/caddy-dns/cloudflare

FROM caddy:2.11
COPY --from=compile /usr/bin/caddy /usr/bin/caddy
