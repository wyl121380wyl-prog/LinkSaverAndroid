# LinkSaver Release Signing

The Android release build is signed with a dedicated RSA release keystore. The private keystore is never committed to this repository.

## GitHub Actions secrets

Add these four repository secrets under **Settings → Secrets and variables → Actions**:

- `LINKSAVER_KEYSTORE_BASE64`: entire one-line contents of the local `keystore-base64.txt`.
- `LINKSAVER_STORE_PASSWORD`: contents of `signing-password.txt`.
- `LINKSAVER_KEY_ALIAS`: `linksaver-release`.
- `LINKSAVER_KEY_PASSWORD`: same password as the store password.

Keep the original `LinkSaver-release.jks` and its password in secure, separate backups. Losing this key prevents future in-place updates for users who installed an APK signed by it. Never rotate it for an ordinary app update.

## Publish a release

After all four secrets are configured, open **Actions → Publish signed LinkSaver APK → Run workflow**. The workflow reads `versionName` from `app/build.gradle.kts`, builds that version, verifies the signature, and publishes a matching GitHub Release. You can also publish by pushing a version tag such as `v1.3.1`; tag and app version must match.

GitHub Actions runs the tests, assembles the release APK, verifies the Android APK signature, and publishes the APK as a GitHub Release asset.

Increment both `versionCode` and `versionName` in `app/build.gradle.kts` before each subsequent release. Keep the application ID unchanged.
