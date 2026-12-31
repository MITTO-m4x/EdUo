#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
GSON_JAR="${GSON_JAR:-$(find "$HOME/.gradle/caches/modules-2/files-2.1/com.google.code.gson/gson/2.10.1" -name '*.jar' -print -quit)}"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-34/android.jar}"
[ -r "$ANDROID_JAR" ] || { echo "Android SDK platform34 missing. Set ANDROID_JAR." >&2; exit 1; }
[ -r "$GSON_JAR" ] || { echo "Gson2.10.1 missing. Set GSON_JAR." >&2; exit 1; }
mkdir -p build/tests
find app/src/main/java tests -name '*.java' | sort > build/tests/sources.txt
javac --release 8 -encoding UTF-8 -cp "$ANDROID_JAR:$GSON_JAR" -d build/tests @build/tests/sources.txt
for test in tests/*Test.java; do
    [ -f "$test" ] || continue
    java -ea -cp "build/tests:$GSON_JAR:$ANDROID_JAR" "app.madar.phone.$(basename "$test" .java)"
done
