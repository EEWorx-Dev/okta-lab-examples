require("dotenv").config({ path: require("path").join(__dirname, "..", ".env") });

const path = require("path");
const express = require("express");
const session = require("express-session");
const QRCode = require("qrcode");
const { findCustomer, dobMatches, normalizeCustId } = require("./cif");
const admin = require("./okta-admin");
const idx = require("./idx");
const { verifyAccessToken, bearerFromReq, audience } = require("./token");

const PORT = Number(process.env.APP_PORT || 8080);
const BIND = process.env.APP_BIND || "127.0.0.1";
const APP_NAME = "FirstBank Internet Banking";
const BEHIND_HTTPS = (process.env.APP_BASE_URL || "").startsWith("https://");

const app = express();
if (BEHIND_HTTPS || process.env.TRUST_PROXY) {
  // Caddy terminates TLS and forwards X-Forwarded-*.
  app.set("trust proxy", 1);
}
app.set("view engine", "ejs");
app.set("views", path.join(__dirname, "..", "views"));
app.use("/static", express.static(path.join(__dirname, "..", "public")));
app.use(express.urlencoded({ extended: false }));
app.use(express.json({ limit: "1mb" }));
app.use(
  session({
    name: "fb.sid",
    secret: process.env.SESSION_SECRET || "dev-only-change-me",
    resave: false,
    saveUninitialized: false,
    cookie: { httpOnly: true, sameSite: "lax", secure: BEHIND_HTTPS, maxAge: 1000 * 60 * 30 },
  })
);

app.use((req, res, next) => {
  const mobile = req.path === "/m" || req.path.startsWith("/m/");
  req.basePath = mobile ? "/m" : "";
  res.locals.mobile = mobile;
  res.locals.appName = APP_NAME;
  res.locals.basePath = req.basePath;
  res.locals.customer = req.session.customer || null;
  res.locals.flash = req.session.flash || null;
  delete req.session.flash;
  next();
});

function flash(req, type, message) {
  req.session.flash = { type, message };
}

function want(req, path) {
  return (req.basePath || "") + path;
}

function redirectTo(res, req, path) {
  return res.redirect(want(req, path));
}

function safeError(err) {
  if (!err) return "Something went wrong.";
  const msg = err.message || String(err);
  if (/SSWS|Bearer|client_secret|client_assertion|private key|OKTA_SERVICE|Service token|activationToken|OKTA_API_TOKEN|OKTA_CLIENT_SECRET/i.test(msg)) {
    return "The bank could not complete that step. Please try again or contact the branch.";
  }
  return msg;
}

function render(res, view, data) {
  return res.render(view, data || {});
}

async function routeTransaction(req, res, tx, extra) {
  extra = extra || {};
  req.session.idxSummary = idx.summarizeTransaction(tx);

  if (tx && tx.status === "SUCCESS" && tx.tokens) {
    const tokens = tx.tokens;
    req.session.tokens = {
      accessToken: tokens.accessToken && tokens.accessToken.accessToken,
      idToken: tokens.idToken && tokens.idToken.idToken,
      expiresAt: tokens.accessToken && tokens.accessToken.expiresAt,
      claims: (tokens.idToken && tokens.idToken.claims) || {},
    };
    idx.clearIdx(req);
    return redirectTo(res, req, "/accounts");
  }

  const messages = (tx && (tx.messages || []).map((m) => m.message)) || [];
  const error = extra.error || messages[0];
  const next = tx && tx.nextStep;
  const name = next && next.name;

  if (!tx || tx.status === "FAILURE" || tx.status === "TERMINAL") {
    return render(res, "message", {
      title: "We could not continue",
      error: error || "The sign-in session ended. Please start again.",
      backHref: want(req, "/login"),
      backLabel: "Back to sign in",
    });
  }

  if (name === "identify") {
    return render(res, "login-identify", { error, title: extra.title });
  }

  if (name === "challenge-authenticator" || name === "challenge-webauthn" || name === "authenticator-verification-data") {
    if (idx.isPasswordStep(next) || idx.authenticatorKey(next).includes("password")) {
      return render(res, "login-password", {
        error,
        custId: (req.session.customer && req.session.customer.custId) || "",
      });
    }
    if (idx.isWebAuthnStep(next) || name === "challenge-webauthn") {
      return renderWebAuthn(req, res, tx, "verify", error);
    }
    if (idx.isOtpStep(next) || /otp|google/i.test(idx.authenticatorKey(next) + (next.authenticator && next.authenticator.displayName || ""))) {
      return render(res, "otp-verify", {
        error,
        authenticatorName: (next.authenticator && next.authenticator.displayName) || "Authenticator app",
      });
    }
    return render(res, "generic-challenge", { error, step: next });
  }

  if (name === "enroll-authenticator" || name === "enroll-webauthn") {
    if (idx.isPasswordStep(next) || idx.authenticatorKey(next).includes("password")) {
      return render(res, "set-password", { error, isActivation: Boolean(req.session.activating) });
    }
    if (idx.isWebAuthnStep(next) || name === "enroll-webauthn") {
      return renderWebAuthn(req, res, tx, "enroll", error);
    }
    if (idx.isOtpStep(next) || /otp|google/i.test(idx.authenticatorKey(next) + (next.authenticator && next.authenticator.displayName || ""))) {
      return renderOtpEnroll(req, res, tx, error);
    }
    return render(res, "generic-challenge", { error, step: next });
  }

  if (name === "select-authenticator-authenticate") {
    return render(res, "select-authenticator", {
      error,
      mode: "verify",
      options: authenticatorOptions(next),
    });
  }

  if (name === "select-authenticator-enroll") {
    return render(res, "select-authenticator", {
      error,
      mode: "enroll",
      options: authenticatorOptions(next),
      canSkip: Boolean(idx.findStep(tx, "skip")),
    });
  }

  if (name === "skip") {
    const client = idx.createAuthClient(req);
    const skipped = await client.idx.proceed({ step: "skip" });
    return routeTransaction(req, res, skipped);
  }

  return render(res, "generic-challenge", { error: error || "Unexpected step: " + name, step: next });
}

function authenticatorOptions(step) {
  const inputs = (step && step.inputs) || [];
  const authInput = inputs.find((i) => i.name === "authenticator") || {};
  return (authInput.options || step.options || []).map((o) => ({
    value: (o.value && (o.value.id || o.value.key)) || o.value || o.key,
    id: o.value && o.value.id,
    key: (o.value && (o.value.key || o.value.type)) || o.key,
    label: o.label || (o.value && o.value.displayName) || "Authenticator",
  }));
}

async function renderOtpEnroll(req, res, tx, error) {
  const ctx = idx.contextualData(tx) || {};
  const qrUri = ctx.qrcode && (ctx.qrcode.href || ctx.qrcode.src);
  const sharedSecret = ctx.sharedSecret || ctx.secret;
  const otpauth = ctx.qrcode && ctx.qrcode.href;
  let qrDataUrl = null;
  const source = otpauth || qrUri;
  if (source && /^otpauth:|^https?:|^data:image/i.test(source)) {
    try {
      if (source.startsWith("data:")) qrDataUrl = source;
      else qrDataUrl = await QRCode.toDataURL(source, { margin: 1, width: 220 });
    } catch {
      qrDataUrl = null;
    }
  }
  // Do not log sharedSecret
  return render(res, "otp-enroll", {
    error,
    qrDataUrl,
    sharedSecret: sharedSecret || null,
    authenticatorName: (tx.nextStep.authenticator && tx.nextStep.authenticator.displayName) || "Google Authenticator",
  });
}

async function renderWebAuthn(req, res, tx, mode, error) {
  const ctx = idx.contextualData(tx) || {};
  const activationData = ctx.activationData || ctx;
  const challengeData = ctx.challengeData || ctx;
  const payload = mode === "enroll" ? activationData : challengeData;
  return render(res, "passkey", {
    error,
    mode,
    rpId: payload.rpId || payload.rp && payload.rp.id || "fb.eeworx.dev",
    webauthnOptions: JSON.stringify(payload),
    notice:
      "Passkey challenges now use RP ID fb.eeworx.dev. That ceremony only completes on a page at https://fb.eeworx.dev (or another subdomain of fb.eeworx.dev). A FirstBank page on localhost will be rejected by the browser — use the authenticator app instead, or open the bank UI through the HTTPS tunnel described in TRAINER-NOTES.md.",
  });
}

async function currentTx(req) {
  const client = idx.createAuthClient(req);
  try {
    const tx = await client.idx.getFlowStatus();
    if (tx && tx.status) return { client, tx };
  } catch {
    // no live transaction
  }
  return { client, tx: null };
}

function requireBankSession(req, res, next) {
  if (!req.session.tokens || !req.session.tokens.accessToken) {
    flash(req, "error", "Please sign in to continue.");
    return redirectTo(res, req, "/login");
  }
  next();
}

// ---- Pages ----
app.get(["/", "/m"], (req, res) => {
  if (req.session.tokens) return redirectTo(res, req, "/accounts");
  render(res, "landing", {});
});

app.get(["/login", "/m/login"], (req, res) => {
  if (req.session.tokens) return redirectTo(res, req, "/accounts");
  render(res, "login-identify", { error: null });
});

app.post(["/login", "/m/login"], async (req, res, next) => {
  try {
    const cust = findCustomer(req.body.custId);
    if (!cust) {
      return render(res, "login-identify", {
        error: "We could not find that customer ID. Check the number on your welcome letter.",
        custId: req.body.custId || "",
      });
    }
    req.session.customer = {
      custId: cust.custId,
      firstName: cust.firstName,
      lastName: cust.lastName,
      oktaLogin: cust.oktaLogin,
      oktaId: cust.oktaId,
    };
    if (admin.enabled() && cust.oktaId) {
      try {
        const lookup = await admin.getUser(cust.oktaId);
        const st = lookup.data && lookup.data.status;
        if (st === "STAGED") {
          return render(res, "login-identify", {
            error: "This customer ID has not been activated yet. Use Activate my ID with your date of birth first.",
            custId: cust.custId,
          });
        }
      } catch (e) {
        // If the Users API is unavailable, continue with IDX identify.
      }
    }
    idx.clearIdx(req);
    const client = idx.createAuthClient(req);
    const tx = await client.idx.authenticate({ username: cust.oktaLogin });
    return routeTransaction(req, res, tx);
  } catch (err) {
    next(err);
  }
});

app.post(["/login/password", "/m/login/password"], async (req, res, next) => {
  try {
    const client = idx.createAuthClient(req);
    const tx = await client.idx.proceed({ password: req.body.password });
    return routeTransaction(req, res, tx);
  } catch (err) {
    next(err);
  }
});

app.get(["/register", "/m/register"], (req, res) => {
  render(res, "register", { error: null, values: {} });
});

app.post(["/register", "/m/register"], async (req, res, next) => {
  try {
    const cust = findCustomer(req.body.custId);
    const dob = req.body.dob;
    if (!cust || !dobMatches(cust, dob)) {
      return render(res, "register", {
        error: "The customer ID and date of birth do not match our records. Please try again.",
        values: { custId: req.body.custId || "", dob: req.body.dob || "" },
      });
    }
    req.session.customer = {
      custId: cust.custId,
      firstName: cust.firstName,
      lastName: cust.lastName,
      oktaLogin: cust.oktaLogin,
      oktaId: cust.oktaId,
    };

    const { status, data } = await admin.getUser(cust.oktaId);
    const oktaStatus = data && data.status;
    if (status !== 200) {
      return render(res, "register", {
        error: "We could not look up this customer in the identity service. Please try again later.",
        values: { custId: cust.custId, dob },
      });
    }
    if (oktaStatus === "ACTIVE" || oktaStatus === "PASSWORD_EXPIRED" || oktaStatus === "RECOVERY") {
      flash(req, "info", "This customer ID is already activated. Please sign in.");
      return redirectTo(res, req, "/login");
    }
    if (oktaStatus !== "STAGED" && oktaStatus !== "PROVISIONED") {
      return render(res, "register", {
        error: "This customer ID cannot be activated from Internet Banking (status: " + oktaStatus + "). Please visit a branch.",
        values: { custId: cust.custId, dob },
      });
    }

    // PROVISIONED users are already activated; STAGED need activate.
    let activationToken = null;
    if (oktaStatus === "STAGED") {
      const result = await admin.activateWithoutEmail(cust.oktaId);
      if (!result.ok) {
        return render(res, "register", {
          error: result.errorSummary,
          values: { custId: cust.custId, dob },
          capBlocked: Boolean(result.skipped) || result.status === 400 || result.status === 403 || result.status === 409,
        });
      }
      activationToken = result.activationToken;
    }

    idx.clearIdx(req);
    const client = idx.createAuthClient(req);
    req.session.activating = true;
    let tx;
    if (activationToken) {
      tx = await client.idx.start({ activationToken });
    } else {
      // Already provisioned: start a normal authenticate so they can set/use a password if IDX allows
      tx = await client.idx.authenticate({ username: cust.oktaLogin });
    }
    return routeTransaction(req, res, tx);
  } catch (err) {
    next(err);
  }
});

app.post(["/auth/password", "/m/auth/password"], async (req, res, next) => {
  try {
    const password = req.body.password;
    const confirm = req.body.confirm;
    if (!password || password !== confirm) {
      return render(res, "set-password", {
        error: "The two passwords do not match.",
        isActivation: Boolean(req.session.activating),
      });
    }
    const client = idx.createAuthClient(req);
    const tx = await client.idx.proceed({ password });
    return routeTransaction(req, res, tx);
  } catch (err) {
    next(err);
  }
});

app.post(["/auth/otp", "/m/auth/otp"], async (req, res, next) => {
  try {
    const client = idx.createAuthClient(req);
    // Send only verificationCode. okta-auth-js maps it once to credentials.passcode.
    // Passing both verificationCode and credentials used to be confusing and is unnecessary.
    const code = String(req.body.code || req.body.verificationCode || req.body.passcode || "").trim();
    const tx = await client.idx.proceed({ verificationCode: code });
    return routeTransaction(req, res, tx);
  } catch (err) {
    next(err);
  }
});

app.post(["/auth/select", "/m/auth/select"], async (req, res, next) => {
  try {
    const client = idx.createAuthClient(req);
    const { tx } = await (async () => {
      try {
        return { tx: await client.idx.proceed({ authenticator: req.body.authenticator }) };
      } catch (e) {
        return { tx: await client.idx.proceed({ authenticator: { id: req.body.authenticator } }) };
      }
    })();
    return routeTransaction(req, res, tx);
  } catch (err) {
    next(err);
  }
});

app.post(["/auth/skip", "/m/auth/skip"], async (req, res, next) => {
  try {
    const client = idx.createAuthClient(req);
    const tx = await client.idx.proceed({ step: "skip" });
    return routeTransaction(req, res, tx);
  } catch (err) {
    next(err);
  }
});

app.post(["/auth/webauthn", "/m/auth/webauthn"], async (req, res, next) => {
  try {
    const client = idx.createAuthClient(req);
    const attestation = req.body;
    const tx = await client.idx.proceed({ credentials: attestation });
    if (req.headers.accept && req.headers.accept.includes("application/json")) {
      const summary = idx.summarizeTransaction(tx);
      if (tx.status === "SUCCESS" && tx.tokens) {
        req.session.tokens = {
          accessToken: tx.tokens.accessToken && tx.tokens.accessToken.accessToken,
          idToken: tx.tokens.idToken && tx.tokens.idToken.idToken,
          expiresAt: tx.tokens.accessToken && tx.tokens.accessToken.expiresAt,
          claims: (tx.tokens.idToken && tx.tokens.idToken.claims) || {},
        };
        idx.clearIdx(req);
        return res.json({ ok: true, redirect: want(req, "/accounts") });
      }
      return res.json({ ok: true, redirect: want(req, "/auth/continue") });
    }
    return routeTransaction(req, res, tx);
  } catch (err) {
    if (req.headers.accept && req.headers.accept.includes("application/json")) {
      return res.status(400).json({ ok: false, error: safeError(err) });
    }
    next(err);
  }
});

app.get(["/auth/continue", "/m/auth/continue"], async (req, res, next) => {
  try {
    const { tx } = await currentTx(req);
    if (!tx) {
      flash(req, "error", "Your sign-in session expired. Please start again.");
      return redirectTo(res, req, "/login");
    }
    return routeTransaction(req, res, tx);
  } catch (err) {
    next(err);
  }
});

app.get(["/accounts", "/m/accounts"], requireBankSession, async (req, res, next) => {
  try {
    const payload = await verifyAccessToken(req.session.tokens.accessToken);
    const custId = payload.cust_id || (req.session.customer && req.session.customer.custId);
    const customer = findCustomer(custId) || req.session.customer;
    render(res, "accounts", {
      customer: customer || req.session.customer,
      claims: payload,
      accounts: (customer && customer.accounts) || [],
      audience: payload.aud,
    });
  } catch (err) {
    flash(req, "error", err.message || "Please sign in again.");
    return redirectTo(res, req, "/login");
  }
});

app.get(["/api/accounts", "/m/api/accounts"], async (req, res) => {
  try {
    const token = bearerFromReq(req);
    const payload = await verifyAccessToken(token);
    const custId = payload.cust_id;
    const customer = findCustomer(custId);
    if (!customer) {
      return res.status(404).json({ error: "Unknown customer ID in token." });
    }
    return res.json({
      cust_id: custId,
      aud: payload.aud,
      iss: payload.iss,
      permissions: payload.permissions || [],
      accounts: customer.accounts,
    });
  } catch (err) {
    return res.status(err.status || 401).json({ error: err.message || "Unauthorized" });
  }
});

app.post(["/logout", "/m/logout"], (req, res) => {
  const dest = want(req, "/");
  req.session.destroy(() => {
    res.redirect(dest);
  });
});

app.get("/healthz", (req, res) => {
  res.json({ ok: true, app: APP_NAME });
});

app.use((err, req, res, next) => {
  const message = safeError(err);
  if (res.headersSent) return next(err);
  const status = err.status || 500;
  // Always pass the values _head.ejs needs. If this handler runs before the
  // locals middleware (for example a session error), res.locals.appName is missing.
  res.status(status).render("message", {
    title: "Something went wrong",
    error: message,
    backHref: want(req, "/"),
    backLabel: "Back to FirstBank",
    appName: APP_NAME,
    mobile: Boolean(req.basePath),
    basePath: req.basePath || "",
    customer: (req.session && req.session.customer) || null,
  });
});

app.listen(PORT, BIND, () => {
  console.log(APP_NAME + " listening on " + BIND + ":" + PORT);
  admin.logMode();
});
