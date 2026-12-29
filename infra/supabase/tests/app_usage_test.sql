begin;
create extension if not exists pgtap with schema extensions;
select plan(12);
insert into auth.users(id, instance_id, aud, role) values
 ('70000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000000','authenticated','authenticated');
update public.statistics_rollout set stage='read', paused=false;

create function pg_temp.save(p_hash text) returns text language sql as $$
  select public.save_stat_game(repeat(p_hash,64), gen_random_uuid(), null, jsonb_build_object(
    'user_id', auth.uid(), 'moves_usi', '["7g7f"]'::jsonb, 'private_enc', 'cipher',
    'side', 'sente', 'estimated_rating', 1500), '[]', null)->>'status'
$$;
create function pg_temp.usage() returns text language sql as $$
  select string_agg(platform || ':' || build, ',' order by platform) from public.app_usage
  where user_id = '70000000-0000-0000-0000-000000000001'
$$;

select ok(not has_function_privilege('authenticated','public.record_app_version(uuid)','execute'),
  '利用者は版の記録を直接呼べない');
select set_config('request.jwt.claims','{"sub":"70000000-0000-0000-0000-000000000001","role":"authenticated"}',true);

set local role authenticated;
select is(pg_temp.save('a'),'applied','版を送らないアプリも保存できる');
reset role;
select is(pg_temp.usage(),null,'版がなければ記録しない');

select set_config('request.headers','{"x-app-platform":"ios","x-app-build":"28"}',true);
set local role authenticated;
select public.game_stats_page(auth.uid(),0);
reset role;
select is(pg_temp.usage(),null,'保存以外では記録しない');

set local role authenticated;
select is(pg_temp.save('b'),'applied','版を送るアプリの保存');
reset role;
select is(pg_temp.usage(),'ios:28','保存で版を記録する');

select set_config('request.headers','{"x-app-platform":"ios","x-app-build":"29"}',true);
set local role authenticated;
select public.replace_analysis_generation(repeat('c',64), gen_random_uuid(), null, jsonb_build_object(
  'user_id', auth.uid(), 'moves_usi', '["7g7f"]'::jsonb, 'private_enc', 'cipher',
  'side', 'sente', 'estimated_rating', 1500), '[]');
reset role;
select is(pg_temp.usage(),'ios:29','配布段階を取得できないときの保存でも更新する');

select set_config('request.headers','{"x-app-platform":"unknown","x-app-build":"30"}',true);
set local role authenticated;
select is(pg_temp.save('d'),'applied','未知の環境でも保存できる');
select set_config('request.headers','{"x-app-platform":"ios","x-app-build":"99999999999"}',true);
select is(pg_temp.save('e'),'applied','範囲外の版でも保存できる');
select set_config('request.headers','broken',true);
select is(pg_temp.save('f'),'applied','ヘッダを読めなくても保存できる');
reset role;
select is(pg_temp.usage(),'ios:29','不正な版は記録しない');

select is((select count(*) from public.uploaded_games_v2 where user_id='70000000-0000-0000-0000-000000000001'),
  6::bigint,'すべての棋譜が残る');
select * from finish();
rollback;
