#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p rc-diagnostics
apk=app/build/outputs/apk/debug/app-debug.apk
test -s "$apk"
sha256sum "$apk" > rc-diagnostics/tested-apk.sha256
gradle :core:common:connectedDebugAndroidTest --stacktrace
python3 scripts/check_rc_sqlite_reports.py core/common/build/outputs/androidTest-results
# Never target a real device or install over an existing production profile.
serial=$(adb get-serialno)
[[ "$serial" == emulator-* ]] || { echo "Disposable emulator required" >&2; exit 1; }
if adb shell pm path it.edilmilan.ge360 | grep -q '^package:'; then
  echo "Existing app installation: refusing to overwrite" >&2
  exit 1
fi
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
sha256sum -c rc-diagnostics/tested-apk.sha256
