#!/usr/bin/env bash
# Sign one unsigned, relay-free release build. Never print the signing inputs.
set -euo pipefail
umask 077
: "${RSL_KEYSTORE_BASE64:?Missing RSL_KEYSTORE_BASE64}"
: "${RSL_STORE_PASSWORD:?Missing RSL_STORE_PASSWORD}"
: "${RSL_CERT_SHA256:?Missing RSL_CERT_SHA256}"
apk=${1:?Pass the unsigned APK}
bt="${ANDROID_HOME:?}/build-tools/35.0.0"
pin=${RSL_CERT_SHA256//:/}
[[ "$pin" =~ ^[0-9a-fA-F]{64}$ ]] || { echo 'Invalid certificate digest' >&2; exit 1; }
[[ "${pin,,}" != 41dc84b06bc03da4a63f815436d7ba650136c350150c7e0e5eba3ec68bfc3e22 ]] || { echo 'Do not reuse the diagnostic key' >&2; exit 1; }
tmp=$(mktemp -d "${RUNNER_TEMP:-/tmp}/rsl.XXXXXXXX")
trap 'rm -rf "$tmp"' EXIT
printf '%s' "$RSL_KEYSTORE_BASE64" | base64 --decode >"$tmp/release.p12"
unset RSL_KEYSTORE_BASE64
info=$("$bt/aapt" dump badging "$apk")
grep -Fq "package: name='io.github.raster0x2a.ringsynclink' " <<<"$info"
if grep -q '^application-debuggable' <<<"$info"; then exit 1; fi
version=$(sed -n "s/^package: .*versionName='\([0-9][0-9.]*\)'.*/\1/p" <<<"$info")
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
"$bt/aapt2" dump resources "$apk" >"$tmp/resources"
if grep -Eq 'string/ringping_(legacy_)?origin' "$tmp/resources"; then
    echo 'Public APK must not contain a relay configuration' >&2
    exit 1
fi
name="RingSyncLink-$version.apk"
"$bt/zipalign" -c 4 "$apk"
"$bt/apksigner" sign --ks "$tmp/release.p12" --ks-pass env:RSL_STORE_PASSWORD \
  --ks-key-alias release --key-pass env:RSL_STORE_PASSWORD --out "$tmp/$name" "$apk"
unset RSL_STORE_PASSWORD
"$bt/apksigner" verify --verbose --print-certs "$tmp/$name" >"$tmp/verified"
grep -Fxi "Signer #1 certificate SHA-256 digest: $pin" "$tmp/verified"
mkdir dist
cp "$tmp/$name" dist/
(cd dist && sha256sum "$name" >SHA256SUMS && sha256sum -c SHA256SUMS)
