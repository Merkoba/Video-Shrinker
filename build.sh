#!/bin/bash
# Builds VideoShrinker.apk. Run build-ffmpeg.sh once first.
# ANDROID_HOME: Android SDK with platforms;android-35 and build-tools;35.0.1
# KEY, KEYPASS: your signing key (optional; a new one is made in signing-key.jks if there is none)
set -euo pipefail
cd "$(dirname "$0")"
BT=$ANDROID_HOME/build-tools/35.0.1; JAR=$ANDROID_HOME/platforms/android-35/android.jar
FFMPEG=${FFMPEG:-build/ffmpeg/libffmpeg.so}; KEY=${KEY:-signing-key.jks}; export KEYPASS=${KEYPASS:-videoshrinker}
[ -f "$FFMPEG" ] || { echo "Run ./build-ffmpeg.sh first"; exit 1; }
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass "$KEYPASS" -alias key -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Video Shrinker"

B=build/app; rm -rf $B; mkdir -p $B/{gen,cls,assets,apk/lib/arm64-v8a}
cp page.html $B/assets/index.html
cp fonts/*.woff2 $B/assets/
"$BT/aapt2" compile --dir res -o $B/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -A $B/assets --java $B/gen -o $B/unsigned.apk $B/res.zip
javac -Xlint:-options -source 11 -target 11 -cp "$JAR" -d $B/cls $(find src $B/gen -name '*.java')
"$BT/d8" --release --min-api 29 --lib "$JAR" --output $B/apk $(find $B/cls -name '*.class')
cp "$FFMPEG" $B/apk/lib/arm64-v8a/libffmpeg.so
(cd $B/apk && zip -qr ../unsigned.apk .)
"$BT/zipalign" -f 4 $B/unsigned.apk $B/aligned.apk
"$BT/apksigner" sign --ks "$KEY" --ks-pass env:KEYPASS --out VideoShrinker.apk $B/aligned.apk
rm -f VideoShrinker.apk.idsig; ls -l VideoShrinker.apk
