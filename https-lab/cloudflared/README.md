# Alternative: Cloudflare Tunnel (not tested)

Use this only if you'd rather not run the frp relay. Cloudflare terminates TLS and sends
`X-Forwarded-Proto: https`, so the lab apps build https URLs the same way.

What it costs you compared with the default (VPS + Caddy + frp):

- **DNS move.** A tunnel hostname must be in a zone that Cloudflare hosts. eeworx.dev's nameservers are
  Google's today, and Cloudflare only hosts a delegated subdomain such as okta-lab.eeworx.dev on Enterprise plans.
  So the whole eeworx.dev zone moves to Cloudflare (Free plan is fine for DNS).
- **Certificates for nested names.** `jd-api.okta-lab.eeworx.dev` is two levels below eeworx.dev.
  Universal SSL only covers `eeworx.dev` and `*.eeworx.dev`, so you need Advanced Certificate Manager
  (paid add-on) for `*.okta-lab.eeworx.dev`. The free alternative is `LAB_DOMAIN=eeworx.dev`, which gives names like
  `jd-api.eeworx.dev` (the guide's URLs then read with that zone).
- **One tunnel and one credential file per participant** (script in `config.yml.example`), sent privately.
- cloudflared connects out on port 7844 (UDP for QUIC, or TCP with `--protocol http2`); a network that allows
  only 443 blocks it, while the frp relay works over 443.

The trainer demo instance can still run on the VPS (Caddy) or behind its own tunnel.
