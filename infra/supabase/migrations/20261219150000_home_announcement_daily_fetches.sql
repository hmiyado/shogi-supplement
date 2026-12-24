create table public.home_announcement_daily_fetches (
  day date not null,
  platform text not null check (platform in ('ios', 'android')),
  fetch_count bigint not null default 0 check (fetch_count >= 0),
  primary key (day, platform)
);
alter table public.home_announcement_daily_fetches enable row level security;
revoke all on public.home_announcement_daily_fetches from public, anon, authenticated;
grant select, insert, update on public.home_announcement_daily_fetches to service_role;

-- 既存の active_home_announcements は GET 経由の STABLE RPC のまま保ち、
-- 段階移行中も壊さないためカウント更新を別 RPC に分ける。
create function public.record_home_announcement_fetch(p_platform text)
returns void language sql volatile security invoker set search_path = '' as $$
  insert into public.home_announcement_daily_fetches (day, platform, fetch_count)
  values ((now() at time zone 'Asia/Tokyo')::date, p_platform, 1)
  on conflict (day, platform) do update
  set fetch_count = public.home_announcement_daily_fetches.fetch_count + 1;
$$;
revoke execute on function public.record_home_announcement_fetch(text) from public, anon, authenticated;
grant execute on function public.record_home_announcement_fetch(text) to service_role;
