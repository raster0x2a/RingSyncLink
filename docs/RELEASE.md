# ビルドと配布

通常版のアプリ ID は `io.github.raster0x2a.ringsynclink` です。診断版（`jp.ringping.link.inspect`）とは別にインストールされます。通常版の署名には専用の鍵を使います。個人用の中継設定、診断版の署名鍵、署名済み APK はコミットしないでください。

## GitHub Actions

[Android ワークフロー](../.github/workflows/android.yml) はプルリクエストと main への push でデバッグ版と未署名の通常版をビルドし、プロジェクト検査と JVM テストを実行します。署名ジョブは main を選んで手動実行した場合だけ動作します。署名用のランナーでは Gradle やアプリのテストを実行しません。

### 初回設定

1. GitHub の Settings → Environments で `android-release` を作り、デプロイ対象を main ブランチだけに制限します。利用できる場合は承認者も設定してください。
2. **過去に通常版を配布した場合は同じ鍵を用意します。** 新規の通常版で鍵がない場合だけ、リポジトリ外の非公開ディレクトリで次のコマンドを実行します。パスワードは対話入力します。

```sh
keytool -genkeypair -keystore release.p12 -storetype PKCS12 -alias release \
  -keyalg RSA -keysize 4096 -validity 12000 -dname "CN=RingSyncLink"
```

3. 元の PKCS#12 とパスワードを別々の安全な場所にバックアップし、復元できることを確認します。GitHub Secrets は鍵の復旧元には使えません。鍵の別名は `release`、ストアと鍵のパスワードは共通です。
4. 次の値を同じ Environment に登録します。Base64 は暗号化ではありません。値をチャット、Issue、ビルドログに貼らないでください。

| 種別 | 名前 | 内容 |
|---|---|---|
| Secret | `RSL_KEYSTORE_BASE64` | PKCS#12 ファイルを改行なしで Base64 化したもの |
| Secret | `RSL_STORE_PASSWORD` | ストアのパスワード |
| Variable | `RSL_CERT_SHA256` | 公開証明書の SHA-256。16進数で指定し、コロンは省略可 |

GitHub CLI で登録する場合、次の例は Bash と OpenSSL を使います。既存の設定を上書きするため、先にリポジトリと証明書を確認してください。

```bash
set -eo pipefail
repo=raster0x2a/RingSyncLink
keytool -list -v -keystore release.p12 -alias release
fingerprint=$(keytool -exportcert -keystore release.p12 -alias release |
  openssl dgst -sha256 -r | cut -d' ' -f1)
gh variable set RSL_CERT_SHA256 -R "$repo" --env android-release --body "$fingerprint"
openssl base64 -A -in release.p12 | gh secret set RSL_KEYSTORE_BASE64 -R "$repo" --env android-release
gh secret set RSL_STORE_PASSWORD -R "$repo" --env android-release
```

### 署名付き APK の配布

1. 配布前に `app/build.gradle.kts` の versionCode と versionName、[利用ガイド](USER_GUIDE.md) の版を更新します。以前と同じ ID・署名鍵を使用し、versionCode を増やします。
2. 対象コミットと署名関連ファイルへの変更を確認してから、Actions → Android → Run workflow で main を指定します。**署名が成功すると自動でリリースを作成します。**
3. [Releases](https://github.com/raster0x2a/RingSyncLink/releases) で対象バージョンの Assets から APK と `SHA256SUMS` を取得します。
4. ダウンロード先で `sha256sum -c SHA256SUMS` と `apksigner verify --print-certs RingSyncLink-版番号.apk` を実行し、証明書を保管済みのものと照合します。[実機テスト](TEST_PLAN.md) で新規導入と上書き更新を確認します。

配布ジョブは APK のチェックサムと通常版の署名証明書を再検証し、ビルド元のコミットに `v版番号` のタグを作成します。同じ版のリリースがある場合は上書きしません。タグだけがある場合は停止します。再ビルドした APK は Actions の Artifacts に `RingSyncLink-signed-実行番号` として14日間保存されます。通常の push とプルリクエストでは署名も配布も行いません。

## ローカルでの確認

```sh
python3 tools/check-project.py
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease
bash tools/check-jvm.sh
```

Android SDK の場所を `ANDROID_HOME` に設定します。署名スクリプトは上の3つの環境変数と未署名 APK を受け取り、空の作業場所に `dist/` を作ります。既存の出力先には上書きしません。

```sh
bash tools/sign-release.sh app/build/outputs/apk/release/app-release-unsigned.apk
```

公開用ビルドには中継先を含めません。別途 Web 通知を運用する場合は[中継サイトの設定](USER_GUIDE.md#中継サイトの設定)と[データの扱い](PRIVACY.md)を確認してください。
