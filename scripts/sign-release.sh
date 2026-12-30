#!/bin/bash
# sign-release.sh <folder of APKs>: signs with the owner's private key when GitHub has one, and leaves the test key otherwise.
# The old key vouches for the new one (APK Signature Scheme v3 rotation), so copies already installed keep updating.
set -e
BT=$(ls -d "${ANDROID_HOME:-$ANDROID_SDK_ROOT}"/build-tools/* | sort -V | tail -1); OLD=(--ks keystore/sideload.p12 --ks-type PKCS12 --ks-key-alias omnifile --ks-pass pass:omnifile)
if [ -z "$SIGNING_KEY" ]; then echo "No private signing key is set, so this release keeps the public test key. See docs/SIGNING.md."; exit 0; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT; umask 077; printf %s "$SIGNING_KEY" | base64 -d > "$T/new.p12"; export SIGNING_PASSWORD
NEW=(--ks "$T/new.p12" --ks-type PKCS12 --ks-key-alias omnifile --ks-pass env:SIGNING_PASSWORD)
# After the handover the old key may not sign anything a phone would accept as an update.
"$BT/apksigner" rotate --out "$T/lineage" --old-signer "${OLD[@]}" --set-rollback false --new-signer "${NEW[@]}"
for a in "$1"/*.apk; do "$BT/apksigner" sign --min-sdk-version 29 --rotation-min-sdk-version 28 --lineage "$T/lineage" "${OLD[@]}" --next-signer "${NEW[@]}" "$a"; "$BT/apksigner" verify --min-sdk-version 29 --print-certs "$a"; rm -f "$a.idsig"; done
