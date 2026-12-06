#!/bin/sh
# Starts chillfin for the PC from build/stage (created by `tools/gradle-gedrosselt.sh stage` in
# desktop/). Needs a full Java 21 runtime (not the "headless" one) and libmpv
# (Ubuntu/Mint: `sudo apt install libmpv2`).
# Java: $CHILLFIN_JAVA, else $JAVA_HOME/bin/java, else java from PATH. Extra JVM options:
# $CHILLFIN_JAVA_OPTS. Options of the app: chillfin-desktop.sh --help
here=$(cd "$(dirname "$0")" && pwd)
java=${CHILLFIN_JAVA:-${JAVA_HOME:+$JAVA_HOME/bin/java}}
exec "${java:-java}" -Xmx768m $CHILLFIN_JAVA_OPTS -cp "$here/lib/*" app.chillfin.desktop.MainKt "$@"
