#!/usr/bin/env bash
# Misst, wie flüssig eine App beim Scrollen durch eine Reihe zeichnet.
# Verfahren wie im Moonfin-Test (Homelab-Repo prox-controll, services/jellyfin/README.md):
# 20-mal „Rechts“, Bildabstände aus `dumpsys SurfaceFlinger --latency`.
#
#   tools/firetv-messen.sh <paket> [gerät] [anzahl]
#   tools/firetv-messen.sh com.github.damontecres.wholphin        # Wholphin auf dem Stick
#   tools/firetv-messen.sh app.chillfin                           # chillfin auf dem Stick
#   tools/firetv-messen.sh app.chillfin emulator-5584             # nur zum Testen des Skripts
#
# Vorher von Hand: App öffnen, auf der Startseite den Fokus an den Anfang einer langen Reihe
# setzen. Das Skript startet nichts und navigiert nicht. Es drückt nur „Rechts“ und am Ende
# gleich oft „Links“.
#
# Vor JEDEM Tastendruck prüft es, ob es drücken darf, und hört sonst sofort auf:
#   - das Gerät ist wach (es weckt den Stick nie auf, sonst ginge womöglich der Fernseher an),
#   - die gemessene App ist im Vordergrund,
#   - nichts wird abgespielt, und in der gemessenen App ist kein Player offen, auch kein
#     pausierter („Rechts“ hieße dort Vorspulen).
# Lässt sich etwas davon nicht sicher lesen, gilt das als „nicht drücken“.
# Regeln für den Stick stehen in AGENTS.md (nicht messen, während Henrik schaut).
set -euo pipefail

PAKET="${1:?Paket fehlt, z. B. app.chillfin}"
GERAET="${2:-192.168.178.240:5555}"
ANZAHL="${3:-20}"
ADB=(adb -s "$GERAET")

"${ADB[@]}" get-state >/dev/null 2>&1 || { echo "Gerät $GERAET nicht erreichbar (adb connect?)." >&2; exit 1; }

# Gibt einen Grund aus, wenn jetzt keine Taste gedrückt werden darf. Sonst nichts.
# Alles wird erst eingesammelt und dann ausgewertet: „adb … | grep -q“ bräche mit pipefail
# fälschlich ab. Ein leerer oder unlesbarer Abzug zählt als Hindernis.
hindernis() {
    local wach vorn sitzungen grund ton

    wach="$("${ADB[@]}" shell dumpsys power 2>/dev/null | tr -d '\r' | sed -n 's/.*mWakefulness=//p' | head -1 || true)"
    if [ "$wach" != "Awake" ]; then
        echo "Das Gerät ist nicht wach (mWakefulness=${wach:-unbekannt})."
        return
    fi

    # Android 11 (Fire TV) schreibt „ResumedActivity: …“, neuere Fassungen „topResumedActivity=…“.
    vorn="$("${ADB[@]}" shell dumpsys activity activities 2>/dev/null | tr -d '\r' | grep -m1 -E 'topResumedActivity=|ResumedActivity: ' || true)"
    case "$vorn" in
        *" $PAKET/"*) ;;
        *) echo "Im Vordergrund ist nicht $PAKET, sondern: ${vorn:-unbekannt}"; return ;;
    esac

    # Mediensitzungen. Zustände: 0 keine, 1 gestoppt, 2 pausiert, 3 spielt, 6 puffert, 7 Fehler.
    # Android 11 schreibt „state=3“, neuere Fassungen „state=PLAYING(3)“.
    # - Gemessene App: jede Sitzung außer 0, 1, 7 heißt, dass ein Player offen ist.
    # - Andere Apps: nur was wirklich läuft (6, oder 3 mit Tempo über 0). Eine liegen gebliebene
    #   Sitzung mit „state=3, speed=0.0“ (YouTube auf dem Stick nach dem Ausschalten) zählt nicht.
    sitzungen="$("${ADB[@]}" shell dumpsys media_session 2>/dev/null | tr -d '\r' || true)"
    if ! grep -q 'MEDIA SESSION SERVICE' <<<"$sitzungen"; then
        echo "Die Mediensitzungen ließen sich nicht lesen."
        return
    fi
    grund="$(awk -v paket="$PAKET" '
        /^ *package=/ { p = $0; sub(/^ *package=/, "", p) }
        /state=PlaybackState [{]state=/ {
            z = $0; sub(/.*[{]state=/, "", z); sub(/^[A-Z_]+[(]/, "", z); n = z + 0
            if (p == paket) {
                if (n != 0 && n != 1 && n != 7) g = "In " p " ist ein Player offen (Zustand " n ")."
            } else if (n == 6 || (n == 3 && $0 !~ /speed=0[.]0[,}]/)) {
                g = p " spielt gerade etwas ab (Zustand " n ")."
            }
        }
        END { if (g != "") print g }' <<<"$sitzungen")"
    if [ -n "$grund" ]; then
        echo "$grund"
        return
    fi

    ton="$("${ADB[@]}" shell dumpsys audio 2>/dev/null | tr -d '\r' || true)"
    if ! grep -q 'PlaybackActivityMonitor' <<<"$ton"; then
        echo "Die Tonausgabe ließ sich nicht lesen."
        return
    fi
    if grep -q 'AudioPlaybackConfiguration.*state:started' <<<"$ton"; then
        echo "Eine App gibt gerade Ton aus."
    fi
}

# Drückt eine Taste, aber nur, wenn gerade nichts dagegen spricht.
GEDRUECKT=0
druecken() {
    local grund
    grund="$(hindernis)"
    if [ -n "$grund" ]; then
        echo "Abbruch nach $GEDRUECKT Tastendrücken: $grund" >&2
        exit 1
    fi
    "${ADB[@]}" shell input keyevent "$1"
    GEDRUECKT=$((GEDRUECKT + 1))
}

GRUND="$(hindernis)"
[ -z "$GRUND" ] || { echo "$GRUND Abbruch, keine Taste gedrückt." >&2; exit 1; }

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
    druecken DPAD_RIGHT
    warte 0.5
    lesen    # der Puffer fasst nur 127 Bilder, deshalb nach jedem Druck lesen
done
warte 1
lesen
for _ in $(seq "$ANZAHL"); do druecken DPAD_LEFT; done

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
