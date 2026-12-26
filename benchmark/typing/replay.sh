#!/bin/sh
# Run in the Android project on the build host. The debug APK is already installed.
set -eu
: "${ANDROID_HOME:?}" "${JAVA_HOME:?}" "${T:?scratch directory}" "${ANDROID_SERIAL:?}"
cd "$(dirname "$0")/../.."
lib="$ANDROID_HOME/platforms/android-36/android.jar"
bt="$ANDROID_HOME/build-tools/36.0.0"
work="$T/replay"; dev=/data/local/tmp/hex4
mkdir -p "$work/classes"
./gradlew -q -I benchmark/typing/gate-classpath.gradle :app:typingGateClasspath -x prepareSpeechModel "-PgateClasspath=$work/classpath"
"$JAVA_HOME/bin/javac" --release 8 -cp "$(cat "$work/classpath")" -d "$work/classes" benchmark/typing/Replay.java benchmark/typing/ReplayGeometry.java
"$JAVA_HOME/bin/jar" cf "$work/replay-classes.jar" -C "$work/classes" .
"$bt/d8" --min-api 31 --lib "$lib" --output "$work/replay-dex.jar" "$work/replay-classes.jar"
adb shell mkdir -p "$dev"
adb push "$work/replay-dex.jar" "$dev/replay.jar" >/dev/null
adb shell chmod 444 "$dev/replay.jar"
apk=$(adb shell pm path com.hex.droid | tr -d '\r' | sed 's/^package://')
adb push app/src/main/assets/typing/never-suggest.tsv "$dev/never-suggest.tsv" >/dev/null
mkdir -p "$T/outputs"
for lang in en es de nb fr it pt; do
    [ -f "$T/bench/$lang.jsonl" ] || continue
    adb push "app/src/main/assets/typing/$lang.hextm" "$dev/$lang.hextm" >/dev/null
    for side in capitals valid; do
        adb shell rm -f "$dev/$lang.$side"
        [ ! -f "app/src/main/assets/typing/$lang.$side" ] || adb push "app/src/main/assets/typing/$lang.$side" "$dev/$lang.$side" >/dev/null
    done
    adb push "$T/bench/$lang.jsonl" "$dev/$lang.jsonl" >/dev/null
    adb shell "CLASSPATH=$dev/replay.jar:$apk app_process /system/bin local.hex.bench.Replay $dev/$lang.hextm $dev/$lang.jsonl $lang $dev/$lang.out"
    adb pull "$dev/$lang.out" "$T/outputs/$lang.tsv" >/dev/null
done
