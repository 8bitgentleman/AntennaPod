#!/usr/bin/env bash
set -euo pipefail

VERSION=2.0.4
SHA256=af2f5401ab54a16d706b83d8cc10faf6c68afe33a03123b72eac4519687f0866
URL="https://huggingface.co/csukuangfj2/sherpa-onnx-libs/resolve/main/android/aar/sherpa-onnx-$VERSION.aar"
TARGET="$(cd "$(dirname "$0")/.." && pwd)/feature/sherpa-onnx/libs/sherpa-onnx.aar"

checksum() {
    if command -v sha256sum > /dev/null; then
        sha256sum "$1" | cut -d ' ' -f 1
    else
        shasum -a 256 "$1" | cut -d ' ' -f 1
    fi
}

if [ -f "$TARGET" ] && [ "$(checksum "$TARGET")" = "$SHA256" ]; then
    echo "sherpa-onnx $VERSION is already installed"
    exit 0
fi

mkdir -p "$(dirname "$TARGET")"
PARTIAL="$TARGET.partial"
trap 'rm -f "$PARTIAL"' EXIT
curl --fail --location --retry 3 --output "$PARTIAL" "$URL"
if [ "$(checksum "$PARTIAL")" != "$SHA256" ]; then
    echo "Checksum of the downloaded file does not match" >&2
    exit 1
fi
if [ -f "$TARGET" ]; then
    mv "$TARGET" "$TARGET.old"
    echo "Kept the previous library as $TARGET.old"
fi
mv "$PARTIAL" "$TARGET"
echo "Installed sherpa-onnx $VERSION"
