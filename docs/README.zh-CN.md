# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · 简体中文 · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

在主用户的 Device Owner 为 Dhizuku 的设备上，Profile Tools 可以解除创建工作资料（Island 或 Shelter）、隐私空间及其他用户的限制。

需要运行 Android 15（API 35）及以上版本的 `arm64-v8a` 设备与 Root 权限。您可以通过 [GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases) 提供的签名 APK 或 [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager) 安装与更新。

## Samsung 安全文件夹

Samsung 设备会显示安全文件夹，而不显示 Android 隐私空间。请在 Vector 中启用 Profile Tools，并将**安全文件夹**加入作用域。在 Profile Tools 中点按**允许**后，安全文件夹进程会重新启动。随后打开安全文件夹完成设置。**安全文件夹已创建**表示设备上确实存在该文件夹。请备份重要数据。

## 使用方法

**请勿在隐私空间中保存重要数据。** 如果 Android 在启动早期重新应用限制，可能会在 Root 权限可用之前删除隐私空间及其数据。为保护现有数据，在隐私空间存在期间无法对该项目执行**恢复默认**。

1. 在主用户下打开应用并授予 Root 权限。
2. 点击需要启用的项目对应的**允许**按钮。
3. 在 Island 或 Shelter 中创建工作资料，并在 Android 系统设置中创建隐私空间及其他用户。

部分厂商会在固件层面同样禁用隐私空间。若应用检测到此限制，请在支持 libxposed API 102 的 Vector 中启用 Profile Tools，并将**Android 系统**添加到作用域。首次配置时，需等待 Vector 加载模块后更改才会生效。

应用会在启动时以及每次返回界面时检查状态。若设备重启后 Root 权限尚未就绪，应用会按间隔仅重试此前已允许的项目。

## 系统分析缓存与崩溃保护

需要固件覆盖的设备会使用 `services.jar` 的扫描缓存。当 Vector 连接时，如果有效缓存缺失或已过期，应用会在自身进程中运行 DexKit 分析 `services.jar`，并按 OS 构建版本和模块版本将隐私空间 Hook 目标持久化缓存，与 `system_server` 共享。系统更新后，请打开一次应用以刷新缓存。

若 `system_server` 连续启动失败，Hook 将自动暂停。**崩溃保护**区域会显示当前的启动稳定性验证次数或 Hook 暂停状态，同时区分显示记录尚不存在、无法读取或记录无效的情况。热重载会推迟到启动稳定性验证结束后执行，验证耗时 15 至 50 秒。

在连接至 Vector 时，点击**重置崩溃保护**即可在无需 Root 权限的情况下清除拦截，Hook 将在下次 `system_server` 启动或热重载时恢复运行。更新模块或 OS 构建版本时，拦截也会自动清除。

## 支持语言

支持以下 10 种语言：

- English / 日本語 / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

支持 Android 13 及以上版本的“应用语言”设置（`locales_config.xml`），可在 Android 系统设置中为应用单独切换显示语言。

## 构建与许可证

构建配置为 `minSdk` 35、`targetSdk` 36、`compileSdk` 37.2。使用 JDK 21、Android SDK 37.2 和 Build Tools 37.0.0 运行 `./gradlew :app:assembleDebug :app:lintDebug`。签名 APK 的构建方式请参阅[发布说明](releasing.md)。

发布版 APK 仅支持 `arm64-v8a` 架构，且仅包含所支持的 10 种语言区域。通过启用 R8 代码混淆压缩、资源压缩以及移除多余元数据来减小 APK 体积；JNI 库以未压缩形式打包，以便直接从 APK 加载。

本项目采用 [MIT License](../LICENSE) 开源。应用使用 Material 3 设计，在受支持的设备上自动启用 Dynamic Color。点击**开源许可**即可全屏查看应用与开源库的许可证并复制全文。

### 三星设备上的 Galaxy Store 消失时

在 One UI 8.5 或更新版本中，设置 Device Owner 后可能会隐藏 Galaxy Store 图标。请在 Vector 中将 **Android System** 加入 Profile Tools 的作用域并重新加载模块，然后在 Profile Tools 中点按**显示 Galaxy Store**，确认状态变为已显示。此功能仅针对启动图标；Knox 仍可能单独限制应用内访问。

## 支持开发

如果这个项目对你有帮助，欢迎通过 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的开发工作。

[![支持开发](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
