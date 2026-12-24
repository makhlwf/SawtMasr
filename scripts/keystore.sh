#!/usr/bin/env bash
# Creates the release signing key, once. The keystore and its password never go
# into this repository: keep them in the password vault and in the GitHub Actions
# secrets listed below.
#
#   scripts/keystore.sh /secure/path/release.keystore
#
# Then:
#   1) base64 -w0 /secure/path/release.keystore   -> secret SAWT_KEYSTORE_BASE64
#   2) the password you typed                     -> secret SAWT_STORE_PASSWORD
#   3) alias                                      -> secret SAWT_KEY_ALIAS
#   4) the same password                          -> secret SAWT_KEY_PASSWORD
set -euo pipefail
OUT="${1:-release.keystore}"
ALIAS="${SAWT_KEY_ALIAS:-sawtmasr}"
if [ -e "$OUT" ]; then echo "$OUT already exists; refusing to overwrite a signing key." >&2; exit 1; fi
keytool -genkeypair -v \
  -keystore "$OUT" \
  -alias "$ALIAS" \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -storetype PKCS12 \
  -dname "CN=Makhlwf Mohammed, O=Sawt Masr, C=LY"
echo
echo "Created $OUT with alias $ALIAS."
echo "Next: add the four GitHub Actions secrets (see the comment at the top of this file)."
