#!/usr/bin/env bash
# Run from any directory. SDK and signing files are outside the checkout.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
ROOT=$(cd .. && pwd)
SDK=${RSL_SDK:-$ROOT/sdk}
KEYS=${RSL_KEYS:-$ROOT/build}
S="$SDK/android-15"
A="$SDK/android-35/android.jar"
K="$SDK/kotlin"
D=app/src/main
B=$(mktemp -d)
trap 'rm -rf "$B"' EXIT
VERSION=$(sed -n 's/^ *versionName="\([^"]*\)".*/\1/p' app/build.gradle.kts)
CODE=$(sed -n 's/^ *versionCode=\([0-9]*\).*/\1/p' app/build.gradle.kts)
test -n "$CODE" && test -n "$VERSION" || exit 1
ART="$ROOT/RingSyncLink-$VERSION-diagnostics"
mode=${1:-test}
pkg=io.github.raster0x2a.ringsynclink
mkdir -p "$B/gen" "$B/src"
case "$mode" in
  diagnostics)
    test -s "$D/res/values/relay_local.xml"
    test -s "$KEYS/key.p12" && test -s "$KEYS/pass" || exit 1
    pkg=jp.ringping.link
    id=$pkg.inspect
    ;;
  test) id=$pkg ;;
  *) echo "Use test or diagnostics" >&2; exit 2 ;;
esac
# The diagnostic installation retains the original component names.
for f in "$D"/java/io/github/raster0x2a/ringsynclink/*.kt tests/*.java; do
    sed "s/io\\.github\\.raster0x2a\\.ringsynclink/$pkg/g" "$f" > "$B/src/${f##*/}"
done
sed "s/<manifest /<manifest package=\"$pkg\" /;s/android:name=\"\\./android:name=\"$pkg./g" "$D/AndroidManifest.xml" > "$B/AndroidManifest.xml"
sed -i "s/io\.github\.raster0x2a\.ringsynclink\.PULSE/$pkg.PULSE/g" "$B/AndroidManifest.xml"
"$S/aapt2" compile --dir "$D/res" -o "$B/res.zip"
"$S/aapt2" link -I "$A" --manifest "$B/AndroidManifest.xml" --min-sdk-version 33 --target-sdk-version 35 --version-code "$CODE" --version-name "$VERSION" --rename-manifest-package "$id" --rename-resources-package "$id" --java "$B/gen" -o "$B/res.apk" "$B/res.zip"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -bootclasspath "$A" -d "$B/gen" "$B/gen/${pkg//.//}/R.java"
java -cp "$K/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-reflect -no-stdlib -jvm-target 1.8 -classpath "$A:$K/kotlin-stdlib.jar:$B/gen" -d "$B/app.jar" "$B/src/"*.kt
(cd "$B/gen" && zip -q -r ../r.jar . -i '*.class')
CP="$B/app.jar:$K/kotlin-stdlib.jar:$B/gen:$A"
java -m jdk.compiler/com.sun.tools.javac.Main -cp "$CP" -d "$B/gen" "$B/src/"*.java
for f in tests/*.java; do java -ea -cp "$CP" "$(basename "$f" .java)"; done
java -cp "$SDK/r8.jar" com.android.tools.r8.D8 --min-api 33 --lib "$A" --output "$B" "$B/app.jar" "$B/r.jar" "$K/kotlin-stdlib.jar" "$K/annotations.jar"
(cd "$B" && zip -q res.apk classes.dex)
"$S/zipalign" -f 4 "$B/res.apk" "$B/aligned.apk"
APK="$B/aligned.apk"
if [[ $mode == diagnostics ]]; then
    APK="$B/${ART##*/}.apk"
    "$S/apksigner" sign --ks "$KEYS/key.p12" --ks-pass "file:$KEYS/pass" --out "$APK" "$B/aligned.apk"
    "$S/apksigner" verify --print-certs "$APK" | grep -F 'certificate SHA-256 digest: 41dc84b06bc03da4a63f815436d7ba650136c350150c7e0e5eba3ec68bfc3e22'
    python3 - "$S/aapt2" "$APK" "$D/res/values/relay_local.xml" <<'PY'
import re, subprocess, sys, xml.etree.ElementTree as ET
tool, apk, local = sys.argv[1:]
origin = ET.parse(local).find("./string[@name='ringping_origin']").text
resources = subprocess.check_output([tool,'dump','resources',apk],text=True)
if not origin.startswith("https://") or re.findall(r'string/ringping_origin\s+\(\) "([^"]+)"',resources)!=[origin]:
    sys.exit('Relay configuration mismatch')
PY
fi
"$S/zipalign" -c 4 "$APK"
info=$("$S/aapt" dump badging "$APK")
grep -F "package: name='$id' versionCode='$CODE' versionName='$VERSION'" <<< "$info"
grep -Fx "application-label:'RingSyncLink'" <<< "$info"
grep -F "launchable-activity: name='$pkg.MainActivity'  label='RingSyncLink'" <<< "$info"
if [[ $mode == diagnostics ]]; then
    (cd "$B" && zip -q out.zip "${ART##*/}.apk" && unzip -t out.zip)
    cp "$APK" "$ART.apk"
    cp "$B/out.zip" "$ART.zip"
fi
