# Code quality config overrides

What LudoPlus adds to the shared gate and updater of [code-quality-config](../code-quality-config/scripts/README.md):

- `gate.conf`, `update.conf`: settings of the shared steps and updates.
- `gate.d/firebase.sh`: the tests of the Realtime Database's security rules.

The gate doesn't build the app: `android-release.yml` does, with Gradle's cache and the Android SDK.
