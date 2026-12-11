-- pgTAP: 20261211190000_create_mcp_usage.sql の権限・RPC・self/others分離集計テスト。
-- 実行: cd infra && supabase test db（ローカルDockerのDBのみで実行、本番には触れない）。
begin;
create extension if not exists pgtap with schema extensions;

select plan(8);

insert into auth.users (id, instance_id, aud, role, created_at, updated_at)
values
  ('30000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000000',
   'authenticated', 'authenticated', now(), now()),
  ('30000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000000',
   'authenticated', 'authenticated', now(), now());

-- ユーザー1（自分）として RPC 実行
set local role authenticated;
select set_config('request.jwt.claim.sub', '30000000-0000-0000-0000-000000000001', true);

select lives_ok(
  $$select public.record_mcp_tool_usage('list_games')$$,
  'authenticated は既知ツール名で record_mcp_tool_usage を実行できる'
);
select lives_ok(
  $$select public.record_mcp_tool_usage('list_games')$$,
  '同日2回目の呼び出しは call_count を加算する'
);
select throws_ok(
  $$select public.record_mcp_tool_usage('unknown_tool')$$,
  '22023',
  null,
  '未知のツール名は拒否される'
);
select throws_ok(
  $$select * from public.mcp_usage_daily$$,
  '42501',
  null,
  'authenticated は mcp_usage_daily を直接 SELECT できない'
);
select throws_ok(
  $$select public.admin_mcp_usage_summary(array['30000000-0000-0000-0000-000000000001'::uuid], 30)$$,
  '42501',
  null,
  'authenticated は admin_mcp_usage_summary を実行できない'
);

-- ユーザー2（一般ユーザー）として RPC 実行
select set_config('request.jwt.claim.sub', '30000000-0000-0000-0000-000000000002', true);
select lives_ok(
  $$select public.record_mcp_tool_usage('get_game')$$,
  '別ユーザーも record_mcp_tool_usage を実行できる'
);

-- service_role で self / others 分離集計を確認
reset role;
set local role service_role;

select is(
  (public.admin_mcp_usage_summary(array['30000000-0000-0000-0000-000000000001'::uuid], 30) -> 'self' ->> 'total_calls')::int,
  2,
  'self の total_calls が 2 になる'
);
select is(
  (public.admin_mcp_usage_summary(array['30000000-0000-0000-0000-000000000001'::uuid], 30) -> 'others' ->> 'total_calls')::int,
  1,
  'others の total_calls が 1 になる'
);

select * from finish();
rollback;
