# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · 繁體中文 · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

在主要使用者的 Device Owner 為 Dhizuku 的裝置上，Profile Tools 可以解除建立工作設定檔（Island 或 Shelter）、私人空間及其他使用者的限制。

需要執行 Android 15（API 35）以上版本的 `arm64-v8a` 裝置與 Root 權限。您可以透過 [GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases) 的簽章 APK 或 [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager) 進行安裝與更新。

## Samsung 安全資料夾

Samsung 裝置會顯示安全資料夾，而不顯示 Android 私人空間。請在 Vector 中啟用 Profile Tools，並將**安全資料夾**加入作用範圍。在 Profile Tools 中點選**允許**後，安全資料夾程序會重新啟動。接著開啟安全資料夾完成設定。**安全資料夾已建立**表示裝置上確實存在該資料夾。請備份重要資料。

## 使用方式

**請勿在私人空間中儲存重要資料。** 若 Android 在開機初期重新套用限制，可能會在 Root 權限可用前刪除私人空間與其中的資料。為保護現有資料，私人空間存在期間無法對該項目執行**還原**。

1. 在主要使用者下開啟應用程式並授予 Root 權限。
2. 點按要啟用的項目旁的**允許**。
3. 在 Island 或 Shelter 中建立工作設定檔，並在 Android 系統設定中建立私人空間及其他使用者。

部分製造商也會在韌體層級停用私人空間。若應用程式偵測到此限制，請在支援 libxposed API 102 的 Vector 中啟用 Profile Tools，並將**Android 系統**加入作用域。初次設定時，需待 Vector 載入模組後變更才會生效。

應用程式會在啟動時及每次返回畫面時檢查狀態。若裝置重新啟動後 Root 權限尚未就緒，應用程式會以固定間隔僅重試先前已允許的項目。

## 系統分析快取與當機保護

需要韌體覆寫的裝置會使用 `services.jar` 的掃描快取。當 Vector 連線時，若缺少有效快取或快取已過期，應用程式會在自身處理程序中執行 DexKit 分析 `services.jar`，依 OS 組建版本與模組版本將私人空間 Hook 目標永久快取，並與 `system_server` 共用。系統更新後，請開啟應用程式一次以重新整理快取。

若 `system_server` 連續啟動失敗，Hook 會自動暫停。**當機保護**區塊會顯示目前的啟動穩定性驗證次數或 Hook 暫停狀態，並區分顯示尚無紀錄、無法讀取或紀錄無效的情況。熱重新載入會延後到開機穩定性驗證結束後執行，驗證需時 15 至 50 秒。

連線至 Vector 時，點按**重設當機保護**即可在不需 Root 權限的情況下解除封鎖，Hook 將於下次 `system_server` 啟動或熱重新載入時恢復執行。更新模組或 OS 組建版本時，封鎖也會自動解除。

## 支援語言

支援以下 10 種語言：

- English / 日本語 / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

支援 Android 13 以上版本的「應用程式語言」設定（`locales_config.xml`），可從 Android 系統設定中為個別應用程式切換顯示語言。

## 建置與授權條款

建置設定為 `minSdk` 35、`targetSdk` 36、`compileSdk` 37.2。請使用 JDK 21、Android SDK 37.2 與 Build Tools 37.0.0 執行 `./gradlew :app:assembleDebug :app:lintDebug`。建置簽章 APK 的方式請參閱[發布說明](releasing.md)。

發行版 APK 僅支援 `arm64-v8a` 架構，且僅收錄支援的 10 種語系。透過啟用 R8 程式碼縮減、資源縮減並移除非必要中繼資料來縮小 APK 體積；JNI 函式庫則以未壓縮方式封裝，以便直接從 APK 載入。

本專案採 [MIT License](../LICENSE) 授權。應用程式採用 Material 3 設計，於支援的裝置上會自動套用 Dynamic Color。點按**開放原始碼授權條款**可全螢幕檢視應用程式與函式庫的授權條款並複製內文。

### Samsung 裝置上的 Galaxy Store 消失時

在 One UI 8.5 或更新版本中，設定 Device Owner 後可能會隱藏 Galaxy Store 圖示。請在 Vector 中將 **Android System** 加入 Profile Tools 的範圍並重新載入模組，然後在 Profile Tools 中點選**顯示 Galaxy Store**，確認狀態變為已顯示。此功能僅針對啟動圖示；Knox 仍可能另外限制應用程式內存取。

## 支持開發

如果這個專案對你有幫助，歡迎透過 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的開發工作。

[![支持開發](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
