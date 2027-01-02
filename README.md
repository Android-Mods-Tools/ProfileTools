# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

日本語 · [English](README.en.md) · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

Profile Tools は、メインユーザーの Device Owner が Dhizuku の端末で、仕事用プロファイル（Island・Shelter）、プライベートスペース、追加ユーザーの作成を許可します。

Android 15（API 35）以降の `arm64-v8a` 端末と Root 権限が必要です。[GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases) の署名済み APK または [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager) からインストール・更新できます。

## 使い方

**プライベートスペースには重要なデータを保存しないでください。** 起動直後に Android が制限を再適用すると、Root が使えるようになる前にプライベートスペースとそのデータが削除されることがあります。既存のプライベートスペースを保護するため、スペースがある間はその項目の「元に戻す」を実行できません。

1. メインユーザーでアプリを開き、Root アクセスを許可します。
2. 使いたい項目の「許可」を押します。
3. 仕事用プロファイルは Island または Shelter で、プライベートスペースと通常ユーザーは Android の設定で作成します。

一部の端末では、メーカー設定でもプライベートスペースが無効になっています。アプリがこの制限を検出した場合は、libxposed API 102 対応の Vector で Profile Tools を有効にし、「Androidシステム」をスコープに追加してください。初回は Vector がモジュールを読み込んだ後に設定が反映されます。

アプリの起動時と画面に戻ったときに状態を確認します。端末の再起動後に Root がまだ使えない場合は、前回許可した項目だけを間隔を空けて再試行します。

## システム解析キャッシュとクラッシュ保護

メーカー設定の変更が必要な端末で、Vector 接続時に有効なキャッシュがなければ、アプリ側で DexKit を使って `services.jar` を解析します。プライベートスペースのフック対象を OS ビルドとモジュールバージョンごとに永続キャッシュし、`system_server` と共有します。OS 更新後はアプリを一度開いてキャッシュを更新してください。

`system_server` の起動が連続して失敗すると、フックを自動停止します。「クラッシュ保護」には起動確認中の試行回数やフックの停止状態が表示されます。記録が未作成の場合や読み取りに失敗した場合も区別して表示します。起動確認中（最短 15 秒、最長 50 秒）はホットリロードを延期します。

Vector に接続中に「クラッシュ保護を解除」を押すと、次回の `system_server` 起動またはホットリロードでフックが再開します。この操作に Root 権限は不要です。モジュールまたは OS ビルドの更新時にもブロックは自動で解除されます。

## 対応言語

次の 10 言語に対応しています。

- English / 日本語 / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Android 13 以降の OS「アプリの言語」設定（`locales_config.xml`）に対応しており、端末のシステム設定からアプリ単位で表示言語を変更できます。

## ビルド・ライセンス

ビルド設定は `minSdk` 35、`targetSdk` 36、`compileSdk` 37.2 です。JDK 21、Android SDK 37.2、Build Tools 37.0.0 で `./gradlew :app:assembleDebug :app:lintDebug` を実行します。署名済み APK の作成方法は[リリース手順](docs/releasing.md)を参照してください。

配布 APK は `arm64-v8a` 専用で、収録ロケールは対応する 10 言語のみです。R8 によるコード縮小とリソース縮小を有効にし、不要なメタデータを除外して軽量化しています。JNI ライブラリは APK から直接読み込めるように非圧縮で格納します。

本プロジェクトは [MIT License](LICENSE) で公開しています。アプリは Material 3 を採用し、対応端末では Dynamic Color を自動適用します。「オープンソースライセンス」からアプリとライブラリのライセンスを全画面で表示し、本文をコピーできます。

## 開発を応援する

このプロジェクトが役に立ったら、[GitHub Sponsors](https://github.com/sponsors/ryuya0124) で開発を応援していただけるとうれしいです。

[![開発を応援する](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
