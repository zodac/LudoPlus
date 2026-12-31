# syntax=docker/dockerfile:1.29
# LudoPlus's layer of the sandbox image: what only this project needs, on top of ai-sandbox's shared base and its
# `android` and `playwright` layers (SANDBOX_LAYERS in sandbox.conf). Those have the Android SDK, NDK and emulator
# (`emulator.sh`), ImageMagick and the libraries of Playwright's Chromium: see ai-sandbox/README.md, "Optional layers".
# Claude Code and the sandbox scripts are added ABOVE this layer, so a Claude release never rebuilds anything here.
#
# Every version is pinned, and moved by .github/scripts/update_dependency_versions.sh (the monthly update-dependencies
# workflow, or a run from the repo root), which relies on this file's shape: the `ARG` lines, the `FROM … AS jdk` stage
# name and the BEGIN/END DEBIAN PACKAGES markers. The pins of the layers themselves belong to ai-sandbox.

# ── The versions of the shared layers ─────────────────────────────────────────
# ai-sandbox/sandbox.sh reads these here and passes them on; nothing in this file uses them. The first three must match
# gradle/android-sdk.properties, or a build downloads what AGP wants instead of using what is baked in. The update script
# proves a new version on the project before it moves them, and its consistency check fails the run if they drift.
#
# compileSdk + compileSdkMinor, as in the name of the SDK package: from API 37 even a base release has a minor
ARG ANDROID_PLATFORM=37.2
# buildToolsVersion. AGP enforces a minimum of its own, and downloads that over anything older
ARG ANDROID_BUILD_TOOLS=36.0.0
# ndkVersion: a release build extracts native symbol tables with it
ARG ANDROID_NDK=30.0.16248370
# The emulator's Android version, which FOLLOWS compileSdk: the newest stable Google APIs image of its API level. This is the
# one place it is chosen: CI's emulator reads this line too (android/ci/emulator.sh). See .claude/EMULATOR.md.
ARG EMULATOR_API=37.2
# The project declares no Playwright: a session that wants a headless browser (to screenshot an HTML preview) runs
# `npx playwright@<this version> install chromium`, which lands in the `pw` cache volume.
ARG PLAYWRIGHT_VERSION=1.66.1

# Always passed by ai-sandbox/sandbox.sh; the default only keeps Docker from warning that there is none.
ARG BASE_IMAGE=ai-sandbox-base:unset

# ── JDK ───────────────────────────────────────────────────────────────────────
# Only mined for its self-contained /opt/java/openjdk, which is portable onto glibc Debian. An LTS release, and it only moves
# to a newer major once this project is proven to build on it: the update script builds and unit-tests the project on the
# candidate first (JDK 25 was adopted that way). A blind bump has bitten before: JDK 26 crashed Gradle 8.9's kotlin-dsl script
# compiler on its version string ("26.0.2" -> IllegalArgumentException in org.jetbrains.kotlin...JavaVersion.parse).
# The Java version itself is owned by the project's Gradle toolchain (toolchainVersion in gradle/gradle-daemon-jvm.properties),
# and Gradle downloads that if it is missing. Keep the two on the same major (the consistency check enforces it).
FROM eclipse-temurin:25.0.5.1_2-jdk AS jdk

FROM ${BASE_IMAGE}

# pipefail for every RUN, so a failure in the middle of a pipe stops the build (the base sets it too; restated for hadolint).
SHELL ["/bin/bash", "-o", "pipefail", "-c"]

COPY --from=jdk /opt/java/openjdk /opt/java/openjdk

# These reach every session as-is: the sandbox's entrypoint switches to `dev` without resetting the environment.
ENV JAVA_HOME=/opt/java/openjdk \
    PATH=/opt/java/openjdk/bin:${PATH}

# ── Project tooling ───────────────────────────────────────────────────────────
# Everything LudoPlus needs at RUNTIME beyond the shared base (which already has git, gh, jq, python3 +
# pip/venv, less, lsof, iproute2, procps, sudo, tzdata, unzip, and vim).
#
# python3-fonttools: `app/shared/src/commonMain/composeResources/font/sora.ttf` is a static weight-700
# instance produced with `python3 -m fontTools.varLib.instancer`, subset to printable ASCII with
# `python3 -m fontTools.subset` (see AppLogo.kt's SoraFontFamily doc) - a one-off, not a build-time step,
# so regenerating it later still needs this package. scripts/subset-maths-fonts.sh (the Maths dice's
# cut-down LudoPlus Maths fonts) needs it too. Image rasterising is ImageMagick, from the android layer (the
# same build CI uses). fonttools is the distro `python3-fonttools` package, NOT pip: the base image's
# Python is PEP-668 "externally managed", so `pip install fonttools` is refused.
#
# ffmpeg joins that same asset toolchain for audio: this project ships .ogg sound effects
# (app/android/src/main/res/raw/) and re-encoding/gain-adjusting one occasionally comes up (e.g. boosting a
# clip that plays too quiet at SoundPool's volume ceiling of 1.0).
#
# fontconfig backs the copied-in Temurin JDK: the temurin base image normally supplies it (the JDK
# itself only bundles freetype), so on this Debian base we add it explicitly, for the reflective
# java.desktop paths. (tzdata, which the JDK also needs, is in the shared base.)
# hadolint ignore=DL3009
# BEGIN DEBIAN PACKAGES
RUN --mount=type=cache,target=/var/cache/apt,sharing=locked --mount=type=cache,target=/var/lib/apt,sharing=locked \
    apt-get update && apt-get install -yqq --no-install-recommends \
        ffmpeg="7:7.1.6-0+deb13u1" \
        fontconfig="2.15.0-2.3" \
        python3-fonttools="4.57.0-1+deb13u1"
# END DEBIAN PACKAGES
