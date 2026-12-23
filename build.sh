#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
idea="${IDEA_HOME:-/Applications/IntelliJ IDEA.app/Contents}"
export IDEA_HOME="$idea"
cp="$(printf '%s:' "$idea"/lib/*.jar "$idea"/plugins/java/lib/*.jar "$idea"/plugins/java/lib/modules/*.jar)"
mkdir -p build dist
out="$(mktemp -d "$PWD/build/package.XXXXXX")"
mkdir -p "$out/callflow-idea/lib"
"$idea/plugins/Kotlin/kotlinc/bin/kotlinc" src/main/kotlin -jvm-target 21 -classpath "${cp%:}" -d "$out/classes"
jar cf "$out/callflow-idea/lib/callflow-idea.jar" -C "$out/classes" . -C src/main/resources .
(cd "$out" && zip -qr plugin.zip callflow-idea)
mv "$out/plugin.zip" dist/callflow-idea-0.5.0.zip
echo "$PWD/dist/callflow-idea-0.5.0.zip"
if [[ ${1:-} == test ]]; then
  src/test/run.sh "$out" "${cp%:}"
fi
