const { OktaAuth } = require("@okta/okta-auth-js");

const BANK_SCOPES = [
  "openid",
  "profile",
  "offline_access",
  "accounts:read",
  "accounts:write",
  "payments:create",
];

function isMobileRequest(req) {
  return Boolean(req && (req.basePath === "/m" || (req.path && (req.path === "/m" || req.path.startsWith("/m/")))));
}

function sessionStorageProvider(req, storeKey) {
  const key = storeKey || "oktaStoreWeb";
  if (!req.session[key]) req.session[key] = {};
  return {
    getItem(k) {
      const v = req.session[key][k];
      return v === undefined ? null : v;
    },
    setItem(k, value) {
      req.session[key][k] = value;
    },
    removeItem(k) {
      delete req.session[key][k];
    },
  };
}

function createAuthClient(req) {
  const mobile = isMobileRequest(req);
  const storeKey = mobile ? "oktaStoreMobile" : "oktaStoreWeb";
  const storage = sessionStorageProvider(req, storeKey);
  const config = {
    issuer: process.env.OKTA_ISSUER,
    pkce: true,
    devMode: false,
    cookies: { sessionCookie: false, secure: false },
    scopes: BANK_SCOPES,
    storageManager: {
      token: { storageType: "custom", storageProvider: storage },
      transaction: { storageType: "custom", storageProvider: storage },
      "legacy-authn": { storageType: "custom", storageProvider: storage },
    },
  };
  if (mobile) {
    config.clientId = process.env.OKTA_MOBILE_CLIENT_ID;
    config.redirectUri = process.env.OKTA_MOBILE_REDIRECT_URI || "http://localhost:8080/m/callback";
    // Public native client — no client secret
  } else {
    config.clientId = process.env.OKTA_CLIENT_ID;
    config.clientSecret = process.env.OKTA_CLIENT_SECRET;
    config.redirectUri = process.env.OKTA_REDIRECT_URI;
  }
  return new OktaAuth(config);
}

function clearIdx(req) {
  if (!req || !req.session) return;
  if (isMobileRequest(req)) req.session.oktaStoreMobile = {};
  else req.session.oktaStoreWeb = {};
}

function summarizeTransaction(tx) {
  if (!tx) return { status: "UNKNOWN", steps: [], messages: [], next: null };
  const messages = [];
  const rawMessages = tx.messages || (tx.data && tx.data.messages && tx.data.messages.value) || [];
  for (const m of rawMessages) {
    messages.push({
      class: m.class || (m.message && m.class) || "INFO",
      message: m.message || m.i18n && m.i18n.value || String(m),
    });
  }
  const steps = (tx.availableSteps || []).map((s) => ({
    name: s.name,
    type: s.type,
    inputs: (s.inputs || []).map((i) => ({
      name: i.name,
      label: i.label,
      type: i.type,
      required: i.required,
      options: i.options,
    })),
    authenticator: s.authenticator && {
      key: s.authenticator.key || s.authenticator.type,
      displayName: s.authenticator.displayName || s.authenticator.label,
      type: s.authenticator.type,
      id: s.authenticator.id,
    },
    relatesTo: s.relatesTo,
  }));
  return {
    status: tx.status,
    steps,
    messages,
    next: tx.nextStep
      ? {
          name: tx.nextStep.name,
          type: tx.nextStep.type,
          authenticator:
            tx.nextStep.authenticator &&
            (tx.nextStep.authenticator.key || tx.nextStep.authenticator.type),
          displayName:
            tx.nextStep.authenticator &&
            (tx.nextStep.authenticator.displayName || tx.nextStep.authenticator.label),
        }
      : null,
    tokens: Boolean(tx.tokens),
  };
}

function findStep(tx, name) {
  return (tx.availableSteps || []).find((s) => s.name === name) || null;
}

function authenticatorKey(step) {
  if (!step) return "";
  const a = step.authenticator || {};
  return (a.key || a.type || step.key || "").toLowerCase();
}

function isWebAuthnStep(step) {
  const k = authenticatorKey(step);
  return k === "webauthn" || k === "security_key" || k.includes("webauthn") || k.includes("passkey");
}

function isOtpStep(step) {
  const k = authenticatorKey(step);
  return (
    k === "google_otp" ||
    k === "otp" ||
    k === "custom_otp" ||
    k === "app" && (step.authenticator && /google|otp|authenticator/i.test(step.authenticator.displayName || ""))
  );
}

function isPasswordStep(step) {
  const k = authenticatorKey(step);
  return k === "okta_password" || k === "password" || step.name === "challenge-authenticator" && k.includes("password") || step.name === "enroll-authenticator" && k.includes("password");
}

function contextualData(tx) {
  const step = tx && tx.nextStep;
  return (step && (step.authenticator && step.authenticator.contextualData)) ||
    (step && step.contextualData) ||
    (tx && tx.rawIdxState && tx.rawIdxState.currentAuthenticator &&
      tx.rawIdxState.currentAuthenticator.value &&
      tx.rawIdxState.currentAuthenticator.value.contextualData) ||
    {};
}

module.exports = {
  createAuthClient,
  clearIdx,
  isMobileRequest,
  BANK_SCOPES,
  summarizeTransaction,
  findStep,
  authenticatorKey,
  isWebAuthnStep,
  isOtpStep,
  isPasswordStep,
  contextualData,
};
