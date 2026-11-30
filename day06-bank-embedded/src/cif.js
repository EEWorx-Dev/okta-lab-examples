const fs = require("fs");
const path = require("path");

const CIF_PATH = path.join(__dirname, "..", "data", "cif.json");

function loadCif() {
  return JSON.parse(fs.readFileSync(CIF_PATH, "utf8"));
}

function normalizeCustId(input) {
  if (!input) return "";
  const raw = String(input).trim();
  const upper = raw.toUpperCase();
  const cif = loadCif();
  if (cif[upper]) return upper;
  const byLogin = Object.values(cif).find(
    (c) => c.oktaLogin && c.oktaLogin.toLowerCase() === raw.toLowerCase()
  );
  return byLogin ? byLogin.custId : upper;
}

function findCustomer(input) {
  const cif = loadCif();
  const id = normalizeCustId(input);
  return cif[id] || null;
}

function dobMatches(customer, enteredDob) {
  if (!customer || !enteredDob) return false;
  const a = String(customer.dob).trim();
  const b = String(enteredDob).trim();
  return a === b;
}

module.exports = { loadCif, normalizeCustId, findCustomer, dobMatches };
