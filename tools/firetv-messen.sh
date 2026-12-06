#!/usr/bin/env bash
# Misst, wie flüssig eine App beim Scrollen durch eine Reihe zeichnet.
# Verfahren wie im Moonfin-Test (Homelab-Repo prox-controll, services/jellyfin/README.md):
# 20-mal „Rechts“, Bildabstände aus `dumpsys SurfaceFlinger --latency`.
#
#   tools/firetv-messen.sh <paket> [gerät] [anzahl]
#   tools/firetv-messen.sh com.github.damontecres.wholphin        # Wholphin auf dem Stick
#   tools/firetv-messen.sh app.chillfin                           # chillfin auf dem Stick
#   tools/firetv-messen.sh app.chillfin.debug emulator-5584       # nur zum Testen des Skripts
#
# Vorher von Hand: App öffnen, auf der Startseite den Fokus an den Anfang einer langen Reihe
# setzen. Das Skript startet nichts und navigiert nicht. Es drückt nur „Rechts“ und am Ende
# gleich oft „Links“. Es bricht ab, wenn die App nicht im Vordergrund ist oder etwas abgespielt
# wird, damit es nie in eine laufende Wiedergabe hineindrückt.
# Regeln für den Stick stehen in AGENTS.md (nicht messen, während Henrik schaut).
set -euo pipefail

PAKET="${1:?Paket fehlt, z. B. app.chillfin}"
GERAET="${2:-192.168.178.240:5555}"
ANZAHL="${3:-20}"
ADB=(adb -s "$GERAET")

"${ADB[@]}" get-state >/dev/null 2>&1 || { echo "Gerät $GERAET nicht erreichbar (adb connect?)." >&2; exit 1; }

VORN="$("${ADB[@]}" shell dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity' || true)"
case "$VORN" in
    *" $PAKET/"*) ;;
    *) echo "Im Vordergrund ist nicht $PAKET, sondern: ${VORN:-unbekannt}" >&2; exit 1 ;;
esac
# Läuft eine Wiedergabe? Zwei unabhängige Zeichen, eines genügt zum Abbruch:
# 1. eine Mediensitzung spielt oder puffert (Android 11: „state=3“, neuer: „state=PLAYING(3)“),
# 2. eine App gibt gerade Ton aus.
SPIELT=""
if "${ADB[@]}" shell dumpsys media_session | grep -qE 'state=PlaybackState \{state=([A-Z_]+\()?(3|6)[,)]'; then
    SPIELT="Mediensitzung spielt"
elif "${ADB[@]}" shell dumpsys audio | grep -q 'AudioPlaybackConfiguration.*state:started'; then
    SPIELT="Tonausgabe läuft"
fi
if [ -n "$SPIELT" ]; then
    echo "Auf dem Gerät läuft gerade eine Wiedergabe ($SPIELT). Abbruch." >&2
    exit 1
fi

# Fenster-Ebene der App: die Zeile, deren Name genau <paket>/<activity>#<zahl> ist, also ohne
# Vorsatz wie „SurfaceView - “ oder „ActivityRecord{…“. Android 11 (Fire TV) nennt den Namen
# allein, neuere Fassungen (Emulator) als „RequestedLayerState{<name> parentId=…}“.
EBENE="$("${ADB[@]}" shell dumpsys SurfaceFlinger --list | tr -d '\r' \
    | sed -E 's/^RequestedLayerState\{//; s/ parentId=.*$//; s/\}$//' \
    | grep -E "^${PAKET//./\\.}/[^ ]+#[0-9]+$" | head -1 || true)"
[ -n "$EBENE" ] || { echo "Keine Fenster-Ebene für $PAKET gefunden." >&2; exit 1; }

ROH="$(mktemp)"
trap 'rm -f "$ROH"' EXIT

lesen() { "${ADB[@]}" shell "dumpsys SurfaceFlinger --latency '$EBENE'" | tr -d '\r' | tail -n +2 >> "$ROH"; }
warte() { python3 -c 'import sys, time; time.sleep(float(sys.argv[1]))' "$1"; }

"${ADB[@]}" shell "dumpsys SurfaceFlinger --latency-clear '$EBENE'"
for _ in $(seq "$ANZAHL"); do
    "${ADB[@]}" shell input keyevent DPAD_RIGHT
    warte 0.5
    lesen    # der Puffer fasst nur 127 Bilder, deshalb nach jedem Druck lesen
done
warte 1
lesen
for _ in $(seq "$ANZAHL"); do "${ADB[@]}" shell input keyevent DPAD_LEFT; done

echo "Paket: $PAKET   Gerät: $GERAET   Ebene: $EBENE   Tastendrücke: $ANZAHL"
python3 -I - "$ROH" <<'EOF'
import statistics
import sys

zeiten = set()
for zeile in open(sys.argv[1], encoding="utf-8", errors="replace"):
    teile = zeile.split()
    # Spalte 2 = Zeitpunkt, zu dem das Bild wirklich gezeigt wurde (Nanosekunden)
    if len(teile) == 3 and teile[1] != "0" and int(teile[1]) < 2**62:
        zeiten.add(int(teile[1]))
zeiten = sorted(zeiten)
abstaende = [(b - a) / 1e6 for a, b in zip(zeiten, zeiten[1:])]
aktiv = sorted(x for x in abstaende if x < 200)   # Pausen zwischen den Tastendrücken zählen nicht
print(f"Bilder: {len(zeiten)}, Abstände in Bewegung: {len(aktiv)}")
if not aktiv:
    sys.exit("Keine Bilder gemessen. Hat sich die Reihe bewegt?")
p90 = aktiv[int(0.9 * (len(aktiv) - 1))]
print(f"Bildabstand Median {statistics.median(aktiv):.1f} ms, 90 % {p90:.1f} ms")
print(f"Bilder über 25 ms: {100 * sum(x > 25 for x in aktiv) // len(aktiv)} %, über 50 ms: {sum(x > 50 for x in aktiv)}")
EOF
