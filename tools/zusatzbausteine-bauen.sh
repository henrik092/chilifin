#!/usr/bin/env bash
# Baut die nativen Zusatzbausteine aus den Quellen von wholphin-extensions (GPL-2.0):
# ffmpeg- und AV1-Decoder für Media3 und libmpv. Die drei AAR-Dateien landen in app/libs/,
# dort nimmt sie der chillfin-Bau von selbst. Hintergrund und Voraussetzungen:
# docs/wholphin-grundlage.md → „Native Zusatzbausteine“.
#
#   tools/zusatzbausteine-bauen.sh            # bauen (oder aus der Ablage holen, wenn schon gebaut)
#   tools/zusatzbausteine-bauen.sh --neu      # auch dann neu bauen, wenn die Ablage gefüllt ist
#
# Fassung:                     gradle/libs.versions.toml → wholphin-extensions
# Quellen und Zwischenstände:  ~/.cache/chillfin/wholphin-extensions-<fassung>   (löschbar, 4,5 GB)
# Fertige AARs:                ~/.local/share/chillfin/zusatzbausteine/<fassung>/ (aufheben)
#
# Läuft gedrosselt und unter derselben Sperre wie tools/gradle-gedrosselt.sh: nur ein Bau je
# Rechner. Ein voller Lauf dauert auf der T3 Box rund 16 Minuten.
set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
FASSUNG="$(sed -n 's/^wholphin-extensions = "\(.*\)"/\1/p' "$REPO/gradle/libs.versions.toml")"
[ -n "$FASSUNG" ] || { echo "Fassung von wholphin-extensions nicht gefunden." >&2; exit 1; }

# Der Commit, auf den der Tag der Fassung zeigt. Ein Tag lässt sich verschieben, ein Commit nicht.
# Für eine neue Fassung: Commit auf GitHub nachsehen, Änderungen durchsehen, hier eintragen.
case "$FASSUNG" in
    0.2.4) COMMIT=cbb4af14c8e61845440ef2281096fc05e8976027 ;;
    *) echo "Für wholphin-extensions $FASSUNG ist hier noch kein geprüfter Commit eingetragen." >&2; exit 1 ;;
esac

QUELLE="${XDG_CACHE_HOME:-$HOME/.cache}/chillfin/wholphin-extensions-$FASSUNG"
ABLAGE="${XDG_DATA_HOME:-$HOME/.local/share}/chillfin/zusatzbausteine/$FASSUNG"
DATEIEN=(lib-decoder-ffmpeg-release.aar lib-decoder-av1-release.aar wholphin-mpv-release.aar)
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"

# Die Ablage gilt nur als fertig, wenn die Prüfsummen-Datei da ist und stimmt. Sie entsteht
# zuletzt, ein abgebrochener Lauf hinterlässt also nie eine scheinbar fertige Ablage.
ablage_fertig() {
    [ -f "$ABLAGE/SHA256SUMS" ] && (cd "$ABLAGE" && sha256sum --check --status SHA256SUMS)
}

einspielen() {
    ablage_fertig || { echo "Die Ablage $ABLAGE ist unvollständig oder beschädigt." >&2; exit 1; }
    mkdir -p "$REPO/app/libs"
    for d in "${DATEIEN[@]}"; do
        cp -f "$ABLAGE/$d" "$REPO/app/libs/$d.neu"
        mv -f "$REPO/app/libs/$d.neu" "$REPO/app/libs/$d"
    done
    (cd "$REPO/app/libs" && sha256sum --check --status "$ABLAGE/SHA256SUMS")
    echo "Zusatzbausteine $FASSUNG liegen in app/libs/:"
    cat "$ABLAGE/SHA256SUMS"
}

if ablage_fertig && [ "${1:-}" != "--neu" ]; then
    einspielen
    exit 0
fi

# Ab hier wird gebaut. Erst in die gedrosselte Umgebung wechseln.
if [ -z "${CHILLFIN_GEDROSSELT:-}" ]; then
    for werkzeug in git wget meson ninja nasm autoconf libtoolize pkg-config make python3 sha256sum; do
        command -v "$werkzeug" >/dev/null || { echo "Es fehlt: $werkzeug (siehe docs/entwicklung.md)." >&2; exit 1; }
    done
    export CHILLFIN_GEDROSSELT=1
    LEISE=(nice -n 19)
    command -v ionice >/dev/null && LEISE+=(ionice -c 3)
    EINZELN=()
    if command -v flock >/dev/null; then
        SPERRE="${XDG_RUNTIME_DIR:-/tmp}/chillfin-gradle.lock"
        flock -n "$SPERRE" true || echo "Ein anderer chillfin-Bau läuft. Warte, bis er fertig ist ..." >&2
        EINZELN=(flock -o "$SPERRE")
    fi
    if command -v systemd-run >/dev/null && systemctl --user show-environment >/dev/null 2>&1; then
        exec "${EINZELN[@]}" systemd-run --user --scope --quiet --unit="chillfin-zusatz-$$" \
            -p CPUWeight=idle -p MemoryHigh=8G -p MemoryMax=9G -p MemorySwapMax=1G \
            "${LEISE[@]}" "$0" "$@"
    fi
    echo "Hinweis: systemd-run fehlt, der Bau läuft ohne Speichergrenze." >&2
    exec "${EINZELN[@]}" "${LEISE[@]}" "$0" "$@"
fi

# Höchstens 4 Aufgaben gleichzeitig, kein Gradle-Daemon, der danach liegen bleibt.
export cores=4
export MAKEFLAGS="-j4"
export GRADLE_OPTS="-Dorg.gradle.daemon=false -Dorg.gradle.workers.max=4"

# Erst in einen Nebenordner klonen: Ein abgebrochener Klon bleibt so nie als „vorhanden“ liegen.
if [ ! -d "$QUELLE/.git" ]; then
    mkdir -p "$(dirname "$QUELLE")"
    rm -rf "$QUELLE.unfertig"
    git clone --depth 1 --branch "v$FASSUNG" https://github.com/damontecres/wholphin-extensions.git "$QUELLE.unfertig"
    rm -rf "$QUELLE"
    mv "$QUELLE.unfertig" "$QUELLE"
fi
IST="$(git -C "$QUELLE" rev-parse HEAD)"
[ "$IST" = "$COMMIT" ] || { echo "Die Quellen stehen auf $IST, erwartet ist $COMMIT. Abbruch." >&2; exit 1; }

NDK_FASSUNG="$(sed -n 's/.*ndkVersion = "\(.*\)".*/\1/p' "$QUELLE/wholphin-mpv/build.gradle.kts")"
[ -n "$NDK_FASSUNG" ] || { echo "NDK-Fassung in wholphin-mpv/build.gradle.kts nicht gefunden." >&2; exit 1; }
NDK="$ANDROID_HOME/ndk/$NDK_FASSUNG"
WERKZEUGE="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
[ -d "$WERKZEUGE" ] || { echo "NDK $NDK_FASSUNG fehlt: sdkmanager --install 'ndk;$NDK_FASSUNG'" >&2; exit 1; }

# Alte Ergebnisse weg, damit am Ende nur liegt, was dieser Lauf gebaut hat.
rm -f "$QUELLE/wholphin-media3/libs/"*.aar "$QUELLE/wholphin-mpv/build/outputs/aar/"*.aar

echo "== 1/4 Media3-Decoder (ffmpeg, AV1) =="
(cd "$QUELLE" && ./wholphin-media3/build_decoders.sh "$NDK")

echo "== 2/4 Quellen für libmpv =="
(cd "$QUELLE/wholphin-mpv/src/native" && ./get_dependencies.sh)

echo "== 3/4 libmpv: Fire TV (armv7l), Handy (arm64), Emulator (x86_64) =="
for arch in armv7l arm64 x86_64; do
    (cd "$QUELLE/wholphin-mpv/src/native" && PATH="$PATH:$WERKZEUGE" ./buildall.sh --arch "$arch" mpv)
done

echo "== 4/4 AAR für libmpv =="
(cd "$QUELLE" && ./gradlew --console=plain :wholphin-mpv:assembleRelease)

# In einen Nebenordner legen, Prüfsummen schreiben, dann in einem Zug an den Platz schieben.
rm -rf "$ABLAGE.unfertig"
mkdir -p "$ABLAGE.unfertig"
cp "$QUELLE/wholphin-media3/libs/lib-decoder-ffmpeg-release.aar" "$ABLAGE.unfertig/"
cp "$QUELLE/wholphin-media3/libs/lib-decoder-av1-release.aar" "$ABLAGE.unfertig/"
cp "$QUELLE/wholphin-mpv/build/outputs/aar/wholphin-mpv-release.aar" "$ABLAGE.unfertig/"
(cd "$ABLAGE.unfertig" && sha256sum "${DATEIEN[@]}" > SHA256SUMS)
rm -rf "$ABLAGE"
mv "$ABLAGE.unfertig" "$ABLAGE"
einspielen
