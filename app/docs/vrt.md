# VRT（画面のスクリーンショット比較）の回し方

Roborazziで画面を描画し、`androidApp/src/test/snapshots/` の画像と比較する。

## 開発ループでは変更に関係する画面だけ流す

全件は30〜70分かかり、テストJVMがOOMしやすい。**変更した画面のテストクラスだけ**を指定する。

```sh
cd app
./gradlew :androidApp:verifyRoborazziDebug --tests "*ReportViewer*"
```

画面と対応するテストクラスは `androidApp/src/test/kotlin/**/…ScreenshotTest.kt` にある。
どれが関係するか迷ったら、変更したComposable名でテストを検索する。

意図した見た目の変更は、手元で仮記録して差分を目視する。

```sh
./gradlew :androidApp:recordRoborazziDebug --tests "*ReportViewer*"
git diff --stat androidApp/src/test/snapshots
```

**記録し直したら、変更したつもりのない画像が混ざっていないか必ず確認する**
（描画のゆらぎで無関係な画像が書き換わることがある。その場合は `git checkout` で戻す）。

## 期待画像は Ubuntu CI の描画を基準にする

盤の木目や半透明の塗りは、同じコードでも環境によって色にわずかな差が出る。
手元と CI で結果が異なる場合は、次の手順で期待画像を確定する。

1. 対象コミットの VRT 実行を GitHub Actions で開き、失敗した各シャードの
   `vrt-comparison-shard-*` を取得する（保存期間は7日）。
2. `outputs/roborazzi/*_compare.png` で旧画像・差分・実画像を確認する。
   駒の位置や文字、レイアウトに意図しない変化があれば更新を止める。
3. 確認した `*_actual.png` だけを、末尾の `_actual` を外して
   `androidApp/src/test/snapshots/` の対応する PNG にコピーする。
   環境差が疑われる場合は、同じコミットの別実行でも実画像が一致するか確認する。
4. 変更ファイルを確認し、PR の VRT で全シャードの成功を確認する。

## 全件はCIに任せる

`.github/workflows/vrt.yml` がPull Requestで全件を検証する。失敗時は比較画像
（期待・実際・差分）が成果物として残るので、そこで回帰かどうかを判断する。

手元で全件を流したいときは、CIと同じコマンドを使う。

```sh
./gradlew :androidApp:verifyRoborazziDebug
```

## goldenを追加するとき

テストJVMのメモリは画像の枚数に比例して逼迫する。追加後に一括実行がOOMで落ちるように
なったら、`androidApp/build.gradle.kts` の `maxHeapSize` と `setForkEvery` を見直す。

## UIカタログを確認するとき

goldenを画面・表示条件・テスト元と一緒に一覧できる自己完結HTMLを生成する。
画像はHTMLへ埋め込まれるため、生成後はファイル単体でブラウザから開ける。
各画像のメタデータは同じbasenameのJSONとして画像の隣に置く。

```text
home_empty.png
home_empty.json
```

JSONには`kind`・`category`・`screen`・`state`と、それぞれの表示ラベルを指定する。
画像に対応するJSONがない場合、カタログ生成は失敗して追加漏れを知らせる。

```json
{
  "kind": "screen",
  "kindLabel": "画面（Screen）",
  "category": "home",
  "categoryLabel": "ホーム",
  "screen": "home",
  "screenLabel": "ホーム",
  "state": "empty",
  "stateLabel": "棋譜なし"
}
```

```sh
./gradlew :androidApp:generateUiCatalog
open androidApp/build/ui-catalog/index.html
```

`recordRoborazziDebug`を実行した場合も、完了後に同じカタログが自動更新される。

カタログの「画面遷移図を開く」には、共通の `NavigationMachine.transitions` から生成した
HTMLを埋め込む。ドラッグで移動、タッチまたはトラックパッドのピンチで拡縮できる。拡大率は20〜200%でスライダーと連動する。1枚の図に4つの機能枠を置き、枠内は左から右へ配置する。「全体を表示」で表示範囲に合わせられる。画面を選ぶと接続する矢印と遷移一覧を絞り込める。
戻る・再試行・エラーの遷移はチェックボックスで表示する。同じ画面間の複数操作は矢印をまとめ、一覧には個別に表示する。
図だけを生成する場合は `./gradlew :application:generateNavigationDiagram` を実行し、
`androidApp/build/navigation-diagram/index.html` を開く。
対象と追加方法は [画面遷移の設計](../../docs/navigation.md) を参照。

**スピナーなど終わらないアニメーションを含む状態は `createComposeRule` で撮る**
（`GameRestoreScreenScreenshotTest` や `ReportViewerScreenshotTest.captureViaComposeRule` が例）。
ラムダ版の `captureRoboImage { }` はメインルーパーがidleになるまで待つため、
終わらないアニメーションがあるとテストが停止したまま戻らない。
