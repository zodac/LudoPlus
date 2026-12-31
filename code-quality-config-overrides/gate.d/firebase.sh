# shellcheck shell=bash

add_step firebase "The Realtime Database's security rules, on the Firebase emulator" 'firebase/*'

step_firebase() {
    .github/scripts/test_database_rules.sh
}
