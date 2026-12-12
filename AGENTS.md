# shogi-supplement

セッション開始時は、Git 管理外の作業ログ置き場にある引き継ぎメモ（HANDOVER.md）を読み、現在地と次の一手を確認する。
設計資料は docs/ に置いてコミットする。

## 開発の進め方

機能追加・不具合修正・UI変更では `.claude/skills/development-workflow/SKILL.md` を読む。
UI変更は実装前にモックを提示し、メンテナと方針を確定してから実装する。


## Design System

UI・ビジュアルに関する判断の前に必ず DESIGN.md を読むこと。
フォント・色・余白・美学の方向はすべてそこで定義されている。
メンテナの明示的な承認なしに逸脱しない。
QA・レビュー時は DESIGN.md に合わない実装をフラグする。
ユーザー向け文言は docs/wording.md（文言表）に従い、反する文言もフラグする。

## コミット前の自己レビュー

**コミットを作る前に必ず self-code-review を実施する**
（.claude/skills/self-code-review/SKILL.md。/self-code-review でも起動可）。
混入チェック・文言・デザイン準拠の規定はスキルにある。
コメント規約の正は docs/comment-policy.md（機械チェックは tools/comment_lint.py）。
委譲されたエージェントがコミットを作る場合も同様。

## リリース

バージョンを出すときは app/docs/release-checklist.md に従う。
バージョン名・ビルド番号の値源は app/gradle.properties だけ。

## Issue管理

- `shogi-supplement` ではGitHub issueを新規作成しない。

## 共通リソース

文字列・画像・アイコン・フォントの管理は `docs/wording.md` の「リソース管理」に従う。
Compose Multiplatformの `composeResources` と生成された `Res` を使い、新しい表示文言をKotlin定数や直書きで増やさない。
