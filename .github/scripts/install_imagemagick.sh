#!/bin/bash
# ------------------------------------------------------------------------------
# Script Name:  install_imagemagick.sh
#
# Description:  Puts ImageMagick 7's `magick` on a GitHub runner's PATH, for scripts/generate-store-assets.sh:
#               ubuntu-latest ships ImageMagick 6, which has no `magick`. It is ImageMagick's own AppImage,
#               checked against its pinned SHA-256 and extracted rather than mounted (the runners have no
#               FUSE 2). The AppImage's AppRun runs the tool named by the link it was called through, so a
#               `magick` link to it is `magick`.
#
#               The version is the one that the sandbox has, read from the `android` layer of the ai-sandbox submodule,
#               so the sandbox and CI render with one build. It moves when that submodule does, in the monthly update.
#
# Usage:        .github/scripts/install_imagemagick.sh      (in a GitHub Actions step)
#
# Requirements: curl, sha256sum, the ai-sandbox submodule; RUNNER_TEMP and GITHUB_PATH (set by Actions)
# ------------------------------------------------------------------------------
set -euo pipefail

layer="$(dirname "${BASH_SOURCE[0]}")/../../ai-sandbox/image/layers/android/Dockerfile"
IMAGEMAGICK_VERSION="$(sed -nE 's/^ENV IMAGEMAGICK_VERSION=(\S+)$/\1/p' "${layer}")"
IMAGEMAGICK_SHA256="$(sed -nE 's/^ENV IMAGEMAGICK_SHA256=(\S+)$/\1/p' "${layer}")"
if [[ -z "${IMAGEMAGICK_VERSION}" || -z "${IMAGEMAGICK_SHA256}" ]]; then
    echo "Could not read ImageMagick's version and checksum from ${layer}" >&2
    exit 1
fi

dir="${RUNNER_TEMP:?set by GitHub Actions}/imagemagick"
mkdir -p "${dir}/bin"
cd "${dir}"
curl -fsSL --retry 3 -o magick.AppImage \
    "https://github.com/ImageMagick/ImageMagick/releases/download/${IMAGEMAGICK_VERSION}/ImageMagick-${IMAGEMAGICK_VERSION}-x86_64.AppImage"
echo "${IMAGEMAGICK_SHA256}  magick.AppImage" | sha256sum -c -
chmod +x magick.AppImage
./magick.AppImage --appimage-extract > /dev/null
ln -sf "${dir}/squashfs-root/AppRun" bin/magick
echo "${dir}/bin" >> "${GITHUB_PATH:?set by GitHub Actions}"
bin/magick -version | head -n 1
