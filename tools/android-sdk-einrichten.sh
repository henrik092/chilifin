#!/usr/bin/env bash
# Richtet die Android-Bauwerkzeuge für ChiliFin ein (T3 Box, Haupt-PC).
# Braucht: Java 17 oder neuer, curl, unzip. Nichts davon braucht root.
#
#   tools/android-sdk-einrichten.sh              Bauwerkzeuge
#   tools/android-sdk-einrichten.sh --emulator   zusätzlich Emulator, TV- und Handy-Abbild (zusammen rund 14 GB)
#
# Ziel ist $ANDROID_HOME, sonst ~/Android/Sdk. Mehrfaches Ausführen ist unschädlich.
# Mit der Installation nimmt das Werkzeug `android` die Lizenzbedingungen des Android SDK an
# (legt $ANDROID_HOME/licenses an).
set -euo pipefail

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
# Kommandozeilenwerkzeuge 24.0, Name und SHA-1 aus https://dl.google.com/android/repository/repository2-3.xml
ZIP_NAME="commandlinetools-linux-17093898_latest.zip"
ZIP_SHA1="004febf4fc1c08a429c3a8bb9811ce5b48c69652"
ZIP_FASSUNG="24.0"
# Passend zum übernommenen Wholphin-Stand (v1.1.2: AGP 9.5.0, compileSdk 37).
PAKETE=("platforms/android-37.0" "build-tools/36.0.0" "platform-tools")
TV_ABBILD="system-images/android-36/android-tv/x86_64"
AVD_NAME="chillfin-tv"
HANDY_ABBILD="system-images/android-36/google_apis/x86_64"
HANDY_AVD="chillfin-handy"

MIT_EMULATOR=0
case "${1:-}" in
    "") ;;
    --emulator) MIT_EMULATOR=1 ;;
    *) echo "Unbekanntes Argument: $1 (erlaubt: --emulator)" >&2; exit 2 ;;
esac

command -v java >/dev/null || { echo "Java fehlt (Version 17 oder neuer nötig)." >&2; exit 1; }
JAVA_HAUPT="$(java -version 2>&1 | sed -nE '1s/.*version "([0-9]+).*/\1/p')"
if [ -z "$JAVA_HAUPT" ] || [ "$JAVA_HAUPT" -lt 17 ]; then
    echo "Java 17 oder neuer nötig, gefunden: $(java -version 2>&1 | head -1)" >&2
    exit 1
fi

# Die Werkzeuge gehören nach cmdline-tools/latest. Liegt dort schon eine ältere Fassung ohne das
# Werkzeug `android` (von einem anderen Projekt, so auf dem Haupt-PC), bleibt sie unberührt und
# unsere kommt unter ihrer Fassungsnummer daneben.
WERKZEUGE="$SDK/cmdline-tools/latest"
if [ -e "$WERKZEUGE" ] && [ ! -x "$WERKZEUGE/bin/android" ]; then
    echo "$WERKZEUGE ist eine ältere Fassung und bleibt, wie sie ist."
    WERKZEUGE="$SDK/cmdline-tools/$ZIP_FASSUNG"
fi
if [ ! -x "$WERKZEUGE/bin/android" ]; then
    if [ -e "$WERKZEUGE" ]; then
        echo "$WERKZEUGE gibt es schon, aber ohne das Werkzeug 'android'. Bitte ansehen." >&2
        exit 1
    fi
    TMP="$(mktemp -d)"
    trap 'rm -rf "$TMP"' EXIT
    echo "Lade Kommandozeilenwerkzeuge nach $WERKZEUGE ..."
    curl -fsSL -o "$TMP/$ZIP_NAME" "https://dl.google.com/android/repository/$ZIP_NAME"
    echo "$ZIP_SHA1  $TMP/$ZIP_NAME" | sha1sum -c - >/dev/null
    unzip -q "$TMP/$ZIP_NAME" -d "$TMP/unzip"
    mkdir -p "$SDK/cmdline-tools"
    mv "$TMP/unzip/cmdline-tools" "$WERKZEUGE"
fi

ANDROID="$WERKZEUGE/bin/android"
[ "$MIT_EMULATOR" -eq 1 ] && PAKETE+=("emulator" "$TV_ABBILD" "$HANDY_ABBILD")
"$ANDROID" --sdk="$SDK" sdk install "${PAKETE[@]}"

if [ "$MIT_EMULATOR" -eq 1 ] && [ ! -d "$HOME/.android/avd/$AVD_NAME.avd" ]; then
    # `android emulator create` kennt (Stand 24.0) keine TV-Profile, deshalb avdmanager.
    echo no | ANDROID_HOME="$SDK" "$WERKZEUGE/bin/avdmanager" create avd \
        -n "$AVD_NAME" -k "${TV_ABBILD//\//;}" -d tv_1080p
fi
if [ "$MIT_EMULATOR" -eq 1 ] && [ ! -d "$HOME/.android/avd/$HANDY_AVD.avd" ]; then
    echo no | ANDROID_HOME="$SDK" "$WERKZEUGE/bin/avdmanager" create avd \
        -n "$HANDY_AVD" -k "${HANDY_ABBILD//\//;}" -d pixel_7
fi

echo
echo "Fertig. SDK: $SDK"
"$ANDROID" --sdk="$SDK" sdk list
echo "Für Gradle: export ANDROID_HOME=\"$SDK\"  (oder sdk.dir in local.properties)"
