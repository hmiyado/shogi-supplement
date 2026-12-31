# 利用状況の計測設計（Analytics）

アプリの改善（初回棋譜登録までの転換率把握、画面遷移やタブ操作の傾向把握）のために、匿名化された利用状況を収集する仕組みを定義する。

## 基本方針

- **送信先:** PostHog（US Cloud / `https://us.i.posthog.com`）
- **対象:** iOS の Release ビルドのみ。Debug ビルドおよび Android 版では送信しない
- **開始時点:**
  - 新規利用者: 改訂後の利用規約・プライバシーポリシーへ同意完了したタイミングで有効化し送信を開始する（`choice_source = 'new_consent'`）
  - 既存利用者: 既定でオフ（`choice_source = NULL`）とし、自動では送信しない（設定画面から手動でオン/オフ可能。手動操作時は `'user_on'` / `'user_off'` を記録し、規約へ再同意しても変えない）
- **識別子:** インストールごとに端末内で生成するランダムな UUID v4 のみ。匿名アカウント ID や対局サービス名とは紐付けない
- **IP・地域の非収集:** PostHog プロジェクト設定で `Discard client IP data` を有効化し、さらに全イベントへ `$geoip_disable: true` と `$process_person_profile: false` を付与する
- **オプトアウト:** 設定画面の「データ → 利用状況の送信」をオフにすると、以降の送信を止め（通信中の分は完了する場合がある）、保持していたランダム ID と未送信キューを破棄する
- **差し替え可能性:** アプリ内からは共通ポート `AnalyticsTracker` と型定義 `AnalyticsEvent` のみを呼び出し、送信先固有の変換は `PostHogAnalyticsTransport` に閉じ込める
- **耐障害性:** オフライン時は SQLite キュー（上限 500 件）に溜めて次回起動・フォアグラウンド復帰時に再送する。送信失敗や例外は握りつぶし、アプリ本体の操作に影響させない

## 送らない情報

以下は型定義および実装上、送信対象に含めない。

- 棋譜の内容（KIF テキスト・指し手・評価値）
- 対局者名・ファイル名・メモ
- アカウント ID・引き継ぎコード
- 広告識別子・IP アドレス・おおよその地域（GeoIP）
- 引き継ぎコードによる復元処理（新規棋譜登録として数えない）

## 計測イベント一覧

各イベントには再送時の重複を除くためのランダムな UUID（`uuid`）と発生時刻を付ける。

全イベントに共通プロパティとして `platform`（`ios`）、`app_version`、`$process_person_profile: false`、`$geoip_disable: true` を付与する。

| イベント名 | 型（`AnalyticsEvent`） | 主なプロパティ | 目的 |
|---|---|---|---|
| `app_opened` | `AppOpened` | なし | 同意済み利用者の起動回数の把握 |
| `terms_accepted` | `TermsAccepted` | `with_account` (`true`/`false`) | 規約同意の到達数とアカウント作成選択比の把握 |
| `$screen` | `ScreenViewed` | `$screen_name` | 画面表示と画面遷移パス（User Paths）の把握 |
| `tab_selected` | `TabSelected` | `screen`, `tab` | ルートタブ・画面内タブ切替など画面遷移を伴わない操作の把握 |
| `ui_action` | `ActionPerformed` | `action`, `screen`, `target` | 棋譜追加の入口選択や主要カード操作など主要アクションの把握 |
| `kifu_import_started` | `KifuImportStarted` | `source` (`file`/`clipboard`/`manual`/`share`) | 棋譜取り込み開始数と取込元の内訳の把握 |
| `kifu_import_failed` | `KifuImportFailed` | `source`, `reason` (`empty`/`invalid`/`save_failed`) | 取り込み失敗の原因と離脱点の把握 |
| `kifu_saved` | `KifuSaved` | `source`, `is_first_kifu` (`true`/`false`) | 棋譜保存（初回コンバージョン含む）の到達数の把握 |

## ビルド設定

`app/local.properties` に以下を設定すると、iOS Release ビルド時に `PostHogConfig.properties` としてバンドルされる（未設定時および Debug ビルドでは空になり送信されない）。

- `POSTHOG_API_KEY`: PostHog の Project token（`phc_...`）
- `POSTHOG_HOST`: `https://us.i.posthog.com`
