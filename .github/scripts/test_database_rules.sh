#!/bin/bash
# ------------------------------------------------------------------------------
# Script Name:  test_database_rules.sh
#
# Description:  Tests the Realtime Database's security rules (firebase/database.rules.json) on the Firebase
#               emulator: firebase/tests/rules.test.js, with node's own test runner, under a demo- project id, so
#               no real Firebase project is touched. Runs in Node's official Docker image (as root, which installs
#               the Java the emulator needs), with the packages pinned in firebase/tests/package-lock.json.
#
#               The monthly update moves the image, within its major version. The packages are updated by hand, and a new
#               major can need a newer Java or Node than the ones here: .claude/NETPLAY.md, "Updating the Firebase packages".
#
# Usage:        .github/scripts/test_database_rules.sh      (from the repository root)
#
# Requirements: docker
# ------------------------------------------------------------------------------
set -euo pipefail

NODE_IMAGE="node:22-trixie-slim"

docker run --rm --user 0 -v "${PWD}/firebase:/firebase" -w /firebase/tests "${NODE_IMAGE}" bash -euo pipefail -c '
    apt-get update -qq >/dev/null
    apt-get install -qq -y --no-install-recommends openjdk-21-jre-headless >/dev/null
    npm ci --no-audit --no-fund --loglevel=error
    cd /firebase
    tests/node_modules/.bin/firebase emulators:exec --only database --project demo-ludoplus "cd tests && npm test"
'
