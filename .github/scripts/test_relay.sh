#!/bin/bash
# ------------------------------------------------------------------------------
# Script Name:  test_relay.sh
#
# Description:  Tests the play app's relay transport (RelayNetplay) on the Firebase emulator: the Realtime
#               Database, with firebase/database.rules.json, and Auth's anonymous sign-in, under a demo- project
#               id, so no real Firebase project is touched. Runs RelayNetplayTest, which every other test run skips.
#               The Firebase CLI is installed afresh in a temporary folder, from the packages pinned in
#               firebase/tests/package-lock.json, where the emulators also write their logs; on a failure, the end of
#               each is printed.
#
# Usage:        .github/scripts/test_relay.sh      (from the repository root)
#
# Requirements: node and npm, Java, and the Android build (./gradlew)
# ------------------------------------------------------------------------------
set -euo pipefail

repo="${PWD}"
work="$(mktemp -d)"
finish() {
    local status=$?
    if [[ "${status}" -ne 0 ]]; then
        for log in "${work}"/*-debug.log; do
            [[ -f "${log}" ]] || continue
            echo "::group::The end of $(basename "${log}")"
            tail -n 200 "${log}"
            echo "::endgroup::"
        done
    fi
    rm -rf "${work}"
}
trap finish EXIT

cp firebase/tests/package.json firebase/tests/package-lock.json "${work}/"
npm ci --prefix "${work}" --no-audit --no-fund --loglevel=error

cd "${work}"
"${work}/node_modules/.bin/firebase" emulators:exec --config "${repo}/firebase/firebase.json" --only database,auth \
    --project demo-ludoplus \
    "cd '${repo}' && ./gradlew :app:android:testPlayDebugUnitTest --tests '*RelayNetplayTest' --rerun --console=plain"
