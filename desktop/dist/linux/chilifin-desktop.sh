#!/bin/sh
# Starts chilifin for the PC from build/stage (created by `tools/gradle-gedrosselt.sh stage` in
# desktop/). Needs a full Java 21 runtime (not the "headless" one) and libmpv
# (Ubuntu/Mint: `sudo apt install libmpv2`).
# Java: $CHILIFIN_JAVA, else $JAVA_HOME/bin/java, else java from PATH. Extra JVM options:
# $CHILIFIN_JAVA_OPTS. Options of the app: chilifin-desktop.sh --help
here=$(cd "$(dirname "$0")" && pwd)
java=${CHILIFIN_JAVA:-${JAVA_HOME:+$JAVA_HOME/bin/java}}
exec "${java:-java}" -Xmx768m $CHILIFIN_JAVA_OPTS -cp "$here/lib/chilifin-desktop.jar:$here/lib/*" app.chilifin.desktop.MainKt "$@"
