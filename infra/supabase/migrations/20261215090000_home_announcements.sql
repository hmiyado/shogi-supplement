create table public.home_announcements (
  id uuid primary key default gen_random_uuid(),
  message text not null check (length(btrim(message)) between 1 and 80),
  action_label text not null check (length(btrim(action_label)) between 1 and 12),
  action_url text not null check (action_url ~ '^https://[A-Za-z0-9.-]+([/?#][^[:space:]]*)?$' and length(action_url) <= 2048),
  platform text not null check (platform in ('ios', 'android', 'all')),
  min_build integer check (min_build > 0),
  before_build integer check (before_build > 1),
  priority integer not null default 0,
  enabled boolean not null default false,
  starts_at timestamptz not null,
  ends_at timestamptz not null,
  check (starts_at < ends_at),
  check (min_build < before_build)
);
alter table public.home_announcements enable row level security;
revoke all on public.home_announcements from public, anon, authenticated;
grant select, insert, update on public.home_announcements to service_role;

-- 部分取得を全件と誤認すると、端末が閉じた告知の記録を失う。行数制限を受けない単一の配列で返す。
create function public.active_home_announcements(p_platform text, p_build integer)
returns jsonb language sql stable security invoker set search_path = '' as $$
  select coalesce(jsonb_agg(jsonb_build_object(
    'id', id, 'message', message, 'action_label', action_label, 'action_url', action_url
  ) order by priority desc, starts_at desc, id), '[]'::jsonb)
  from public.home_announcements
  where enabled and starts_at <= now() and now() < ends_at
    and platform in ('all', p_platform)
    and (min_build is null or min_build <= p_build)
    and (before_build is null or p_build < before_build);
$$;
revoke execute on function public.active_home_announcements(text, integer) from public, anon, authenticated;
grant execute on function public.active_home_announcements(text, integer) to service_role;
