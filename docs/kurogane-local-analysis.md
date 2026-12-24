# KuroganeのiOS端末解析

## 通常の棋譜解析（2026-12-24）

Kurogane同梱版では、新規棋譜の取込・解析再開・未解析一覧からの実行で端末内のKuroganeを使う。通常解析のための匿名サインインは行わない。復元待ちも含め方式が決まっている棋譜は、再解析時にもその方式を維持する。異なる方式への自動フォールバックや既存データの一括変換は行わない。旧版との同期互換性が確保できるまで、方式2の棋譜は端末内にのみ保存する。検討・ドリルの追加探索は従来の経路を維持する。

[互換性検証](verification/kurogane-game-compatibility.md)の固定案を採用。c5d8d76、つようら王11 micro、FV_SCALE 24、VerifyMate有効、定跡なし、40万ノード、1スレッド、128 MB、MultiPV 2。各局面で探索を初期化し初手からの履歴を渡す。途中表示と保存時の通常の悪手判定は375cp以上の損失、着手前±950cp以内、着手後に不利が条件。詰みと最善手の扱い、推定棋力の特徴量と係数は従来通り。

### ビルド

XcodeとXcodeGen、既存のiOSビルド依存物を用意する。初回はリポジトリのルートで次を実行する。独立したKuroganeリポジトリから固定リビジョンを取り出し、nn.binとprogress.binのSHA-256を照合する。出力先の `app/iosApp/build/kurogane` は新規作成する。

```sh
python3 tools/prepare_kurogane_ios.py --repo kurogane --micro "$MICRO_DIR"
cd app/iosApp
xcodegen generate --spec project-kurogane.yml
```

`iosApp-Engineless` スキームの `Debug-Engineless` で起動する。通常版へ戻すときは `xcodegen generate --spec project.yml` で再生成する。同梱版は開発検証用。配布用のプロジェクト生成とアーカイブには従来の `project.yml` を使う。

## 初期調査

2026-12-23。アプリ a31f96d5 を基にした作業ツリーと独立リポジトリ Kurogane 1e6b832 の静的調査。採用・課金・配布は未決定。以下の行番号は調査時点。

最初の試作は検討の単一局面に限定し、永続化・同期・ドリル・統計を変えない。次に隔離したデータで通常解析を比較する。特に詰みの手数と検証状態が既存形式に合わない。通常解析の置換を先行すると、過去と同じ意味で「詰みの見逃し」を集計できなくなる。

## 1. 経路を分ける

| 用途 | 現行の根拠 | 試作での扱い |
|---|---|---|
| 棋譜全体 | IosMainController.kt 719、827–868。認証基盤・URLあり、アカウント辞退なしならサーバーを優先。429や通信障害時はWASM、426では切り替えない。サーバー無効時だけ同梱版を優先 | 既存経路を維持。比較実験は別の入口から実行し、通常の保存処理に渡さない |
| 検討 | 同 235–290。ENGINE_LINKED が真ならネイティブを先に返す。偽ならWASMを使い、条件によりサーバーへ切替 | 開発用の検討ファクトリでのみKuroganeを選ぶ。失敗を記録し、自動送信しない |
| 定跡 | 同 226–228。検討用ファクトリを参照 | 呼び出し元を分け、定跡は従来条件で回帰確認 |
| ドリル | EngineInvariants.kt の二次判定は通常解析と同条件 | 元の解析条件を再現できない問題で別AIによる誤答確定を避ける。条件不明時は現行処理を維持 |

ENGINE_LINKED の変更だけでは通常解析がローカル優先にならず、逆に定跡へ影響する。将来は実行可否・利用者が選んだ送信範囲・解析条件を別々に扱う。端末限定なら認証待ち、解析API、クラウドへの自動切替を経由しない。棋譜同期や診断送信は別経路なので、通信記録を確認するまで完全オフラインとは扱わない。

サーバーでのAI選択や高負荷の一括解析は追加候補。比較用の結果は統計に自動採用しない。価格検討には完了局あたりCPU秒、再試行率、ピーク同時数、転送費、保存費を実測する。既存契約の提供範囲は維持する前提で試算する。

## 2. 同梱物と初期化

- [旧iOS構成](ios-engine-startup.md) と app/iosApp/project.yml の通常構成は旧エンジンを強制リンクする。Release-Engineless の単純解除は避ける。専用構成でKotlin/Nativeのcinterop、Xcodeのリンク設定、評価データのコピーを揃える。構成切替時はSharedUiの出力を分離し、両方向でクリーンビルドと差分ビルドを比較する。
- Kurogane の engine/ios/build_ios_xcframework.sh は micro 専用の静的ライブラリを作る。実機arm64とシミュレータを別々に確認。探索・df-pn・評価実装の来歴、リンクマップ、配布アーカイブ内のライブラリとリソースを照合する。旧探索コード・不要な評価データ・定跡の混入があれば出荷しない。
- [配布元の発表](https://yaneuraou.yaneu.com/2026/10/14/tsuyou-11-mini-micro-released-under-mit-license/) は評価パラメーターについてのもの。[先行調査](issue111-engine-migration-assessment.md) と [microのファイル別ハッシュ](engine-evaluation-match-2026-10-15.md) を参照。配布アーカイブの許諾原文と著作権表示を確認し、対象ファイルとともに記録・同梱する。過去の比較用バイナリは流用しない。実際の配布物の照合は未実施。

### C APIの疎通手順

engine/cpp/c_api.cpp でハンドルを作り、出力コールバックを登録。下記は順番に送るコマンド例。評価ディレクトリはバンドル内の実パスに置換する。初期値は比較用の仮設定。

```text
usi
setoption name EvalType value tsuyoura_micro
setoption name EvalDir value <評価ディレクトリ>
setoption name FV_SCALE value 24
setoption name Threads value 1
setoption name USI_Hash value 128
setoption name OwnBook value false
setoption name MultiPV value 3
isready
usinewgame
position startpos moves 7g7f 3c3d
go nodes 400000
```

1. usiok 後に設定。nn.bin と progress.bin の両方を照合し、評価器名、loaded Tsuyoura-ou 11 micro の応答、FV_SCALE の応答、readyok を順に確認する。usi.hpp 1754–1756 の isready はスレッド準備だけで応答する。読込失敗時も readyok だけで進めない。片方の欠落・破損・再読込失敗時はいずれもハンドルを破棄する。
2. go は同期呼び出し。専用ワーカーに直列化し、コールバックの文字列は直ちにコピーする。キャンセルは同じ待ち行列に stop を積まず、寿命を保護した別経路から kurogane_stop を呼ぶ。探索開始時のフラグ初期化（usi.hpp 824）で停止が消える競合に備え、開始前は要求破棄、開始直後は完了まで停止を再確認する。古い世代の応答は採用しない。
3. bestmove と呼び出し復帰を区別する。停止要求側と探索側が終了してからコールバック解除、参照解放、destroy の順とする。タイムアウト時も実行中に解放しない。連打・画面離脱・バックグラウンド復帰・直後の別局面で確認する。
4. 通常解析では IsolatedEngine 同様に局面ごとに usinewgame を送る。usi.hpp 1757–1761 は置換表と履歴を消す。局面A→B→Aと新規起動時のAを比較する。

## 3. 評価値と詰みの互換性

- アプリの EngineInvariants は FV_SCALE 20。tsuyoura_mini.hpp の micro は既定24で、評価出力をこの値で割る。同じ生出力なら丸め・上限を除き20の値は24の1.2倍。探索中の判断にも効くため、最終スコアの一律換算はしない。20と24を別条件で比較し、現行の棋力推定係数をそのまま採用しない。
- usi.hpp 897–930 では単一候補の事前探索で df-pn が成功すると手数に5を設定する。探索上限は13で、出力PVは初手だけ。通常の複数候補探索にこの分岐を一般化しない。さらに同 834–835 の宣言勝ちは score mate 1 と bestmove win を返す。
- Kurogane の usi.hpp に mateverified の出力は見当たらない。既存の UsiEngineInProcess.kt 204、MateOpportunities.kt 64–75 は検証状態を区別する。Score.Mate の既定値は verified=true なので、新アダプターで明示的に false を渡す。宣言勝ちは詰みと分離し、検証できない手数を確定表示・統計に入れない。第2候補も独立に判定する。
- 必須ケースは先後反転、王手回避が一手、詰みなし、1・3・5・7手以上の既知詰み、負のmate、入玉宣言、投了、千日手、停止直後の不完全なMultiPV。候補数不足時に別の深さや前局面から補完しない。局面履歴が必要なケースではSFEN単独と初期局面＋指し手列を区別する。

## 4. 保存と移行

既に GameAnalyzer.kt の AnalysisEngineMeta と AnalysisOrchestrator.kt 117、172、ShogiSupplement.sq 37 に保存経路がある。AnalysisRunner.kt 84 は positions のみ返すため、ネイティブ経路では実際に成功した条件を結果に付ける。初期試作にDB変更は不要。

- engine_rev にエンジン種別と不変のビルド識別子を含める。eval_sha256 は両ファイルの名前とハッシュを固定順で記したマニフェストのダイジェストを候補とし、旧来の単体ハッシュと混同しない。nodes、threads、multi_pv、usi_hash、fv_scale は適用を確認した値を使う。サーバー側の AnalysisService.kt 251–260 は condition_name を比較しないため、表示名だけで区別しない。
- 旧データのnullは不明のまま保持。再解析は全局面と派生値が揃うまで旧結果を残す。失敗、取消、重複再送、削除後の遅延完了、アカウント切替で以前の記録を破壊しないことを確認する。
- position_eval の主キーは (game_id, ply)。複数AIの比較は最初は一時保持に限定。永続化する段階で解析単位のIDと採用結果への参照を設計し、旧版からの上書き、同期・復元、削除、ドリル履歴、統計の二重計上を検証する。異条件の局面を一局に混ぜない。

## 5. 実験の順番と判断基準案

1. 既知局面と欠損ファイルで上記の疎通・停止・異常系を確認。誤った詰み確定、非合法手、別局面の応答、無断送信、クラッシュ、解放後アクセス、既存データ変更は各0件を必須とする。未検証扱いだけで詰み統計が消える場合も通常解析には採用しない。
2. 実機の古い対応機種と新しい機種で、初回と再利用時を分ける。各条件で同一の30局面を3周し、初回候補・完了・停止の待ち時間の中央値とp95、最大メモリ、温度状態を記録。100手相当の1局と連続10局で消費電力と速度低下を比較。128MBが重ければ32・64MBも別条件とする。暫定目標は同端末の準備済みWASM以下の完了p95、停止p95は500ms以内。未達時は測定条件を残し採用を保留する。
3. [先行比較](engine-profile-validation.md) の局面を再利用できれば先に小規模比較。通常は40万ノード・1スレッド・2候補、検討は3候補。固定ノードと同一実時間の比較を分ける。対局の勝率だけでは置換を判断しない。
4. 大規模比較は利用可能な棋譜を重複排除し、サービス・棋力帯・持ち時間で層化して最大1,000局。全条件で同じ棋譜と手番を使う。対局者単位で調整用と評価用を分ける。失敗・欠損も分母とともに報告。最善手一致、評価値差、悪手判定の変化、詰み機会数、二次判定の反転、推定棋力の偏りと誤差を集計する。正解ラベルのない一致率は精度と区別する。
5. 本比較前に各指標の許容差を決める。独立評価で許容差を超える、または標本不足で判断できない場合は検討限定を維持。撤回時はファクトリを既存経路に戻し、既存棋譜を一括再解析しない。

記録単位は端末・OS・ビルド・評価ファイル・探索条件・局面ID・反復番号。ログに棋譜本文や利用者名を残さない。実験開始前に利用可能なデータと実機、配布物の原文、通常解析への採用基準を確定する。

## 6. 2026-12-24 の検証結果

**通常解析への切替は保留。** 独立したSwiftプログラムから3候補の取得に成功した。一方、macOSでの比較では最終候補にも非合法な続きが残る局面を再現した。製品の解析経路・保存形式・詰み判定は変更していない。

### 同梱準備

- つようら王11microの配布アーカイブには nn.bin、progress.bin、eval_options.txt、tag.json、banner.png の5件が入っていた。前2件のSHA-256は先行資料と一致し、設定は FV_SCALE 24。検証用コピーに入れる評価データは前2件だけ。tag.json の作者はやねうら王プロジェクト。アーカイブ内に許諾本文は見当たらず、[公式発表](https://yaneuraou.yaneu.com/2026/10/14/tsuyou-11-mini-micro-released-under-mit-license/) と配布時の著作権・許諾表示の照合が残る。
- Kurogane 1e6b832 のコミットから必要なソースを展開。Xcode 27.1 の XCFramework 作成時に LTO オブジェクトで Unknown header が出たためコピーでのみ -flto を除外した。iOS 17.0 に揃え、同一ヘッダー置き場から c_api.h を読むよう module.modulemap を生成した。実機arm64とシミュレータarm64でSwiftのリンクまで成功。実機では未実行。
- iPhone 16e シミュレータ、iOS 26.5。Swiftの検証プログラムを simctl spawn で実行。初期局面から 7g7f 3c3d、40万ノード、3候補、1スレッド、128MB、倍率24。探索1回は0.942秒で、同一深さの候補の初手は 2g2f、6g6f、6i7h。progress.bin 欠落時は初期化エラーで停止。実際のアプリ起動、端末性能、探索中断や再入可能性は未検証。検証プログラムは固定局面専用で、製品にリンクしない。

### 既存108局面の比較

[集計と使用物の識別情報](verification/kurogane-local-20261224.json)。先行比較と同じドリル候補108局面を同じ順序で使用。macOS arm64、40万ノード、2候補、1スレッド、128MB、局面ごとに初期化。3条件を順番に実行し、先に実行する条件を局面ごとに交代した。一部でビルドとシミュレータ起動が重なったため時間は参考値。初期化は計時外。

| 条件 | 中央値 | p95 | 比較元と最善手が異なる局面 | 評価値の絶対差中央値（対象数） | 非合法な続きのある出力行 |
|---|---:|---:|---:|---:|---:|
| やねうら王 c1b80eaa ＋ Háo 20 | 477ms | 633ms | 比較元 | — | 0 / 396 |
| Kurogane micro 24 | 324ms | 404ms | 35 / 108 | 302cp（59） | 8 / 2,916 |
| Kurogane micro 20 | 321ms | 380ms | 28 / 108 | 211.5cp（60） | 7 / 3,040 |

比較元は手元の実験用バイナリ。配信中のiOS版との一致は未確認。保存済みのやねうら王9.40＋Háoとの最善手差は上から18、31、28局面。評価値は両側で第1候補とbestmoveが一致し、上下限なしのcpを得た局面だけを比較した。Kurogane同士でも28局面で最善手が変わり、比較可能な88局面の絶対差中央値は105cp。倍率20での一致数だけで採用を判断しない。

全324探索でbestmoveは合法。3条件それぞれ1回のUSI停止・再開も成功した。全6,352行の読み筋のうち15行で詰み後に手が続いた。最初の違反でその行の検証を打ち切った。局面番号45（0始まり）の倍率20では第2候補の最終出力にも残り、別ビルドの単独実行でも再現した。深さ12の読み筋は以下。9手目で詰み、10手目の 4h3h が非合法。検証ツールは集計後も失敗を返す。

```text
6f7h+ P*6h B*7g 4h4i 7g6h+ 5i4h 6h5g 5h5g 7f4i 4h3h
```

### 追試

Xcode本体のDeveloperディレクトリを DEVELOPER_DIR に指定する。BASE は既存のやねうら王用プロファイル1件を表すJSONオブジェクト（name、binary、evaluation、fv_scale）、MICRO は評価データのディレクトリ、POSITIONS は moves_before と sfen_before を持つ局面の配列。STAGE と RESULTS は未作成の別ディレクトリ。信頼できるリポジトリとバイナリを使う。UDID は起動済みのarm64シミュレータ。検証には python-shogi が必要。

```sh
python3 tools/prepare_kurogane_probe.py --repo kurogane --revision 1e6b832 \
  --baseline "$BASE" --micro "$MICRO" --output "$STAGE"
bash tools/build_kurogane_probe.sh "$STAGE"
xcrun simctl spawn "$UDID" "$STAGE/iphonesimulator-probe" "$STAGE/micro"
python3 tools/benchmark_engine_profiles.py --profiles "$STAGE/profiles.json" \
  --positions "$POSITIONS" --output "$RESULTS" --count 108
python3 tools/verify_engine_profiles.py "$RESULTS" --stop-check --collect-invalid
```

### オフラインと課金の切り分け

IosMainController.kt 315 のアカウント作成予告と同719の匿名認証を、利用可能なサーバー設定だけで決めると端末限定でも認証経路に入り得る。開始時に決めた実行経路を双方と再開処理で共有する。定跡のファクトリ、ドリル二次判定、iosAppApp.swift 100・129 の起動時Kento取得、MainViewController.kt 415・676 の同期は別々に確認する。ログイン済み・未ログイン・アカウント辞退の各状態で、初回起動、機内モード、通信復帰、再試行を通し、解析の送信と同期による送信を区別して記録する。

無料の端末検討と、有料のサーバー複数AI比較を仮定する。1比較の変動費は全エンジンのCPU秒とメモリGB秒に各単価を掛け、転送・保存・失敗再実行を足す。例えば月間の会員あたり原価枠を仮に100円と置くと、比較1回が1円なら100回、5円なら20回、10円なら10回が上限。価格や実際の原価を示す値ではない。サーバー実測と契約者の月間利用回数分布を得るまで無制限提供の判断を保留する。

## 7. 2026-12-24 検討画面からの接続試験

将棋サプリ 8c2e9f4c の専用コピーと Kurogane 24922df を使用した。通常版の配布物には含めない。iPhone 16e シミュレータ（iOS 26.5）でアプリを起動し、テスト棋譜のレポートから盤面を操作した。アプリIDは dev.miyado.shogisupplement.ios.kuroganeprobe。初回試験では通常デバッグ版と共有棋譜の受け渡し先が同じだったため、検証用の App Group と URL スキームを本体・拡張の両方に設定し直した。

| 操作 | 先手からの評価値 | 表示された候補の初手 |
|---|---:|---|
| 初期局面で▲７六歩 | +33 | △３二金、△３四歩、△８四歩 |
| 候補の△３四歩を選択 | +26 | ▲２六歩、▲６六歩、▲７八金 |

どちらもアプリのログにKuroganeの探索完了を記録。検討後のテストDBで game.analysis_revision は0、engine_meta_json はnull、position_eval は投入した初期局面の1行（0cp、7g7f）のまま。通常解析・定跡・ドリル・読み筋延長は差し替えていない。これらの画面の回帰試験と実機測定は未実施。

### 追試手順

1. §6 の手順で revision に c5d8d76 を指定して STAGE を準備し、build_kurogane_probe.sh を実行する。Xcode 27.1、XcodeGen、JDK 21、既存の app/iosApp/vendor の依存物が必要。
2. リポジトリ直下で以下を実行する。OUT は新しいディレクトリ、UDID は起動済みのarm64シミュレータ。生成物はシミュレータ限定で、開発用のログイン設定やトークンはコピーしない。

```sh
bash tools/kurogane-study-app/build.sh "$STAGE" "$OUT"
xcrun simctl install "$UDID" "$OUT/DerivedData/Build/Products/Debug-Engineless-iphonesimulator/iosApp.app"
xcrun simctl launch "$UDID" dev.miyado.shogisupplement.ios.kuroganeprobe
```

3. 初回の案内を終え、テスト棋譜を選ぶ。今回の検証では初回起動後に専用アプリを停止し、そのコンテナの Library/Application Support/databases/shogi_supplement.db に以下のフィクスチャを1回だけ投入した。日時は秒単位。通常のアプリや利用者のデータには適用しない。

```sql
BEGIN;
INSERT INTO game(file_name,content_hash,move_count,sente_name,gote_name,analyzed_at,rating,coef_version,moves_usi,user_side)
VALUES ('kurogane-test.kif','kurogane-probe-001',4,'先手テスト','後手テスト',strftime('%s','now'),1500,'probe','["7g7f","3c3d","2g2f","8c8d"]','sente');
INSERT INTO position_eval(game_id,ply,score_cp,best_usi)
SELECT id,0,0,'7g7f' FROM game WHERE content_hash='kurogane-probe-001';
COMMIT;
```

4. 再起動してテスト棋譜を開き、７七、７六の順にタップする。検討画面の候補を選び、評価値と候補の更新を確認する。上表は観測例で、合否は数値の完全一致で決めない。

### 24922df 試験時の制約

- 検討専用の StudyEngine を注入する。1スレッド、40万ノード、3候補、128MB、micro の FV_SCALE 24。各探索でハンドルを作り直し、同期呼び出しをバックグラウンドで直列化する。quit は探索を中断しないため、画面離脱後も実行中の探索が終わるまでCPUを使う。常駐化と安全な中断は未実装。
- 検討画面に渡す情報を同一深さの重複しない合法な初手と評価値に限定した。最善手との一致を確認できない場合や評価ファイルの読み込み失敗時はエラーにする。この経路からクラウドに自動切替しない。起動時のKento取得を含むアプリ全体の通信遮断は未検証。
- 24922df の1・3・5・7手詰めの単体例は成功。一方、§6の108局面・2候補では違反が再び15行あった。3候補での局面58では倍率24と20の両方で第1候補に詰み後の14手目が付いた。手順全体を保存・表示する用途には進めず、詰み手数も未検証として扱う。探索エンジン本体には変更を加えていない。

### c5d8d76 の検討用ビルド

専用ビルドは 8c2e9f4c のコピーに build.sh が指定する作業ツリーの解析・検討コードを重ねる。VerifyMate を有効にし、出力の mateverified が付いた候補に限り手数を信頼する。[勝率換算](engine-migration-plan.md)は検討の局面と候補に限定し、既存のエンジンは従来の表示を使う。

保存した実戦108例の着手前後を macOS 版で各40万ノード、3候補で探索した。従来の取り込み条件を当てはめると216局面中6局面は、探索打ち切りで最善手の更新に他候補が追いつかず失敗した。新しい処理は同じ深さの候補を優先し、全候補が揃わないときも最善手と一致する第1候補があればその深さで確定した分を返す。最新の第1候補で詰みが検証された場合はその深さを優先する。

実出力をKotlinで再生した結果、216局面すべてで合法な初手かつ第1候補が bestmove と一致し、候補の重複はなかった。3候補188件、2候補16件、1候補12件。読み筋全体・通常解析への適用は未検証。
