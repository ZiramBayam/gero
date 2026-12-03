#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 2 ]]; then
    echo "Usage: sign-release.sh UNSIGNED_APK OUTPUT_DIRECTORY" >&2
    exit 2
fi

: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
: "${GERO_KEYSTORE:?Set GERO_KEYSTORE to the release keystore path}"
: "${GERO_KEY_ALIAS:?Set GERO_KEY_ALIAS to the release key alias}"
: "${GERO_STORE_PASSWORD:?Set GERO_STORE_PASSWORD in the environment}"
: "${GERO_KEY_PASSWORD:?Set GERO_KEY_PASSWORD in the environment}"

if [[ -n ${JAVA_HOME:-} ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi

unsigned=$1
destination=$2
tools="$ANDROID_HOME/build-tools/37.0.0"
version=$("$tools/aapt2" dump badging "$unsigned" | sed -n "s/^package: .*versionName='\([^']*\)'.*/\1/p")
if [[ ! $version =~ ^[0-9]+\.[0-9]+\.[0-9]+([.-][a-zA-Z0-9.-]+)?$ ]]; then
    echo "Invalid or missing APK version" >&2
    exit 2
fi

name="gero-$version.apk"
mkdir -p "$destination"
work=$(mktemp -d "$destination/.signing.XXXXXX")
trap 'rm -rf "$work"' EXIT
"$tools/apksigner" sign --ks "$GERO_KEYSTORE" --ks-key-alias "$GERO_KEY_ALIAS" \
    --ks-pass env:GERO_STORE_PASSWORD --key-pass env:GERO_KEY_PASSWORD \
    --v4-signing-enabled false --out "$work/$name" "$unsigned"
"$tools/apksigner" verify --verbose --print-certs "$work/$name"
(cd "$work" && sha256sum "$name" >"$name.sha256" && sha256sum -c "$name.sha256")
mv "$work/$name" "$work/$name.sha256" "$destination/"
