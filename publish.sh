#!/bin/bash
# Builds the app and puts it, with update.json, into release/. Commit and push that to main to publish.
# Raise versionCode and versionName in app/AndroidManifest.xml first.
set -e
cd "$(dirname "$0")"; OUT=release; mkdir -p $OUT
./build.sh
CODE=$(grep -o 'android:versionCode="[0-9]*"' app/AndroidManifest.xml | cut -d'"' -f2)
NAME=$(grep -o 'android:versionName="[^"]*"' app/AndroidManifest.xml | cut -d'"' -f2)
cp Glass-Center.apk "$OUT/Glass-Center.apk"
printf '{"versionCode": %s, "versionName": "%s", "apk": "Glass-Center.apk", "sha256": "%s"}\n' "$CODE" "$NAME" "$(sha256sum Glass-Center.apk | cut -d' ' -f1)" > "$OUT/update.json"
cat "$OUT/update.json"
