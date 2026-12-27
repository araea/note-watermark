#!/data/data/com.termux/files/usr/bin/bash
# Desktop JVM checks for the picker's folder tree, search scope and O(1) counters.
set -euo pipefail
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT="$ROOT/build/picker-check"
rm -rf "$OUT" && mkdir -p "$OUT"
javac -encoding UTF-8 -nowarn -d "$OUT" \
  "$ROOT/src/com/jy/notewatermark/PickerIndex.java" \
  "$ROOT/src/com/jy/notewatermark/PickerTree.java" \
  "$ROOT/src/com/jy/notewatermark/PickerSelection.java" \
  "$ROOT/tests/PickerTreeCheck.java"
java -cp "$OUT" com.jy.notewatermark.PickerTreeCheck
