#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-34/android.jar}"
GSON_JAR="${GSON_JAR:-}"
if [ -z "$GSON_JAR" ]; then
    GSON_JAR=$(find "$HOME/.gradle/caches/modules-2/files-2.1/com.google.code.gson/gson/2.10.1" -name '*.jar' -print -quit 2>/dev/null || true)
fi
if [ -z "$GSON_JAR" ] || [ ! -r "$GSON_JAR" ]; then
    echo 'Set GSON_JAR to gson-2.10.1.jar (or build :app:assembleDebug with Gradle).' >&2; exit 1
fi
[ -r "$ANDROID_JAR" ] || { echo 'Android SDK platform 34 missing. Set ANDROID_JAR.' >&2; exit 1; }
for tool in javac jar aapt2 d8 zip zipalign apksigner keytool; do
    command -v "$tool" >/dev/null || { echo "Missing build tool: $tool" >&2; exit 1; }
done
OUT="$PWD/build/local"
rm -rf "$OUT"
mkdir -p "$OUT"/{gen,classes,dex} .signing
sed 's/<manifest xmlns:/<manifest package="app.madar.phone" xmlns:/' app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
aapt2 compile --dir app/src/main/res -o "$OUT/resources.zip"
aapt2 link -I "$ANDROID_JAR" --manifest "$OUT/AndroidManifest.xml" \
    --java "$OUT/gen" --min-sdk-version 26 --target-sdk-version 34 \
    --version-code 5 --version-name 0.4.0 -o "$OUT/resources.apk" "$OUT/resources.zip"
find app/src/main/java "$OUT/gen" -name '*.java' | LC_ALL=C sort > "$OUT/sources.txt"
javac --release 8 -encoding UTF-8 -Xlint:unchecked -cp "$ANDROID_JAR:$GSON_JAR" \
    -d "$OUT/classes" @"$OUT/sources.txt"
jar cf "$OUT/classes.jar" -C "$OUT/classes" .
d8 --min-api 26 --lib "$ANDROID_JAR" --output "$OUT/dex" "$OUT/classes.jar" "$GSON_JAR"
cp "$OUT/resources.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -0 "$OUT/unsigned.apk" classes*.dex)
zipalign -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if [ ! -f .signing/debug.keystore ]; then
    keytool -genkeypair -noprompt -keystore .signing/debug.keystore -storepass android \
        -keypass android -alias madar-debug -keyalg RSA -keysize 3072 -validity 3650 \
        -dname 'CN=EdUo local preview,O=EdUo,C=EG'
fi
# Retain the original key alias so installed previews can update.
apksigner sign --ks .signing/debug.keystore --ks-key-alias madar-debug \
    --ks-pass pass:android --key-pass pass:android --out "$PWD/build/EdUo-preview.apk" "$OUT/aligned.apk"
apksigner verify --verbose "$PWD/build/EdUo-preview.apk"
zipalign -c -p 4 "$PWD/build/EdUo-preview.apk"
printf '\nBuilt: %s\n' "$PWD/build/EdUo-preview.apk"
