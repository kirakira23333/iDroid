#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later

# Extracts the Xcode-built guest components and Metal bundles from upstream's APK for the Linux APK build.
set -eu

cd "$(dirname "$0")/.."

URL="${UPSTREAM_APK_URL:-https://github.com/tiann/iDroid/releases/download/beta/iDroid-beta.apk}"
STAGE="build/upstream-ios"
APK="$STAGE/upstream.apk"

rm -rf "$STAGE" build/ios \
  build/camera build/guest-airplay build/guest-audio build/guest-audio-mac \
  build/guest-gamepad build/guest-installer build/guest-dns build/guest-location build/guest-cellular \
  build/gpu/bundle build/gpu/bundle-watch build/gpu/bundle-mac
mkdir -p "$STAGE/extracted" build/ios

echo "fetch-upstream-ios: downloading $URL"
curl -fLsS --retry 3 --retry-delay 5 -o "$APK" "$URL"
unzip -q -o "$APK" 'assets/*' -d "$STAGE/extracted"

SRC="$STAGE/extracted/assets"

require_file() {
  if [ ! -f "$SRC/$1" ]; then
    echo "fetch-upstream-ios: missing file assets/$1 in upstream APK" >&2
    exit 1
  fi
}

require_dir() {
  if [ ! -d "$SRC/$1" ]; then
    echo "fetch-upstream-ios: missing directory assets/$1 in upstream APK" >&2
    exit 1
  fi
}

require_file "camera/ISP.mediacapture"
require_file "airplay/H264H7.videoencoder"
require_dir  "audio/iDroidAudio.driver"
require_dir  "audio-mac/iDroidAudio.driver"
require_dir  "gamepad/GamepadOutput.plugin"
require_file "daemons/idroid-installd"
require_file "daemons/idroid-pkgclient"
require_file "daemons/idroid-camera-zoom.dylib"
require_file "daemons/idroid-map-snapshot.dylib"
require_file "daemons/idroid-sensors.dylib"
require_file "daemons/idroid-status-bar.dylib"
require_file "daemons/idroid-dns"
require_file "daemons/idroid-location"
require_file "cellular/idroid-cellular"
require_file "daemons-mac/idroid-dns"
require_file "daemons-mac/idroid-mac-input"
require_dir  "share/Payload"
require_dir  "gpu/reims-graphics.bundle"
require_dir  "gpu-watch/reims-graphics.bundle"
require_dir  "gpu-mac/reims-graphics.bundle"

mkdir -p \
  build/camera \
  build/guest-airplay \
  build/guest-audio \
  build/guest-audio-mac \
  build/guest-gamepad \
  build/guest-installer/share \
  build/guest-dns \
  build/guest-location \
  build/guest-cellular \
  build/gpu/bundle \
  build/gpu/bundle-watch \
  build/gpu/bundle-mac

cp "$SRC/camera/ISP.mediacapture" build/camera/
cp "$SRC/daemons/idroid-camera-zoom.dylib" build/camera/
cp "$SRC/airplay/H264H7.videoencoder" build/guest-airplay/
cp -R "$SRC/audio/iDroidAudio.driver" build/guest-audio/
cp -R "$SRC/audio-mac/iDroidAudio.driver" build/guest-audio-mac/
cp -R "$SRC/gamepad/GamepadOutput.plugin" build/guest-gamepad/
cp "$SRC/daemons/idroid-installd" build/guest-installer/
cp "$SRC/daemons/idroid-pkgclient" build/guest-installer/
cp "$SRC/daemons/idroid-map-snapshot.dylib" build/guest-installer/
cp "$SRC/daemons/idroid-sensors.dylib" build/guest-installer/
cp "$SRC/daemons/idroid-status-bar.dylib" build/guest-installer/
cp "$SRC/daemons/idroid-dns" build/guest-dns/
cp "$SRC/daemons/idroid-location" build/guest-location/
cp "$SRC/cellular/idroid-cellular" build/guest-cellular/
cp "$SRC/daemons-mac/idroid-dns" build/guest-dns/idroid-dns-mac
cp "$SRC/daemons-mac/idroid-mac-input" build/guest-installer/
cp -R "$SRC/share/Payload" build/guest-installer/share/
cp -R "$SRC/gpu/reims-graphics.bundle" build/gpu/bundle/
cp -R "$SRC/gpu-watch/reims-graphics.bundle" build/gpu/bundle-watch/
cp -R "$SRC/gpu-mac/reims-graphics.bundle" build/gpu/bundle-mac/

chmod +x \
  build/guest-installer/idroid-installd \
  build/guest-installer/idroid-pkgclient \
  build/guest-installer/idroid-mac-input \
  build/guest-dns/idroid-dns \
  build/guest-dns/idroid-dns-mac \
  build/guest-location/idroid-location \
  build/guest-cellular/idroid-cellular

tar -cf build/ios/ios.tar -C build \
  camera guest-airplay guest-audio guest-audio-mac guest-gamepad guest-installer guest-dns \
  guest-location guest-cellular \
  gpu/bundle/reims-graphics.bundle gpu/bundle-watch/reims-graphics.bundle \
  gpu/bundle-mac/reims-graphics.bundle

rm -rf "$STAGE"
ls -lh build/ios/ios.tar
