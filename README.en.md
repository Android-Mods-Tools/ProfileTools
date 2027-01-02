# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](README.md) · English · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

On devices where Dhizuku is the Device Owner for the primary user, Profile Tools can lift restrictions on creating work profiles (Island or Shelter), Private Space, and additional users.

You need an `arm64-v8a` device running Android 15 (API 35) or later and root access. Install or update Profile Tools using the signed APK from [GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases) or through [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager).

## Usage

**Do not store important data in Private Space.** If Android reapplies the restriction early during boot, it may delete Private Space and its data before root access becomes available. To protect that data, **Restore** is unavailable for Private Space while one exists.

1. Open the app as the primary user and grant root access.
2. Tap **Allow** for the items you want to enable.
3. Create a work profile in Island or Shelter, and create Private Space or additional users in Android Settings.

Some manufacturers also disable Private Space in the firmware. If the app detects this restriction, enable Profile Tools in a version of Vector that supports libxposed API 102 and add **Android System** to its scope. On first setup, the change takes effect after Vector loads the module.

The app checks the status on launch and whenever you return to the screen. If root access is not yet available after a reboot, the app retries only previously allowed items at intervals.

## System scan cache and crash protection

Devices that need the firmware override use a cached scan of `services.jar`. If the cache is missing or outdated when Vector connects, the app runs DexKit in its own process. It stores the Private Space hook target in a persistent cache keyed by OS build and module version and shares it with `system_server`. After an OS update, open the app once to refresh the cache.

Repeated startup failures in `system_server` automatically pause the hook. The **Crash protection** section shows the current startup attempt or whether the hook has paused. It also identifies missing, unreadable, and invalid records. Hot reload is deferred during the startup stability check, which lasts 15 to 50 seconds.

While connected to Vector, tap **Reset crash protection** to clear the block without root access. The hook resumes on the next `system_server` start or hot reload. Updating the module or OS build also clears the block automatically.

## Supported languages

The app supports 10 languages:

- English / 日本語 / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

It supports Android 13+ per-app language settings (`locales_config.xml`), allowing you to choose the display language per app in Android Settings.

## Build and license

Build configuration: `minSdk` 35, `targetSdk` 36, `compileSdk` 37.2. With JDK 21, Android SDK 37.2, and Build Tools 37.0.0, run `./gradlew :app:assembleDebug :app:lintDebug`. See the [release instructions](docs/releasing.md) to build a signed APK.

The release APK supports only `arm64-v8a` and includes only the 10 supported locales. R8 code shrinking, resource shrinking, and the removal of unnecessary metadata reduce the APK size. JNI libraries are stored uncompressed so they can load directly from the APK.

Profile Tools is licensed under the [MIT License](LICENSE). The app uses Material 3 and automatically applies Dynamic Color on supported devices. Tap **Open-source licenses** to view the app and library licenses in full screen and copy the license text.

## Support development

If this project helps you, consider supporting my work on [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Support development](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
