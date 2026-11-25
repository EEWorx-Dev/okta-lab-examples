#!/usr/bin/env bash
# Decode (NOT verify) a JWT locally, so tokens never get pasted into third-party web sites.
#   ./jwt-decode.sh "$ACCESS_TOKEN"
python3 - "$1" <<'PY'
import sys, json, base64
parts = sys.argv[1].split(".")
dec = lambda s: json.loads(base64.urlsafe_b64decode(s + "=" * (-len(s) % 4)))
print("header:", json.dumps(dec(parts[0]), indent=2))
print("payload:", json.dumps(dec(parts[1]), indent=2))
PY
