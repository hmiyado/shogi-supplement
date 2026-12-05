# GitHub Actions 許可リストと `startup_failure`

zizmor-action など、SHA で固定した action の更新 PR で workflow が起動しない場合の手順。

## 症状

- 更新 PR の workflow（例: zizmor）が `startup_failure` になる。
- job が 0 件で、ログも残らない。

## 原因

リポジトリの Actions 許可設定（Settings > Actions > General）が SHA 単位の許可リストになっていると、
更新先の SHA が未許可の間は job の生成前に起動が拒否される。
許可設定の中身は API で読めないため、原因は症状からの推定。

## 対処

1. 更新 PR の head で、workflow が参照する新しい SHA を確認する
   （例: `.github/workflows/zizmor.yml` の `uses:` 行）。
2. Settings > Actions > General の許可リストに、その SHA を追加する。
3. 更新 PR の workflow を再実行し、job が実行・完了することを確認する。

## 注意

- 入れ子の action（composite action が内部で参照する action）の SHA も許可の対象になる。
  再実行しても失敗する場合は、入れ子の許可漏れを疑う。
- 更新 PR のたびに手動の許可が必要になる。許可対象をタグや owner 単位に広げるかは、メンテナの設定判断。
