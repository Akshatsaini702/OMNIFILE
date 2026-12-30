#!/bin/bash
# test-key-handover.sh <apk>: proves scripts/sign-release.sh with a key made for this run only and thrown away afterwards.
set -e
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT; export SIGNING_PASSWORD=$(head -c 18 /dev/urandom | base64 | tr -d '/+=')
keytool -genkeypair -keystore "$T/k.p12" -storetype PKCS12 -alias omnifile -keyalg EC -groupname secp256r1 -validity 30 -dname "CN=Handover test" -storepass "$SIGNING_PASSWORD" > /dev/null 2>&1
export SIGNING_KEY=$(base64 -w0 "$T/k.p12"); mkdir "$T/a"; cp "$1" "$T/a/t.apk"; BT=$(ls -d "${ANDROID_HOME:-$ANDROID_SDK_ROOT}"/build-tools/* | sort -V | tail -1)
O=$("$BT/apksigner" verify --print-certs "$1" | grep -m1 -oE '[0-9a-f]{64}'); ./scripts/sign-release.sh "$T/a"
N=$("$BT/apksigner" verify --min-sdk-version 29 --print-certs "$T/a/t.apk" | grep -m1 -oE '[0-9a-f]{64}'); L=$("$BT/apksigner" lineage --in "$T/a/t.apk" --print-certs)
[ "$O" != "$N" ] && grep -q "$O" <<< "$L" && grep -q "$N" <<< "$L" && echo "Handover works: the old key $O vouches for the new one $N"
