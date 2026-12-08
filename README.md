# Profile Tools

日本語 · [English](README.en.md)

[GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases)

DhizukuをDevice OwnerにしたAndroid端末で、IslandやShelterの仕事用プロファイル、プライベートスペース、追加ユーザーの作成を許可できます。Android 15（API 35）以降とRoot権限が必要です。

## 使い方

1. メインユーザーでアプリを開き、Rootアクセスを許可します。
2. 使いたい項目の「許可」を押します。
3. 仕事用はIslandやShelter、プライベートスペースと通常ユーザーはAndroidの設定で作成します。

一部の端末はメーカー設定でもプライベートスペースを無効にしています。アプリがその設定を検出した場合は、libxposed API 102対応のVectorでProfile Toolsを有効にし、「Androidシステム」をスコープに追加してください。初回はVectorがモジュールを読み込んだ後に設定が反映されます。

起動時と画面に戻ったときに状態を確認します。端末再起動後にRootが使えない場合は、前回許可した項目だけを間隔を空けて再試行します。

**プライベートスペースには重要なデータを保存しないでください。** Androidが起動の早い段階で制限を付け直すと、Rootが戻る前にスペースとデータを削除することがあります。復元操作も、プライベートスペースが既にある場合は中止します。

## システム解析キャッシュとクラッシュ保護

- **`services.jar` の動的解析とキャッシュ**: Vector接続時にアプリ側でシステムフレームワーク（`services.jar`）の対象を解析し、OSビルドとモジュールバージョンごとに永続キャッシュして共有します。OS更新後はアプリを一度開いてキャッシュを更新してください。
- **クラッシュ保護**: `system_server` の起動時に連続失敗を検知すると、フレームワーク側のフックを自動停止します。モジュールまたはOSビルドの更新時に自動解除されるほか、アプリ画面の「クラッシュ保護を解除」からRoot権限なしで手動解除できます（次回の `system_server` 起動またはホットリロードで反映）。

## ビルド・ライセンス

Android SDK 37.2とJDK 21で `./gradlew :app:assembleDebug :app:lintDebug` を実行します。配布ビルド手順は[リリース手順](docs/releasing.md)を参照してください。本プロジェクトは[MIT License](LICENSE)です。
