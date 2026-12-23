#!/usr/bin/env bash
# Costruisce l'APK di PROVA sul computer, senza GitHub Actions.
# Pacchetto separato (.collaudo): si installa accanto alla GE360 vera e non tocca i suoi dati.
set -euo pipefail
cd "$(dirname "$0")/.."

OUT="$HOME/GE360-Jarvis-prova.apk"
LOG="$HOME/ge360-build.log"
TOOLS="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"

for need in java curl unzip; do
  command -v "$need" >/dev/null || { echo "Manca $need. Esegui: sudo apt install -y openjdk-21-jdk-headless curl unzip"; exit 1; }
done
command -v javac >/dev/null || { echo "Serve il JDK, non solo Java. Esegui: sudo apt install -y openjdk-21-jdk-headless"; exit 1; }

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
MANAGER="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
if [ ! -d "$ANDROID_HOME/platforms/android-35" ] || [ ! -d "$ANDROID_HOME/licenses" ]; then
  if [ ! -x "$MANAGER" ]; then
    echo "Scarico gli strumenti Android di Google in $ANDROID_HOME"
    tmp="$(mktemp -d)"
    curl -fL "$TOOLS" -o "$tmp/tools.zip"
    unzip -q "$tmp/tools.zip" -d "$tmp"
    mkdir -p "$ANDROID_HOME/cmdline-tools"
    mv "$tmp/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
    rm -rf "$tmp"
  fi
  echo "Google chiede di accettare le licenze: leggi e rispondi y"
  "$MANAGER" --licenses
  "$MANAGER" "platform-tools" "platforms;android-35" "build-tools;34.0.0"
fi

echo "Costruisco. La prima volta scarica le librerie e ci mette di più."
if ! ./gradlew :app:assembleDebug -Pge360Collaudo=true --console=plain 2>&1 | tee "$LOG"; then
  echo
  echo "NON RIUSCITO. Manda queste righe a Claude o Codex (tutto è in $LOG):"
  grep -E "^e: |error:|ERROR|What went wrong|Caused by" -A2 "$LOG" | head -40 || true
  exit 1
fi

cp app/build/outputs/apk/debug/app-debug.apk "$OUT"
echo
echo "PRONTO: $OUT"
