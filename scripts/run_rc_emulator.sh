#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p rc-diagnostics
apk=app/build/outputs/apk/debug/app-debug.apk
test -s "$apk"
# Refuse before Gradle instrumentation as it can target every connected device.
devices=$(adb devices | awk 'NR > 1 && NF { print $1, $2 }')
[[ "$devices" =~ ^emulator-[0-9]+\ device$ ]] || {
  echo "Exactly one online emulator required; disconnect all other devices" >&2
  exit 1
}
serial=$(adb get-serialno)
[[ "$serial" == emulator-* ]] || exit 1
if adb shell pm path it.edilmilan.ge360 | grep -q '^package:'; then
  echo "Existing app installation: refusing to overwrite" >&2
  exit 1
fi
sha256sum "$apk" > rc-diagnostics/tested-apk.sha256
gradle :core:common:connectedDebugAndroidTest --stacktrace
python3 scripts/check_rc_sqlite_reports.py core/common/build/outputs/androidTest-results
adb install "$apk"
adb logcat -c
adb shell am start -W -n it.edilmilan.ge360/.MainActivity | tee rc-diagnostics/startup.txt
grep -Eq '^Status: ok[[:space:]]*$' rc-diagnostics/startup.txt
sleep 8
adb shell pidof it.edilmilan.ge360 | grep -Eq '[0-9]+'
adb logcat -b crash -d > rc-diagnostics/crash-log.txt
if grep -Fq 'Process: it.edilmilan.ge360,' rc-diagnostics/crash-log.txt; then
  echo "GE360 process crashed during smoke test" >&2
  exit 1
fi
python3 scripts/ux_final_smoke.py --serial "$serial"
sha256sum -c rc-diagnostics/tested-apk.sha256
