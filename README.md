# Arena wrappers (unofficial)

This repository has two community-made shells for the **official Arena website**:

- `android/` — a native Android WebView app, with desktop layout enabled by default to match the way this user accesses Arena.
- The repository root — an Electron desktop app for Windows, macOS, and Linux.

Neither app is official or affiliated with Arena. They do not call private APIs, automate sign-in, or modify Arena's website.

## Speed expectations

Both apps open the same online Arena service. They can give Arena its own app window, but **cannot make Arena's servers, models, or your internet connection faster**.

## Android APK

The Android source and build notes are in [`android/README.md`](android/README.md). The `Build Android APK` GitHub Actions workflow creates an installable, debug-signed APK artifact when Android files are pushed to the active Arena branch. In GitHub, open the workflow run and download the `Arena-Android-debug-apk` artifact, then extract the APK on your phone and install it.

The Android wrapper uses its own WebView sign-in session. Some identity providers may refuse embedded sign-in; in that case tap **Chrome** in the app to open the Arena page in your browser. Arena still needs an internet connection, and the wrapper does not speed it up.

## Electron desktop app

Requires Node.js 20 or newer:

```sh
npm install
npm start
```

Build on the operating system you want to package:

```sh
npm run dist:win    # Windows installer + portable app
npm run dist:linux  # Linux AppImage + .deb
npm run dist:mac    # macOS .dmg + .zip
```

Packages are written to `release/`. For a local unpacked build, run `npm run pack`.

On Windows, a no-build shortcut is also possible: open `https://arena.ai/agent` in Microsoft Edge and choose **… → Apps → Install this site as an app**. This uses the regular browser profile but is still the online website.
