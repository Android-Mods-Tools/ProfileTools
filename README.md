# Profile Tools

日本語 · [English](README.en.md)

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

Vector 接続時に有効なキャッシュがなければ、アプリ側で DexKit を使って `services.jar` を解析します。プライベートスペースのフック対象を OS ビルドとモジュールバージョンごとに永続キャッシュし、`system_server` と共有します。OS 更新後はアプリを一度開いてキャッシュを更新してください。

`system_server` の起動が連続して失敗すると、フックを自動停止します。アプリの「クラッシュ保護」には、現在の状態が「未確認」「正常（保護待機中）」「起動安定を確認中」「クラッシュ保護によりフック停止中」「解除予約済み」のいずれかで表示されます。

Vector に接続中に「クラッシュ保護を解除」を押すと、次回の `system_server` 起動またはホットリロードでフックが再開します。この操作に Root 権限は不要です。モジュールまたは OS ビルドの更新時にもブロックは自動で解除されます。

## ビルド・ライセンス

ソースのバージョンは 0.2.13 です（`minSdk` 35、`targetSdk` 36、`compileSdk` 37.2）。JDK 21、Android SDK 37.2、Build Tools 37.0.0 で `./gradlew :app:assembleDebug :app:lintDebug` を実行します。署名済み APK の作成方法は[リリース手順](docs/releasing.md)を参照してください。

配布 APK は `arm64-v8a` 専用で、ロケールは日本語と英語のみです。R8 によるコード縮小とリソース縮小を有効にし、不要なメタデータを除外して軽量化しています。JNI ライブラリは APK から直接読み込めるように非圧縮で格納します。

本プロジェクトは [MIT License](LICENSE) で公開しています。アプリは Material 3 を採用し、対応端末では Dynamic Color を自動適用します。「オープンソースライセンス」からアプリとライブラリのライセンスを全画面で表示し、本文をコピーできます。
