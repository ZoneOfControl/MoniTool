#!/bin/bash
# Builds MoniTool.app (Apple Silicon + Intel) and dist/MoniToolAgent-mac.zip. Needs a Mac with Xcode or its command line tools.
set -euo pipefail
cd "$(dirname "$0")"
VER=$(sed -n 's:.*<Version>\(.*\)</Version>.*:\1:p' ../agent/MoniTool.Agent.csproj | head -1)
echo "== MoniTool Agent for macOS $VER"

swift build -c release --arch arm64 --arch x86_64
BIN=$(swift build -c release --arch arm64 --arch x86_64 --show-bin-path)/MoniToolAgent

rm -rf dist
APP=dist/MoniTool.app
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$BIN" "$APP/Contents/MacOS/MoniToolAgent"
sed "s/__VERSION__/$VER/g" Info.plist > "$APP/Contents/Info.plist"

ICONSET=dist/AppIcon.iconset
mkdir -p "$ICONSET"
for s in 16 32 128 256 512; do
    sips -z $s $s ../docs/icon-512.png --out "$ICONSET/icon_${s}x${s}.png" > /dev/null
    d=$((s * 2))
    if [ $d -le 512 ]; then sips -z $d $d ../docs/icon-512.png --out "$ICONSET/icon_${s}x${s}@2x.png" > /dev/null; fi
done
iconutil -c icns "$ICONSET" -o "$APP/Contents/Resources/AppIcon.icns"
rm -rf "$ICONSET"

# ad-hoc signature: Apple Silicon runs only signed code; without a Developer ID macOS asks once to "Open Anyway"
codesign --force --deep --sign - "$APP"
ditto -c -k --keepParent "$APP" dist/MoniToolAgent-mac.zip
echo "== dist/MoniToolAgent-mac.zip"
