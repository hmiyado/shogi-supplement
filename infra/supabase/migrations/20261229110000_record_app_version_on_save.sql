-- 棋譜を保存したアプリの版を app_usage に残す。
-- 端末内解析だけの利用ではワーカーへのリクエストが発生せず、版を知る機会が保存しかない。
--
-- Why not 引数で受け取る: 版を送らない配布済みのアプリも同じRPCを呼ぶため、
-- 署名を変えずにヘッダの有無で区別する。
--
-- Why not 既定の待ち時間: statement_timeout による中断は when others で捕まらず、保存まで失敗する。
create function public.record_app_version(p_user uuid) returns void
language plpgsql set search_path = '' set lock_timeout = '500ms' as $$
declare
  headers jsonb;
  platform_name text;
  build_number text;
begin
  headers := nullif(current_setting('request.headers', true), '')::jsonb;
  platform_name := headers->>'x-app-platform';
  build_number := headers->>'x-app-build';
  if platform_name ~ '^(android|ios)(-dev)?$' and build_number ~ '^[1-9][0-9]{0,8}$' then
    insert into public.app_usage as usage (user_id, platform, build, updated_at)
    values (p_user, platform_name, build_number::integer, now())
    on conflict (user_id, platform) do update
      set build = excluded.build, updated_at = excluded.updated_at;
  end if;
exception when others then
  -- 記録の失敗で棋譜の保存まで取り消さない。
  raise warning 'app version was not recorded: %', sqlstate;
end $$;
revoke all on function public.record_app_version(uuid) from public, anon, authenticated;

create or replace function public.count_stats_api(u uuid, a text, op text, denied boolean) returns void
language plpgsql set search_path = '' as $$
declare today date := (now() at time zone 'Asia/Tokyo')::date;
begin
 insert into public.statistics_api_usage values(u,today,a,op,denied,1)
 on conflict(user_id,day,api,operation,blocked) do update set calls=statistics_api_usage.calls+1;
 delete from public.statistics_api_usage where user_id=u and day<today-29;
 if op='save' and not denied then perform public.record_app_version(u); end if;
end $$;
