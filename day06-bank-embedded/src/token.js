const { createRemoteJWKSet, jwtVerify, errors } = require("jose");

let jwks;

function issuer() {
  return process.env.OKTA_ISSUER;
}

function audience() {
  return process.env.OKTA_AUDIENCE || "api://firstbank";
}

function getJwks() {
  if (!jwks) {
    jwks = createRemoteJWKSet(new URL(issuer() + "/v1/keys"));
  }
  return jwks;
}

/**
 * Verify a FirstBank access token.
 * Requires iss = the FirstBank Banking server and aud = api://firstbank.
 * Never logs the token.
 */
async function verifyAccessToken(token) {
  if (!token) {
    const err = new Error("Missing access token");
    err.code = "NO_TOKEN";
    err.status = 401;
    throw err;
  }
  try {
    const { payload } = await jwtVerify(token, getJwks(), {
      issuer: issuer(),
      audience: audience(),
    });
    return payload;
  } catch (e) {
    const err = new Error(publicVerifyMessage(e));
    err.code = e.code || "INVALID_TOKEN";
    err.status = 401;
    throw err;
  }
}

function publicVerifyMessage(e) {
  if (e instanceof errors.JWTClaimValidationFailed && e.claim === "aud") {
    return "This token was not issued for api://firstbank.";
  }
  if (e instanceof errors.JWTClaimValidationFailed && e.claim === "iss") {
    return "This token was not issued by the FirstBank Banking authorization server.";
  }
  if (e && e.code === "ERR_JWT_EXPIRED") return "This session has expired. Please sign in again.";
  return "The access token could not be validated.";
}

function bearerFromReq(req) {
  const h = req.headers.authorization || req.headers.Authorization || "";
  if (h.toLowerCase().startsWith("bearer ")) return h.slice(7).trim();
  if (req.session && req.session.tokens && req.session.tokens.accessToken) {
    return req.session.tokens.accessToken;
  }
  return null;
}

module.exports = { verifyAccessToken, bearerFromReq, issuer, audience };
