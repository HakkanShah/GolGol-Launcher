# GolGol Launcher

[![Download GolGol Launcher](https://img.shields.io/badge/Download-GolGol%20Launcher-2e6d50?style=for-the-badge&logo=android&logoColor=white)](https://github.com/HakkanShah/GolGol-Launcher/releases/latest)

**By Hakkan · Android 11 and newer**

Put your favorite apps on a 3D sphere. Spin it to browse, tap an icon to open it, or pin a smaller collection to your home screen.

![GolGol Launcher globe illustration](docs/images/sphere-concept.webp)

## Make it yours

- **Live wallpaper** reveals the interactive sphere when you unlock and return home. Choose which apps appear, then set its position, icon size, and rotation speed.
- **Sphere widgets** let you pin separate collections for things like work, music, or travel. Each collection can have its own icon, background, and layout.
- **Preferences** lets you choose an installed icon pack, set a frame-rate target, and toggle haptic feedback.

## Wallpapers

**Violet Transit** is the default for the live sphere. Open **Sphere Studio → Customize apps, look and motion → Look → Backdrop** to preview Tidal Chart, Contour Lines, or Kiln Sun. You can also pick one from a widget's **Sphere Background** setting.

![Four wallpaper designs with Violet Transit marked as the default](docs/images/wallpaper-gallery.webp)

## Download and updates

Download the APK from the [latest GitHub release](https://github.com/HakkanShah/GolGol-Launcher/releases/latest). Starting with v3.5.0, GolGol checks for stable releases when you open the app and shows a download prompt when an update is available. To check immediately, go to **Settings → Check for updates**. Android asks you to confirm installation.

## Build and install

Install JDK 17 and Android SDK Platform 35. Open the project in Android Studio and run the `app` configuration, or build and install a debug APK from the command line.

```sh
./gradlew testDebugUnitTest assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

The Android package is `dev.hakkan.golgollauncher`. Enable the live sphere in the app and confirm it in Android's wallpaper preview.

## Source and license

See the [feature guide](features.md) for configuration details and the [release guide](PUBLISHING.md) for distribution. GolGol Launcher is distributed under [GPLv3](LICENSE).

GolGol Launcher is a modified version of an existing GPLv3 Android launcher. The November 30, 2026 update changed the app identity, Android package, settings UI, icons, wallpaper collection, documentation, and release metadata.
