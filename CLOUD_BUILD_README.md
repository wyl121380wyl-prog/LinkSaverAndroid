# Build LinkSaver APK in GitHub Actions (no local Android setup)

This repository includes `.github/workflows/build-apk.yml`. GitHub-hosted Ubuntu runners install JDK 17, Android SDK Platform 36 / Build Tools 36.0.0, and Gradle 8.13, run unit tests, and build the debug APK.

## One-time GitHub setup

1. Create an **empty private GitHub repository** (do not initialize it with a README, license, or .gitignore).
2. Upload the contents of this project to its `main` branch. The GitHub connection used by ChatGPT must have access to that repository and permission to write Actions workflow files.
3. GitHub Actions may need to be enabled for the repository.

## Run the build

- The workflow runs on every push to `main`.
- It can also be started manually from the repository's **Actions** tab by selecting **Build LinkSaver APK** and choosing **Run workflow**.
- The job runs `:app:testDebugUnitTest` and `:app:assembleDebug`.

## Download the APK

When the workflow succeeds, open its run in GitHub Actions. Under **Artifacts**, download `LinkSaver-debug-apk`. Inside the artifact ZIP is:

`app-debug.apk`

This is a debug-signed APK for direct installation/testing. It is not a Play Store release build. The APK must still be tested on a real Android device, especially WebView-based public-page parsing and platform-specific media availability.
