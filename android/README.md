# Arena AI Android wrapper (unofficial)

A minimal Android app shell around Arena's official website. It opens Agent Mode and includes a desktop-layout toggle (on by default), browser back/forward/reload, Android file selection, downloads, and opt-in microphone/camera access.

It is not affiliated with or endorsed by Arena. It does not call private APIs or collect credentials. Arena still runs online, so this cannot improve Arena server or network latency. The app's WebView has its own sign-in session. Some identity providers, especially Google, may reject sign-in from an embedded WebView; use **Browser** to open the same Arena page in Chrome if that happens.

## Build the debug APK

Open the `android/` folder in Android Studio and let Gradle sync, or use an installed JDK 17, Android SDK platform 35/build tools 35.0.0, and Gradle 8.9:

```sh
gradle -p android assembleDebug
```

The debug APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`. It is debug-signed for personal testing, not a Play Store release.

A GitHub Actions workflow builds this APK on pushes to the Arena session branch and uploads it as a downloadable workflow artifact.
