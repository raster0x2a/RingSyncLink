#!/usr/bin/env bash
# Reuse Gradle's Kotlin output to run the standalone JVM assertions in CI.
set -euo pipefail
cd "$(dirname "$0")/.."
classes=app/build/tmp/kotlin-classes/debug
test -d "$classes"
android="${ANDROID_HOME:?}/platforms/android-35/android.jar"
stdlib=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib" -name 'kotlin-stdlib-[0-9]*.jar' ! -name '*sources*' ! -name '*javadoc*' | sort -V | tail -1)
test -s "$stdlib"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cp="$classes:$stdlib:$android:$tmp"
javac -cp "$cp" -d "$tmp" tests/*.java
for source in tests/*.java; do java -ea -cp "$cp" "$(basename "$source" .java)"; done
