# Profile Tools

[日本語](README.md) · English

[GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases)

Allows creating Work Profiles (for Island or Shelter), Private Space, and additional users on Android devices where Dhizuku is set as the Device Owner. Requires Android 15 (API 35) or later and Root access.

## Usage

1. Open the app in the primary user and grant Root access.
2. Tap **Allow** for the items you want to enable.
3. Create Work Profiles in Island or Shelter, and create Private Space or additional users in Android Settings.

Some devices also disable Private Space at the firmware level. If the app detects that restriction, enable Profile Tools in a libxposed API 102 framework such as Vector and add **Android System** to its scope. On first setup, the change applies after Vector loads the module.

Status is checked on launch and whenever you return to the screen. If Root is not yet ready after a reboot, only previously allowed items are retried after an interval.

**Do not store important data in Private Space.** If Android reapplies the restriction early during boot before Root becomes available, it may delete Private Space and its data. Restore operations are also aborted while a Private Space already exists.

## System discovery cache and crash protection

- **`services.jar` scanning and caching**: When connected to Vector, the app resolves the system framework (`services.jar`) hook target from the app process and caches the result per OS build and module version, sharing it so `system_server` does not rescan on every boot. After an OS update, open the app once to refresh the cache.
- **Crash protection**: Repeated startup failures in `system_server` automatically pause the framework hook. The block clears automatically when the module or OS build is updated, and can also be cleared manually without Root from **Reset crash protection** in the app (takes effect on the next `system_server` start or hot reload).

## Build and license

Build with Android SDK 37.2 and JDK 21 using `./gradlew :app:assembleDebug :app:lintDebug`. See [release instructions](docs/releasing.md) for signed release builds. Licensed under the [MIT License](LICENSE).
