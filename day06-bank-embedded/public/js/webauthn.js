(function () {
  const statusEl = document.getElementById("wa-status");
  const retry = document.getElementById("wa-retry");
  const raw = document.getElementById("wa-options");
  const mode = window.__FB_WEBAUTHN_MODE;
  const postUrl = window.__FB_WEBAUTHN_POST;

  function setStatus(msg) {
    if (statusEl) statusEl.textContent = msg;
  }

  function b64urlToBuf(v) {
    if (!v) return v;
    if (v instanceof ArrayBuffer || ArrayBuffer.isView(v)) return v;
    const s = String(v).replace(/-/g, "+").replace(/_/g, "/");
    const pad = "=".repeat((4 - (s.length % 4)) % 4);
    const bin = atob(s + pad);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out.buffer;
  }

  function bufToB64url(buf) {
    const bytes = new Uint8Array(buf);
    let s = "";
    for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
    return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
  }

  function normalizeCreate(options) {
    const pub = options.publicKey ? options.publicKey : options;
    const o = JSON.parse(JSON.stringify(pub));
    if (o.challenge) o.challenge = b64urlToBuf(o.challenge);
    if (o.user && o.user.id) o.user.id = b64urlToBuf(o.user.id);
    if (Array.isArray(o.excludeCredentials)) {
      o.excludeCredentials = o.excludeCredentials.map(function (c) {
        return Object.assign({}, c, { id: b64urlToBuf(c.id) });
      });
    }
    return { publicKey: o };
  }

  function normalizeGet(options) {
    const pub = options.publicKey ? options.publicKey : options;
    const o = JSON.parse(JSON.stringify(pub));
    if (o.challenge) o.challenge = b64urlToBuf(o.challenge);
    if (Array.isArray(o.allowCredentials)) {
      o.allowCredentials = o.allowCredentials.map(function (c) {
        return Object.assign({}, c, { id: b64urlToBuf(c.id) });
      });
    }
    return { publicKey: o };
  }

  async function run() {
    if (!window.PublicKeyCredential) {
      setStatus("This browser does not support passkeys.");
      return;
    }
    let options = {};
    try {
      options = raw ? JSON.parse(raw.textContent || "{}") : {};
    } catch (e) {
      setStatus("The bank could not read the passkey challenge.");
      return;
    }
    try {
      setStatus("Follow the browser passkey prompt…");
      let cred;
      if (mode === "enroll") {
        cred = await navigator.credentials.create(normalizeCreate(options));
      } else {
        cred = await navigator.credentials.get(normalizeGet(options));
      }
      if (!cred) {
        setStatus("No passkey was returned.");
        return;
      }
      const response = cred.response;
      const body = {
        clientData: bufToB64url(response.clientDataJSON),
        attestation: response.attestationObject ? bufToB64url(response.attestationObject) : undefined,
        authenticatorData: response.authenticatorData ? bufToB64url(response.authenticatorData) : undefined,
        signatureData: response.signature ? bufToB64url(response.signature) : undefined,
        id: cred.id,
      };
      const res = await fetch(postUrl, {
        method: "POST",
        headers: { "Content-Type": "application/json", Accept: "application/json" },
        body: JSON.stringify(body),
      });
      const data = await res.json();
      if (data && data.redirect) {
        window.location = data.redirect;
        return;
      }
      if (!data.ok) setStatus(data.error || "The bank could not verify the passkey.");
    } catch (err) {
      const msg = (err && err.message) || String(err);
      setStatus(
        "The passkey ceremony was rejected: " +
          msg +
          " This is expected on localhost when the relying party is the Okta domain. Use the authenticator app, or Skip if that is offered."
      );
    }
  }

  if (retry) retry.addEventListener("click", run);
  run();
})();
