#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
apk=app/build/outputs/apk/debug/app-debug.apk
test -s "$apk"
: "${ANDROID_HOME:?Android SDK is required}"
# Select one installed version with both required executables.
bt=""
while IFS= read -r dir; do
  if [[ -x "$dir/aapt" && -x "$dir/apksigner" ]]; then bt="$dir"; break; fi
done < <(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -Vr)
test -n "$bt"
unzip -t "$apk" >/dev/null
entries=$(unzip -Z1 "$apk")
grep -Fxq 'AndroidManifest.xml' <<< "$entries"
grep -Fxq 'classes.dex' <<< "$entries"
badging=$("$bt/aapt" dump badging "$apk")
code=$(sed -nE 's/^[[:space:]]*versionCode = ([0-9]+)[[:space:]]*$/\1/p' app/build.gradle.kts)
version=$(sed -nE 's/^[[:space:]]*versionName = "([^"]+)"[[:space:]]*$/\1/p' app/build.gradle.kts)
test -n "$code"; test -n "$version"
package=it.edilmilan.ge360
if [[ "${GE360_COLLAUDO:-false}" == true ]]; then package+=.collaudo; version+=-collaudo; fi
grep -Fq "package: name='$package' versionCode='$code' versionName='$version'" <<< "$badging"
grep -Fq "launchable-activity: name='it.edilmilan.ge360.MainActivity'" <<< "$badging"
grep -Fxq 'application-debuggable' <<< "$badging"
"$bt/apksigner" verify --verbose --print-certs "$apk"
sha256sum "$apk"
