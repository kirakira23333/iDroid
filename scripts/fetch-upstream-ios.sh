#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later

# Extracts the Xcode-built guest components and Metal bundles from upstream's APK for the Linux APK build.
set -eu

cd "$(dirname "$0")/.."

URL="${UPSTREAM_APK_URL:-https://github.com/tiann/iDroid/releases/download/beta/iDroid-beta.apk}"
STAGE="build/upstream-ios"
APK="$STAGE/upstream.apk"

rm -rf "$STAGE"
mkdir -p "$STAGE" build/ios

echo "fetch-upstream-ios: downloading $URL"
curl -fLsS --retry 3 --retry-delay 5 -o "$APK" "$URL"
unzip -q -o "$APK" -d "$STAGE"

SRC="$STAGE/assets"
OUT="$STAGE/parts"
mkdir -p "$OUT/guest-daemon" "$OUT/guest-installer" "$OUT/guest-dns" "$OUT/guest-location" \
  "$OUT/guest-hooks" "$OUT/guest-stopwatch" "$OUT/gpu"

cp -R "$SRC/camera" "$OUT/camera"
cp "$SRC/daemons/idroid-camera-zoom.dylib" "$OUT/camera/"
for part in airplay audio audio-mac gamepad; do
  cp -R "$SRC/$part" "$OUT/guest-$part"
done
cp "$SRC/daemons/idroid-daemon" "$OUT/guest-daemon/"
cp "$SRC/daemons-tv/idroid-daemon" "$OUT/guest-daemon/idroid-daemon-tvos"
for helper in map-snapshot sensors airdrop status-bar; do
  cp "$SRC/daemons/idroid-$helper.dylib" "$OUT/guest-installer/"
done
cp "$SRC/daemons-mac/idroid-mac-input" "$OUT/guest-installer/"
cp "$SRC/daemons-mac/idroid-dns" "$OUT/guest-dns/idroid-dns-mac"
cp "$SRC/daemons-mac/idroid-location" "$OUT/guest-location/idroid-location-mac"
cp -R "$SRC/share" "$OUT/guest-installer/"
for platform in ios tvos; do
  cp -R "$SRC/hooks-$platform" "$OUT/guest-hooks/$platform"
done
for side in phone watch; do
  cp -R "$SRC/native-clock-$side" "$OUT/guest-stopwatch/"
done
for suffix in '' -watch -mac; do
  cp -R "$SRC/gpu$suffix" "$OUT/gpu/bundle$suffix"
done

chmod +x "$OUT"/guest-daemon/idroid-daemon* "$OUT/guest-installer/idroid-mac-input" \
  "$OUT/guest-dns/idroid-dns-mac" "$OUT/guest-location/idroid-location-mac"
tar -cf build/ios/ios.tar -C "$OUT" camera guest-airplay guest-audio guest-audio-mac \
  guest-gamepad guest-installer guest-dns guest-location guest-hooks guest-daemon guest-stopwatch gpu
rm -rf "$STAGE"
ls -lh build/ios/ios.tar
