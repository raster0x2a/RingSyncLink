#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
K="${RSL_SDK:-$(cd .. && pwd)/sdk}/kotlin"
B=$(mktemp -d)
trap 'rm -rf "$B"' EXIT
D=app/src/main/java/io/github/raster0x2a/ringsynclink
java -cp "$K/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-reflect -no-stdlib -jvm-target 1.8 -classpath "$K/kotlin-stdlib.jar" -d "$B/simulation.jar" "$D"/{Portable,PortableStorage,AlarmRule,Countdown,ConnectionHistory,ConnectionJournal,RingTimer}.kt tests/simulation/*.kt
java -cp "$B/simulation.jar:$K/kotlin-stdlib.jar" io.github.raster0x2a.ringsynclink.SimulationKt
