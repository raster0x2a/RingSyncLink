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
