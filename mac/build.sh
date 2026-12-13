#!/bin/bash
# Builds "MoniTool Agent.app" and dist/MoniToolAgent-mac.zip. Needs the Xcode command line tools (xcode-select --install).
#   ./build.sh                 # this Mac's architecture
#   UNIVERSAL=1 ./build.sh     # Apple Silicon + Intel (needs full Xcode)
#   SIGN_ID="Developer ID Application: …" ./build.sh   # sign for distribution; ad-hoc otherwise
set -euo pipefail
cd "$(dirname "$0")"
VERSION=$(tr -d ' \n' < VERSION)
OUT=../dist/mac
APP="$OUT/MoniTool Agent.app"

if [ "${UNIVERSAL:-0}" = 1 ]; then
  swift build -c release --arch arm64 --arch x86_64
  BIN=.build/apple/Products/Release/MoniToolAgent
else
  swift build -c release
  BIN=$(swift build -c release --show-bin-path)/MoniToolAgent
fi

rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$BIN" "$APP/Contents/MacOS/MoniToolAgent"
sed "s/__VERSION__/$VERSION/g" Info.plist > "$APP/Contents/Info.plist"

# app icon from docs/icon-512.png
ICONSET=$(mktemp -d)/AppIcon.iconset
mkdir -p "$ICONSET"
for s in 16 32 128 256; do
  sips -z $s $s ../docs/icon-512.png --out "$ICONSET/icon_${s}x${s}.png" >/dev/null
  sips -z $((s * 2)) $((s * 2)) ../docs/icon-512.png --out "$ICONSET/icon_${s}x${s}@2x.png" >/dev/null
done
cp ../docs/icon-512.png "$ICONSET/icon_512x512.png"
iconutil -c icns "$ICONSET" -o "$APP/Contents/Resources/AppIcon.icns"

codesign --force --sign "${SIGN_ID:--}" "$APP"
rm -f ../dist/MoniToolAgent-mac.zip
ditto -c -k --keepParent "$APP" ../dist/MoniToolAgent-mac.zip
echo "built $APP ($VERSION) and dist/MoniToolAgent-mac.zip"
