#!/usr/bin/env bash
# Startet Gradle so, dass der Bau die T3 Box nicht ausbremst. Dort arbeiten mehrere Agents
# gleichzeitig; ein ungedrosselter Android-Bau hat die Box schon einmal lahmgelegt
# (Homelab-Repo prox-controll, services/t3-box/README.md → „Android-Nightly-Build“).
#
#   tools/gradle-gedrosselt.sh :app:assembleDefaultDebug
#
# Aufruf aus dem Ordner, in dem `gradlew` liegt. Alle Argumente gehen an Gradle.
# Grenzen: CPU nur, wenn sonst niemand sie braucht; höchstens 9 GB RAM und 1 GB Swap;
# 4 Gradle-Worker; kein Daemon, damit nach dem Bau kein Speicher belegt bleibt.
# Immer nur ein Bau je Rechner: Ein zweiter Aufruf (auch aus einem anderen Worktree) wartet,
# bis der erste fertig ist. Zwei Bauten zugleich dürften sonst zusammen 18 GB belegen.
# Ohne systemd (z. B. Windows, Container) läuft der Bau nur mit niedriger Priorität.
set -euo pipefail

[ -x ./gradlew ] || { echo "Hier liegt kein gradlew: $PWD" >&2; exit 1; }
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"

GRADLE=(./gradlew --no-daemon --console=plain --max-workers=4 "$@")
LEISE=(nice -n 19)
command -v ionice >/dev/null && LEISE+=(ionice -c 3)

EINZELN=()
if command -v flock >/dev/null; then
    SPERRE="${XDG_RUNTIME_DIR:-/tmp}/chillfin-gradle.lock"
    flock -n "$SPERRE" true || echo "Ein anderer ChiliFin-Bau läuft. Warte, bis er fertig ist ..." >&2
    # -o: Nur flock selbst hält die Sperre, nicht ein Prozess, den Gradle zurücklässt.
    EINZELN=(flock -o "$SPERRE")
fi

if command -v systemd-run >/dev/null && systemctl --user show-environment >/dev/null 2>&1; then
    exec "${EINZELN[@]}" systemd-run --user --scope --quiet --unit="chillfin-gradle-$$" \
        -p CPUWeight=idle -p MemoryHigh=8G -p MemoryMax=9G -p MemorySwapMax=1G \
        "${LEISE[@]}" "${GRADLE[@]}"
fi

echo "Hinweis: systemd-run fehlt, der Bau läuft ohne Speichergrenze." >&2
exec "${EINZELN[@]}" "${LEISE[@]}" "${GRADLE[@]}"
