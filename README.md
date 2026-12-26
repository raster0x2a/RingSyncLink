<h1 align="center">
  <img src="docs/images/ringsynclink.svg" alt="" width="88" height="88"><br>
  RingSyncLink
</h1>

<p align="center">
  <strong>スマホはポケットに。大事な通知は指先に。</strong>
</p>

<p align="center">
  <a href="https://github.com/raster0x2a/RingSyncLink/releases"><strong>APK の配布ページ</strong></a>
  · <a href="docs/USER_GUIDE.md">利用ガイド</a>
  · Android 13 以降
</p>

RingSyncLink は、LuckRing 系スマートリングのための非公式 Android アプリです。画面を消している間もリングとの接続を保ち、選んだアプリの通知や電話の着信を振動で知らせます。アカウント登録は不要です。

An unofficial Android companion for LuckRing smart rings. Choose which apps reach your finger, set a vibration pattern for each, and schedule silent alarms.

<p align="center">
  <img src="docs/images/vibrations.svg" width="680" alt="設定例。メールは1回、メッセージは2回、カレンダーは3回振動">
</p>

<p align="center">
  <strong>振動の回数で、どのアプリから届いたか分かります。</strong><br>
  アプリごとに 1〜5 回、振動の間隔は 1.3 / 1.8 / 2.5 / 3 秒から選べます。
</p>

## 最初の振動まで

Bluetooth Low Energy に対応した Android 13 以降のスマートフォンとリングを用意します。開発には **K100** を使用しています。機種やファームウェアによる違いは[対応状況](docs/DEVICE_CAPABILITIES.md)をご覧ください。

1. [Releases](https://github.com/raster0x2a/RingSyncLink/releases) の **Assets** にある `.apk` を端末で開いてインストールします。APK が未配布の場合は[ソースからビルド](#ソースからビルド)できます。
2. 純正アプリなど、同じリングに接続している他のアプリを停止します。Android のペアリングは残してください。
3. RingSyncLink の **リングを選ぶ** を押し、「付近のデバイス」を許可して自分のリングを選びます。
4. 「接続済み」と表示されたら、ホームで **1回振動** を押します。指先に振動が届けば接続完了です。

> [!NOTE]
> 通常版と診断版は別アプリです。移行する場合は、診断版の「設定」→「バックアップと書き出し」で設定を保存し、接続を停止してから通常版を開いてください。

## メッセージが届いたら、2回振動させる

1. 「通知」→ **アプリを選ぶ** でメッセージアプリにチェックを入れ、保存します。
2. **アプリ別の振動設定** で、そのアプリの振動を「2回」にします。
3. **通知へのアクセス設定** を開き、Android で RingSyncLink に通知へのアクセスを許可します。
4. アプリに戻り **通知転送を開始** を押します。「転送中」になったら画面を消し、別の端末からメッセージを送って試せます。

振動しないときは、接続ログで通知が対象外になった理由を確認できます。初期設定では、おやすみモードなどで制限された通知や低い重要度の通知を除外し、短時間に続く通知をまとめます。

## ほかにできること

| こんなとき | 使う機能 |
| --- | --- |
| 会議の終わりにそっと気付きたい | 振動タイマーや曜日別のアラームを設定できます。 |
| スマホを置いて席を離れた | 接続が切れると自動で再接続を試みます。接続履歴で切断回数や未接続時間も確認できます。 |
| リングをどこかに置き忘れた | 接続中ならホームから振動させて探せます。 |
| 日々の記録を見返したい | 歩数や電池残量の推移を確認し、記録を CSV に書き出せます。 |

アラームはスマートフォンから振動を送るため、切断時や省電力設定によっては届かないことがあります。電池残量、睡眠履歴、SpO₂ は取得できない場合があります。測定値は参考値です。手首の動きによる動画操作や LED 点滅も実験中です。

## プライバシー

Android の通知アクセス権限は、転送対象に選んでいないアプリの通知にも及びます。RingSyncLink は通知本文、発信者名、電話番号をログに記録しません。アプリ通知と電話着信の転送はスマートフォンとリングの間で完結します。

Web 通知は任意で、初期状態ではオフです。標準ビルドに中継先は含まれません。[データの扱い](docs/PRIVACY.md)と[中継サイトの設定](docs/USER_GUIDE.md#中継サイトの設定)もご覧ください。

## ソースからビルド

JDK 17、Android SDK Platform 35、Build Tools 35.0.0 を用意し、リポジトリのルートで実行します。

```sh
./gradlew :app:assembleDebug
```

Windows では `gradlew.bat :app:assembleDebug` を使用します。出力先は `app/build/outputs/apk/debug/app-debug.apk` です。

[署名と配布](docs/RELEASE.md) · [実機テスト](docs/TEST_PLAN.md) · [開発計画](docs/ROADMAP.md)

不具合は [Issues](https://github.com/raster0x2a/RingSyncLink/issues) に機種、Android とアプリのバージョン、再現手順を添えて報告してください。Bluetooth アドレス、送信用 URL、通知内容、健康記録は投稿しないでください。（ただしすべてのIssueに対応できるとは限りません。）
