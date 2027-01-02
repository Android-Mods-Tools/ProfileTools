# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](README.md) · English · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

Profile Tools lets you use profile and user creation options hidden by device restrictions.

| Feature | Devices | Where to create it |
| --- | --- | --- |
| Work profile | Supported Android devices | Island, Shelter, or another profile app |
| Private Space | Supported non-Samsung devices | Android Settings |
| Secure Folder | Samsung devices | Samsung Secure Folder |
| Galaxy Store visibility | Samsung devices on One UI 8.5+ | Profile Tools' Galaxy Store section |
| Additional users | Supported Android devices | Android Settings |

## Requirements

- An ARM64 device running Android 15 or later
- Dhizuku as Device Owner for the primary user
- Root access granted to Profile Tools
- Vector with libxposed API 102 support for Samsung Secure Folder, Galaxy Store, or a firmware-level Private Space restriction

Download the signed APK from [GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases), or install and update through [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager).

## Getting started

1. Open Profile Tools as the device's primary user and grant root access.
2. Tap **Check status**, then **Allow** for the feature you want.
3. Create a work profile in Island or Shelter. Create additional users or Private Space in Android Settings.

### Samsung Secure Folder

1. Enable Profile Tools in Vector and add **Secure Folder** to its app scope.
2. Tap **Allow** in the Secure Folder section of Profile Tools. After syncing the setting, Profile Tools restarts only the Secure Folder app process.
3. Tap **Open Secure Folder** and complete setup. Profile Tools shows **Secure Folder created** once the folder exists on the device.

If Secure Folder initially says its installation is restricted by security policy, check the Vector scope, then close and reopen Secure Folder. A running app process does not receive a newly added Vector hook.

On Samsung devices, Profile Tools hides Android's Private Space section. The Secure Folder option changes checks inside the Secure Folder app before creation; it does not remove every Samsung Knox restriction.

### Galaxy Store missing on Samsung

[Samsung documents](https://docs.samsungknox.com/admin/knox-platform-for-enterprise/knox-service-plugin/kbas/kba-1910-galaxy-store-app-not-visible-on-managed-devices-running-one-ui-8-5/) that on One UI 8.5 or later, Galaxy Store's launcher icon may be hidden when a Device Owner is set. Add **Android System** to Profile Tools' scope in Vector and reload the module. In Profile Tools, tap **Show Galaxy Store**. The option prevents the launcher entry from being hidden again and enables the icon. Check that the status says it is visible.

This option addresses the launcher icon. Knox may separately restrict access inside Galaxy Store. **Restore** returns the icon to its previous hidden state. If Vector is disconnected or the hook has not loaded yet, the app reports that instead of claiming success.

### Private Space missing on another device

Enable Profile Tools in Vector and add **Android System** to its scope. After an OS update, open Profile Tools and check the status again.

## Protecting your data

Android or Samsung may remove a Private Space or Secure Folder if restrictions are reapplied. Keep another backup of important data. To protect an existing space or folder, **Restore** is disabled while it exists.

After a restart, temporary root may not be available immediately. Profile Tools retries previously allowed settings when root access returns. **Allow** means the setting was saved; **created** means the device actually has the space or folder.

## Languages and license

The app supports English, Japanese, Korean, Simplified Chinese, Traditional Chinese, Russian, Brazilian Portuguese, Indonesian, Turkish, and Spanish. You can change its language in Android's per-app language settings.

This project is available under the [MIT License](LICENSE). See the [release instructions](docs/releasing.md) for build and signing steps.

You can support development on [GitHub Sponsors](https://github.com/sponsors/ryuya0124).
