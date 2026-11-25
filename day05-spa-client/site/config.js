// Local run: edit these, then serve this folder (e.g. npx http-server -p 8085) and use APP URL as redirect URI.
window.LAB_CONFIG = {
  issuer:   "https://{yourOktaDomain}/oauth2/default",
  clientId: "{spaClientId}",
  apiBase:  "http://localhost:8081",
  scopes:   "openid profile email orders:read offline_access"
};
