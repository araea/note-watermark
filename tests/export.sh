#!/data/data/com.termux/files/usr/bin/bash
# Desktop JVM checks for exported HTML, the offline index and archive path helpers.
set -euo pipefail
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT="$ROOT/build/export-check"
rm -rf "$OUT" && mkdir -p "$OUT"
javac -encoding UTF-8 -nowarn -d "$OUT" \
  "$ROOT/src/com/jy/notewatermark/ExportHtml.java" \
  "$ROOT/tests/ExportHtmlCheck.java"
java -cp "$OUT" com.jy.notewatermark.ExportHtmlCheck
