-- MCP サーバの日次・ツール別利用状況。
-- 引数や棋譜内容は一切記録せず、ツール名と日次コール数のみを保持する。
create table if not exists public.mcp_usage_daily (
  user_id    uuid        not null references auth.users (id) on delete cascade,
  usage_date date        not null,
  tool_name  text        not null check (tool_name in (
    'list_games',
    'get_game',
    'get_strength_summary',
    'get_drill_summary',
    'list_repertoires',
    'get_repertoire'
  )),
  call_count integer     not null default 1 check (call_count > 0),
  updated_at timestamptz not null default now(),
  primary key (user_id, usage_date, tool_name)
);

create index if not exists idx_mcp_usage_daily_date
  on public.mcp_usage_daily (usage_date desc);

alter table public.mcp_usage_daily enable row level security;

revoke all on public.mcp_usage_daily from anon, authenticated;
grant select, insert, update on public.mcp_usage_daily to service_role;

-- ローカル MCP サーバが自分の JWT でツール呼び出し回数を +1 するための RPC。
-- テーブル直接書き込み権限は与えず、既知ツール名のインクリメントのみ許可する。
create or replace function public.record_mcp_tool_usage(p_tool_name text)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
  v_uid uuid := auth.uid();
  v_today date := (now() at time zone 'Asia/Tokyo')::date;
begin
  if v_uid is null then
    raise exception 'authentication required' using errcode = '42501';
  end if;
  if p_tool_name not in (
    'list_games',
    'get_game',
    'get_strength_summary',
    'get_drill_summary',
    'list_repertoires',
    'get_repertoire'
  ) then
    raise exception 'unknown tool_name: %', p_tool_name using errcode = '22023';
  end if;

  insert into public.mcp_usage_daily (user_id, usage_date, tool_name, call_count, updated_at)
  values (v_uid, v_today, p_tool_name, 1, now())
  on conflict (user_id, usage_date, tool_name)
  do update set
    call_count = public.mcp_usage_daily.call_count + 1,
    updated_at = now();
end;
$$;

revoke all on function public.record_mcp_tool_usage(text) from public, anon;
grant execute on function public.record_mcp_tool_usage(text) to authenticated, service_role;

-- service_role 専用の日次・ツール別集計 RPC。
-- p_owner_user_ids に指定した user_id 群（self）とそれ以外（others）を分離して返す。
create or replace function public.admin_mcp_usage_summary(
  p_owner_user_ids uuid[] default '{}'::uuid[],
  p_days integer default 30
)
returns jsonb
language sql
security definer
set search_path = public
as $$
with params as (
  select
    greatest(1, least(coalesce(p_days, 30), 365)) as window_days,
    coalesce(p_owner_user_ids, '{}'::uuid[]) as owner_ids
),
scoped as (
  select
    m.user_id,
    m.usage_date,
    m.tool_name,
    m.call_count,
    (m.user_id = any(coalesce(p_owner_user_ids, '{}'::uuid[]))) as is_self
  from public.mcp_usage_daily m
  where m.usage_date >= ((now() at time zone 'Asia/Tokyo')::date - ((select window_days from params) - 1))
),
summary_by_segment as (
  select
    is_self,
    count(distinct user_id) as active_users,
    coalesce(sum(call_count), 0) as total_calls
  from scoped
  group by is_self
),
tools_by_segment as (
  select
    is_self,
    jsonb_object_agg(tool_name, calls) as by_tool
  from (
    select is_self, tool_name, sum(call_count) as calls
    from scoped
    group by is_self, tool_name
  ) t
  group by is_self
),
daily_by_segment as (
  select
    is_self,
    jsonb_agg(
      jsonb_build_object(
        'date', usage_date,
        'active_users', active_users,
        'calls', calls
      )
      order by usage_date desc
    ) as daily
  from (
    select
      is_self,
      usage_date,
      count(distinct user_id) as active_users,
      sum(call_count) as calls
    from scoped
    group by is_self, usage_date
  ) d
  group by is_self
),
segment_json as (
  select
    seg.is_self,
    jsonb_build_object(
      'active_users', coalesce(s.active_users, 0),
      'total_calls', coalesce(s.total_calls, 0),
      'by_tool', coalesce(t.by_tool, '{}'::jsonb),
      'daily', coalesce(d.daily, '[]'::jsonb)
    ) as payload
  from (values (true), (false)) as seg(is_self)
  left join summary_by_segment s on s.is_self = seg.is_self
  left join tools_by_segment t on t.is_self = seg.is_self
  left join daily_by_segment d on d.is_self = seg.is_self
)
select jsonb_build_object(
  'window_days', (select window_days from params),
  'self', (select payload from segment_json where is_self = true),
  'others', (select payload from segment_json where is_self = false),
  'total', jsonb_build_object(
    'active_users', (select count(distinct user_id) from scoped),
    'total_calls', (select coalesce(sum(call_count), 0) from scoped)
  )
);
$$;

revoke all on function public.admin_mcp_usage_summary(uuid[], integer) from public, anon, authenticated;
grant execute on function public.admin_mcp_usage_summary(uuid[], integer) to service_role;
