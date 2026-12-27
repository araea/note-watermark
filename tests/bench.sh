#!/data/data/com.termux/files/usr/bin/bash
# Measurement pass on the installed module: UI inflation, screen height, status resolve,
# picker search and SQLite batching. Prints the raw timings that docs/performance.md quotes.
set -euo pipefail
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT="$ROOT/build/perf-bench"
ANDROID_JAR=/data/data/com.termux/files/home/dev/android/platform/android-35/android.jar
AAPT=/data/data/com.termux/files/home/dev/android/android-sdk-tools/build-tools/aapt
ZIPALIGN=/data/data/com.termux/files/home/dev/android/android-sdk-tools/build-tools/zipalign
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"
cat > "$OUT/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.jy.notewatermark.test">
    <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="34" />
    <application android:label="Note perf bench" />
    <instrumentation android:name=".PerfBench" android:targetPackage="com.jy.notewatermark" />
</manifest>
XML
javac -classpath "$ANDROID_JAR" -source 8 -target 8 -encoding UTF-8 -nowarn -d "$OUT/classes" "$ROOT/tests/PerfBench.java"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
java -cp "$ROOT/libs/r8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib "$ANDROID_JAR" --output "$OUT/dex" @"$OUT/classes.txt"
"$AAPT" package -f -M "$OUT/AndroidManifest.xml" -I /system/framework/framework-res.apk -F "$OUT/unsigned.apk"
(cd "$OUT/dex" && "$AAPT" add "$OUT/unsigned.apk" classes.dex)
"$ZIPALIGN" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
apksigner sign --ks "$ROOT/keystore/note-watermark.keystore" --ks-pass pass:notewm123 --key-pass pass:notewm123 --out "$OUT/PerfBench.apk" "$OUT/aligned.apk"
trap 'su -c "pm uninstall com.jy.notewatermark.test >/dev/null 2>&1 || true"' EXIT
su -c "cp '$OUT/PerfBench.apk' /data/local/tmp/notewm-bench.apk && pm install -r /data/local/tmp/notewm-bench.apk >/dev/null; rm -f /data/local/tmp/notewm-bench.apk"
su -c 'timeout 180 am instrument -w com.jy.notewatermark.test/.PerfBench' 2>&1 | grep -vE '^INSTRUMENTATION_CODE|^$'
