#!/bin/bash
# Run this once, on your own computer. It makes the private key that proves a release is yours.
set -e
[ -e omnifile-signing.p12 ] && { echo "omnifile-signing.p12 already exists here. Not touching it."; exit 1; }
read -rsp "Choose a long password: " P; echo; read -rsp "Type it again: " Q; echo; [ "$P" = "$Q" ] && [ ${#P} -ge 12 ] || { echo "They must match and have at least 12 characters."; exit 1; }
export P; keytool -genkeypair -keystore omnifile-signing.p12 -storetype PKCS12 -alias omnifile -keyalg RSA -keysize 4096 -validity 12000 -dname "CN=OmniFile" -storepass:env P
base64 < omnifile-signing.p12 | tr -d '\n' > omnifile-signing.txt; chmod 600 omnifile-signing.*
echo "Done. Next: docs/SIGNING.md, step 2. Never put either file in the repository."
