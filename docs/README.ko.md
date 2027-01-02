# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · 한국어 · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Profile Tools는 기본 사용자의 Device Owner가 Dhizuku로 설정된 기기에서 직장 프로필(Island·Shelter), 비공개 공간 및 추가 사용자 생성 제한을 해제할 수 있도록 지원합니다.

Android 15(API 35) 이상을 실행하는 `arm64-v8a` 기기와 Root 권한이 필요합니다. [GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases)의 서명된 APK 또는 [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager)를 통해 설치 및 업데이트할 수 있습니다.

## Samsung 보안 폴더

Samsung 기기에서는 비공개 공간 대신 보안 폴더 항목이 표시됩니다. Vector에서 Profile Tools를 활성화하고 **보안 폴더**를 적용 대상에 추가하세요. Profile Tools에서 **허용**을 누르면 보안 폴더 프로세스가 다시 시작됩니다. 이후 보안 폴더를 열어 설정을 완료하세요. **보안 폴더가 생성되었습니다** 상태는 실제 생성 여부를 나타냅니다. 중요한 데이터는 백업하세요.

## 사용 방법

**비공개 공간에는 중요한 데이터를 저장하지 마세요.** 부팅 직후 Android가 제한을 다시 적용하면 Root 권한을 사용할 수 있게 되기 전에 비공개 공간과 해당 데이터가 삭제될 수 있습니다. 기존 데이터를 보호하기 위해 비공개 공간이 존재하는 동안에는 해당 항목의 **원래대로** 기능을 사용할 수 없습니다.

1. 기본 사용자로 앱을 열고 Root 액세스 권한을 허용합니다.
2. 활성화하려는 항목의 **허용**을 누릅니다.
3. 직장 프로필은 Island 또는 Shelter에서, 비공개 공간과 추가 사용자는 Android 설정에서 생성합니다.

일부 제조사는 펌웨어 수준에서도 비공개 공간을 비활성화합니다. 앱이 이 제한을 감지하면 libxposed API 102를 지원하는 Vector에서 Profile Tools를 활성화하고 **Android 시스템**을 범위에 추가하세요. 최초 설정 시에는 Vector가 모듈을 로드한 이후 변경 사항이 적용됩니다.

앱은 실행 시와 화면으로 돌아올 때마다 상태를 확인합니다. 재부팅 후 Root 권한을 아직 사용할 수 없는 경우, 이전에 허용한 항목만 일정 간격으로 재시도합니다.

## 시스템 분석 캐시 및 충돌 보호

펌웨어 재정의가 필요한 기기에서는 `services.jar` 분석 캐시를 사용합니다. Vector에 연결되었을 때 유효한 캐시가 없거나 만료된 경우, 앱이 자체 프로세스에서 DexKit을 실행해 `services.jar`를 분석합니다. 비공개 공간 훅 대상은 OS 빌드 및 모듈 버전별로 영구 캐시에 저장되며 `system_server`와 공유됩니다. OS 업데이트 후에는 앱을 한 번 열어 캐시를 갱신하세요.

`system_server` 시작 실패가 반복되면 훅이 자동으로 일시 중지됩니다. **충돌 보호** 섹션에는 현재 시작 안정성 검증 시도 횟수나 훅 일시 중지 상태가 표시되며, 기록이 아직 없거나 읽을 수 없거나 손상된 경우도 구분하여 표시합니다. 시작 안정성을 확인하는 동안(최소 15초, 최대 50초)에는 핫 리로드가 지연됩니다.

Vector에 연결된 상태에서 **충돌 보호 재설정**을 누르면 Root 권한 없이 차단을 해제할 수 있으며, 다음 `system_server` 시작 또는 핫 리로드 시 훅이 다시 실행됩니다. 모듈이나 OS 빌드를 업데이트할 때도 차단이 자동으로 해제됩니다.

## 지원 언어

다음 10개 언어를 지원합니다.

- English / 日本語 / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Android 13 이상의 앱별 언어 설정(`locales_config.xml`)을 지원하므로 Android 시스템 설정에서 앱 단위로 표시 언어를 변경할 수 있습니다.

## 빌드 및 라이선스

빌드 구성은 `minSdk` 35, `targetSdk` 36, `compileSdk` 37.2입니다. JDK 21, Android SDK 37.2, Build Tools 37.0.0 환경에서 `./gradlew :app:assembleDebug :app:lintDebug`를 실행합니다. 서명된 APK 빌드 방법은 [릴리스 안내](releasing.md)를 참고하세요.

배포용 APK는 `arm64-v8a` 전용이며 지원하는 10개 로케일만 포함합니다. R8 코드 축소, 리소스 축소 및 불필요한 메타데이터 제거를 통해 APK 크기를 최소화했으며, JNI 라이브러리는 APK에서 직접 로드할 수 있도록 비압축 상태로 저장됩니다.

이 프로젝트는 [MIT License](../LICENSE)에 따라 배포됩니다. 앱은 Material 3를 채택했으며 지원 기기에서는 Dynamic Color가 자동으로 적용됩니다. **오픈소스 라이선스**에서 앱과 라이브러리의 라이선스를 전체 화면으로 확인하고 본문을 복사할 수 있습니다.

### Samsung에서 Galaxy Store가 보이지 않을 때

One UI 8.5 이상에서 Device Owner를 설정하면 Galaxy Store 아이콘이 숨겨질 수 있습니다. Vector의 Profile Tools 범위에 **Android System**을 추가하고 모듈을 다시 로드한 다음, Profile Tools에서 **Galaxy Store 표시**를 누르세요. 상태가 표시됨으로 바뀌었는지 확인하세요. 이 기능은 실행 아이콘에만 적용되며 Knox의 앱 내부 접근 제한은 별도로 남을 수 있습니다.

## 개발 후원하기

이 프로젝트가 도움이 되었다면 [GitHub Sponsors](https://github.com/sponsors/ryuya0124)를 통해 개발을 후원해 주세요.

[![개발 후원하기](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
