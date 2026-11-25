# frp server (relay for participant laptops). Official release binary, checksum-pinned.
FROM alpine:3.22
ARG FRP_VERSION=0.72.0
ARG FRP_SHA256_AMD64=daf719b32ca2778770bb92955e231a07414d754378b9af328aa2642862479804
ARG FRP_SHA256_ARM64=02180b857480302fd934e9ddbd50fe2f73229f99062f88756abc6de9df5e95cf
RUN set -eux; arch="$(apk --print-arch)"; \
    case "$arch" in x86_64) a=amd64; sum=$FRP_SHA256_AMD64;; aarch64) a=arm64; sum=$FRP_SHA256_ARM64;; *) echo "unsupported $arch"; exit 1;; esac; \
    wget -q -O /tmp/frp.tgz "https://github.com/fatedier/frp/releases/download/v${FRP_VERSION}/frp_${FRP_VERSION}_linux_${a}.tar.gz"; \
    echo "$sum  /tmp/frp.tgz" | sha256sum -c -; \
    tar -xzf /tmp/frp.tgz -C /tmp; mv /tmp/frp_${FRP_VERSION}_linux_${a}/frps /usr/local/bin/frps; rm -rf /tmp/frp*
COPY frps.toml not-connected.html /etc/frp/
USER nobody
EXPOSE 7000 8080
CMD ["frps", "-c", "/etc/frp/frps.toml"]
