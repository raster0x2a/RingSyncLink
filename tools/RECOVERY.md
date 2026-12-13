# 診断版を再ビルドする

Linux x86_64 と JDK 17、bash、Python 3、cryptography、zip、unzip、tar が必要です。GitHub のチェックアウト名を RingSyncLink とし、以下はその親ディレクトリで実行します。秘密の２ファイルはリポジトリに置かず、共有しないでください。復元先に同名ファイルがあると停止するため、新しい作業場所を使います。

1. RingSyncLink-toolchain-linux-x64.tar.gz を用意します。通常版のコンパイルと JVM テストにはこれだけで足ります。
2. 診断版の署名時だけ RingSyncLink-private.zip と RingSyncLink-recovery-key.zip を本人の保管先から取得します。両方が揃うと署名できます。
3. 元の中継先と署名を維持してビルドします。

```sh
umask 077
tar xzf RingSyncLink-toolchain-linux-x64.tar.gz
bash RingSyncLink/tools/build.sh test
unzip RingSyncLink-private.zip
unzip RingSyncLink-recovery-key.zip
python3 build/recovery.py restore
bash RingSyncLink/tools/build.sh diagnostics
```

出力は親ディレクトリの APK と ZIP です。配布するのは APK を１つだけ含む ZIP です。鍵、パスワード、中継先、復旧用ファイル、SDK を配布物や Git に含めないでください。手作業で署名鍵を作り直すと既存の診断版に上書きできません。診断用の鍵を一般公開版に流用しないでください。

ビルドは毎回空の一時ディレクトリを使用します。診断版では既存端末との互換性のためパッケージとコンポーネント名を一時コピー内で変換します。通常版と診断版で同じテストを実行し、署名後にアプリ ID、ラベル、証明書、設定した中継先、ZIP の整合性を確認します。新しい APK の配布時は app/build.gradle.kts の versionCode と versionName を更新します。

## 再確認

- 保管したツールチェーンの SHA-256 は `f34abf9c31c5c1d9ecc1c405c99b267aad82ad8b6a8f6c80454d1b4f1a3301d0` です。
- リポジトリ直下で `bash tools/simulate.sh` を実行すると、実際の履歴・タイマーコードを模擬時計、メモリ上の保存領域、模擬アラームで確認します。実機、署名鍵、中継先は不要です。Androidのプロセス管理、ディスクへの書き込み完了、Doze中の配信やBLEは検証対象外です。
- 0.21.0 診断版の配布 APK の SHA-256 は `13e52db84b5bddf1ff67b0df582b3af58d376660a3e5ec771fd1293de10121ae` です。再ビルド時はタイムスタンプ等により変わるため、上書き互換性は証明書とIDで確認します。

## 不具合が起きた場合

設定や記録を残すため、最初にログをコピーしてください。タイマーは解除、接続履歴は保存オフにできます。保存オフ時は履歴が削除されるため、先に履歴をコピーしてください。

接続履歴を残してタイマーの変更だけを戻す場合は、タイマーを解除してから、0.20.0 のコミット `6c423bb08d0313d67853941bbff83f08ea40153e` を別の作業ディレクトリでチェックアウトします。インストール済みの版より大きい未使用の versionCode と新しい修正版の versionName を設定し、同じ診断版用の鍵と中継設定で再ビルドします。古い配布 APK をそのまま使う手順ではありません。実機での切り戻しは未確認です。
