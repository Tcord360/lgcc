#!/bin/bash
# Builds Glass-Center.apk without the Android SDK, using aapt2, r8 and apksig from Google's Maven repository.
set -e; cd "$(dirname "$0")"
FW=$(ls tools/lib/fw/*.jar); R8=$(ls tools/lib/r8/*.jar); SIG=$(ls tools/lib/sig/*.jar); A=tools/lib/aapt/aapt2
rm -rf out; mkdir -p out/gen out/cls out/dex out/sign
$A compile --dir app/res -o out/res.zip
$A link -I "$FW" --manifest app/AndroidManifest.xml --java out/gen -o out/base.apk out/res.zip
javac -nowarn --release 11 -cp "$FW" -d out/cls $(find app/src out/gen -name '*.java')
java -cp "$R8" com.android.tools.r8.D8 --release --min-api 26 --lib "$FW" --output out/dex $(find out/cls -name '*.class')
cp out/base.apk out/u.apk; (cd out/dex && zip -q ../u.apk classes.dex)
# A new key would make an APK that cannot install over the app, so never make one here.
[ -f signing.jks ] || { echo "signing.jks is missing" >&2; exit 1; }
javac -cp "$SIG" -d out/sign Sign.java
java -cp "$SIG:out/sign" Sign out/u.apk Glass-Center.apk signing.jks
