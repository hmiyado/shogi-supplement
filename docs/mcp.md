# 将棋サプリ MCP サーバ（ローカル実行・読み取り専用）

アカウントを作成済みのユーザーが、Claude Desktop・Claude Code・Cursor などの MCP クライアントから
自分の棋譜・解析結果・推定棋力・学習の記録・定跡を安全に参照するためのローカル MCP サーバです。

## 特徴とプライバシー設計

- **E2EE を維持**: 引き継ぎコードから導出する `K_enc` はローカル PC 内にのみ留まり、サーバーへは送信しません。`uploaded_games.private_enc`（対局者名・検討メモ等）や `repertoire_entries.payload_enc`（定跡）はローカルで復号します。
- **読み取り専用**: データの削除・上書きは一切行いません。
- **専用認証経路**: Cloud Run (`app/server/worker`) の `POST /v1/mcp/session`（レート制限付き）で `K_auth` ハッシュ照合により自分の Supabase セッションのみ取得し、RLS 保護下のデータだけを読み取ります。

## 提供ツール（6種）

| ツール名 | 内容 |
|---|---|
| `list_games` | 対局一覧（出典・勝敗・戦型・件数で絞り込み） |
| `get_game` | 指定対局の詳細（対局者名・日本語/USI棋譜・消費時間・悪手一覧・検討メモ） |
| `get_strength_summary` | 推定棋力・申告棋力・勝敗数・悪手カテゴリ別傾向・戦型別成績 |
| `get_drill_summary` | 学習の記録（直近30日取組日数・累計解答数・7日間連続回数・直近取組日） |
| `list_repertoires` | 登録済み定跡・局面ラベル一覧（ローカル復号） |
| `get_repertoire` | 指定定跡エントリの詳細（ローカル復号） |

## ビルド

Java 21 が必要です。

```bash
cd app
./gradlew :mcp:installDist
```

`app/mcp/build/install/mcp/bin/mcp` が生成されます。

## MCP クライアント設定例（Claude Desktop / Claude Code）

アプリの設定 →「引き継ぎコード」に表示されるコードを `SHOGI_SUPPLEMENT_TRANSFER_CODE` に設定します（通常形式・再発行後の長い形式のどちらにも対応しています）。

```json
{
  "mcpServers": {
    "shogi-supplement": {
      "command": "/path/to/shogi-supplement/app/mcp/build/install/mcp/bin/mcp",
      "env": {
        "SHOGI_SUPPLEMENT_TRANSFER_CODE": "<アプリの引き継ぎコード>",
        "SHOGI_SUPPLEMENT_API_BASE_URL": "https://<your-worker-host>",
        "SHOGI_SUPPLEMENT_SUPABASE_URL": "https://<your-project>.supabase.co",
        "SHOGI_SUPPLEMENT_SUPABASE_ANON_KEY": "<supabase-anon-key>"
      }
    }
  }
}
```

※ リポジトリ直下または `SHOGI_SUPPLEMENT_CONFIG_FILE` に `app/local.properties` がある場合は、`API_BASE_URL` / `SUPABASE_URL` / `SUPABASE_ANON_KEY` の環境変数を省略できます。

## サーバー側の前提

1. `infra/supabase/migrations/20261211190000_create_mcp_usage.sql` を Supabase に適用する。
2. `app/server/worker` の最新イメージ（`POST /v1/mcp/session` を含む）を Cloud Run にデプロイする。

