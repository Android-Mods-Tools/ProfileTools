# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

日本語 · [English](README.en.md) · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

Profile Tools は、端末のポリシーで隠れているプロファイルやユーザーの作成項目を使えるようにするアプリです。

| 項目 | 対象 | 作成する場所 |
| --- | --- | --- |
| 仕事用プロファイル | 対応するAndroid端末 | Island・Shelterなど |
| プライベートスペース | Samsung以外の対応端末 | Androidの設定 |
| セキュリティフォルダ | Samsung端末 | Samsungのセキュリティフォルダ |
| Galaxy Storeの表示 | One UI 8.5以降のSamsung端末 | Profile Toolsの「Galaxy Store」 |
| 追加ユーザー | 対応するAndroid端末 | Androidの設定 |

## 利用条件

- Android 15以降の64ビットARM端末
- メインユーザーのDevice OwnerがDhizuku
- アプリに付与できるRoot権限
- SamsungのセキュリティフォルダやGalaxy Store、またはメーカー固有のプライベートスペース制限を扱う場合は、libxposed API 102対応のVector

[GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases)から署名済みAPKを入手できます。[Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager)からのインストール・更新にも対応しています。

## 使い方

1. 端末のメインユーザーでProfile Toolsを開き、Root権限を許可します。
2. 「状態を確認」を押し、使いたい項目の「許可」を押します。
3. 仕事用プロファイルはIsland・Shelterなどで、追加ユーザーやプライベートスペースはAndroidの設定で作成します。

### Samsungのセキュリティフォルダ

1. VectorでProfile Toolsを有効にし、対象アプリに「セキュリティフォルダ」を追加します。
2. Profile Toolsの「セキュリティフォルダ」で「許可」を押します。設定の反映後、セキュリティフォルダのアプリだけが自動で再起動します。
3. 「セキュリティフォルダを開く」を押し、画面に従って作成します。作成後はProfile Toolsに「セキュリティフォルダ作成済み」と表示されます。

初回に「セキュリティポリシーによって制限されています」と表示された場合は、Vectorの対象アプリを確認し、セキュリティフォルダを閉じて開き直してください。Vectorのフックは、既に起動しているアプリには反映されません。

Samsung端末ではAndroidのプライベートスペース項目を表示しません。このアプリが解除するのはセキュリティフォルダアプリの作成前チェックです。Samsung Knox側のすべての制限を解除するものではありません。

### SamsungのGalaxy Storeが消えた場合

[Samsungの案内](https://docs.samsungknox.com/admin/knox-platform-for-enterprise/knox-service-plugin/kbas/kba-1910-galaxy-store-app-not-visible-on-managed-devices-running-one-ui-8-5/)のとおり、One UI 8.5以降ではDevice Ownerを設定した端末のGalaxy Storeアイコンが自動的に隠れる場合があります。VectorでProfile Toolsの対象に「Androidシステム」を追加し、モジュールを再読み込みしてください。Profile Toolsの「Galaxy Storeを表示」を押すと、Galaxy Storeの起動口が再び隠されるのを防ぎ、アイコンを有効にします。状態欄で「表示されています」と確認してください。

この設定はGalaxy Storeのアイコンを対象とします。Knoxがアプリ内の利用を別に制限する場合があります。「元に戻す」で元の非表示状態に戻せます。Vectorが接続していない場合やフックがまだ読み込まれていない場合は、画面に理由を表示します。

### 一部の端末でプライベートスペースが見つからない場合

VectorでProfile Toolsを有効にし、対象に「Androidシステム」を追加してください。OS更新後はProfile Toolsを一度開き、状態を確認してください。

## データについて

AndroidやSamsungが制限を再適用すると、作成済みのプライベートスペースやセキュリティフォルダが削除される可能性があります。大切なデータは別の場所にもバックアップしてください。データ保護のため、スペースやフォルダが存在する間はその項目の「元に戻す」を押せません。

再起動後、一時Rootがまだ使えない場合は、前回「許可」した設定の再適用をRootが戻ってから試みます。設定画面の「許可」は変更を保存した状態、「作成済み」は端末に実際のスペースやフォルダがある状態を表します。

## 対応言語とライセンス

アプリは日本語・英語・韓国語・簡体字中国語・繁体字中国語・ロシア語・ブラジルポルトガル語・インドネシア語・トルコ語・スペイン語に対応しています。端末の「アプリの言語」から切り替えられます。

本プロジェクトは[MIT License](LICENSE)で公開しています。ビルドや署名の方法は[リリース手順](docs/releasing.md)を参照してください。

[GitHub Sponsors](https://github.com/sponsors/ryuya0124)で開発を支援できます。
