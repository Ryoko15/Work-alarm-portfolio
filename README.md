# 出勤アラーム（公開版）

トラックドライバーの「明日の出勤時刻」から、起床・出発・就寝の時刻を逆算して、アラームまで自動でセットする Android アプリです。
スマートフォンのホーム画面ウィジェットと、Pixel Watch（Wear OS）のタイルから使えます。

職場の困りごとを解決するために、個人で作っています（試作・実機検証中）。

## 公開している範囲について

実際に配車を受け取る部分は、このリポジトリには含めていません。

代わりに、架空の配車を返す見本（[SampleDutySource.kt](app/src/main/java/io/github/ryoko15/shukkinalarm/portal/SampleDutySource.kt)）を入れてあります。
車番・荷主・届け先はすべて実在しない名前です。アプリはこの見本データでそのまま動きます。

配車の受け取り口は [DutySource](app/src/main/java/io/github/ryoko15/shukkinalarm/portal/DutySource.kt) という型にまとめてあり、
アラーム・ウィジェット・ウォッチの側は、配車がどこから来たかを知らずに動く作りです。

## できること

| 機能 | 内容 |
|---|---|
| 配車の取得と自動セット | ボタン1つで明日の配車を受け取り、荷主から荷物の種類を判定して、アラームを自動でセットする |
| 逆算 | 出勤時刻から、荷物ごとの準備時間・通勤時間・睡眠時間をさかのぼって、起床・出発・就寝の目安を出す |
| 天気と警告 | 起床する日の天気と、濃霧・路面凍結・荒天など運行に影響する条件を表示する（[Open-Meteo](https://open-meteo.com/) を使用） |
| 毎日の動作確認 | 無音のテストアラームで、アラームが確実に鳴るかを毎日自動で点検し、問題があれば通知する |
| アラームの設定 | 時刻・本数・音量・音（端末の音や手持ちの音楽ファイル）を1本ずつ変えられる |
| ウォッチ連携 | ウォッチのタイルに配車を表示し、ウォッチからスマホへ取得を頼める |

## 作りの概要

```
[ウィジェット / アプリの画面 / ウォッチのタイル]
        │ 取得ボタン
        ▼
FetchShiftWorker（WorkManager で画面の裏側で動く）
        │
        ├─ ShiftFetcher … 連打・暴走の対策（間隔と1日の上限）、稼働日の確認
        │      └─ DutySource … 配車の受け取り口（公開版は SampleDutySource）
        │
        ├─ AutoArmPlanner … 荷主→荷物の判定、セットしてよいかの判断（純粋なロジック）
        ├─ WakeTimeCalculator … 起床・出発・就寝の逆算（純粋なロジック）
        └─ AlarmScheduler … 端末の目覚まし機能（AlarmManager.setAlarmClock）に登録
```

- 目覚まし機能（`setAlarmClock`）を使うので、節電中（Doze）でも時刻どおりに鳴ります。
- 判断や計算の部分は Android に依存しない形に分けてあり、単体テストで確かめています（`app/src/test/`）。
- プッシュのたびに GitHub Actions でテストとビルドを実行しています（[build.yml](.github/workflows/build.yml)）。
- 秘密の値の混入チェック（gitleaks）と、部品の脆弱性の見張り（Dependabot）を入れています。

| 項目 | 使用技術 |
|---|---|
| 言語 | Kotlin |
| 画面 | Jetpack Compose（アプリ）、RemoteViews（ウィジェット）、Wear Tiles（ウォッチ） |
| 保存 | DataStore、kotlinx.serialization |
| 裏側の処理 | WorkManager |
| ウォッチ連携 | Wearable Data Layer |
| 自動検査 | JUnit、GitHub Actions |

## ビルドのしかた

JDK 21 と Android SDK が必要です。

```sh
./gradlew test           # 単体テスト
./gradlew assembleDebug  # スマホ用とウォッチ用の APK を作る
```

## フォルダの構成

| フォルダ | 中身 |
|---|---|
| `app/` | スマホのアプリ（画面・ウィジェット・アラーム・天気・取得の流れ） |
| `wear/` | ウォッチのアプリ（タイルと詳細画面） |
