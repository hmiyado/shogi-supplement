begin;
create extension if not exists pgtap with schema extensions;
select plan(15);

insert into public.home_announcements
(message, action_label, action_url, platform, min_build, before_build, priority, enabled, starts_at, ends_at)
select msg, 'X', 'https://x.com/', os, lo, hi, rank, live, now()+a, now()+b from (values
 ('release','ios',null,25,5,true,interval '0',interval '1 day'),
 ('general','all',24,null,0,true,interval '-1 day',interval '1 day'),
 ('off','all',null,null,10,false,interval '-1 day',interval '1 day'),
 ('future','all',null,null,10,true,interval '1 day',interval '2 days'),
 ('expired','all',null,null,10,true,interval '-1 day',interval '0')
) t(msg,os,lo,hi,rank,live,a,b);

set local role service_role;
select is(jsonb_array_length(public.active_home_announcements('ios', 24)), 2, 'ios build 24 gets 2 active announcements');
select is(public.active_home_announcements('ios', 24)->0->>'message', 'release', 'higher priority comes first');
select is(public.active_home_announcements('ios', 24)->1->>'message', 'general', 'lower priority comes second');
select ok(not ((public.active_home_announcements('ios', 24)->0) ? 'priority'), 'priority is not exposed');
select is(jsonb_array_length(public.active_home_announcements('ios', 25)), 1, 'ios build 25 excludes before_build=25');
select is(jsonb_array_length(public.active_home_announcements('ios', 26)), 1, 'ios build 26 gets general');
select is(jsonb_array_length(public.active_home_announcements('android', 24)), 1, 'android build 24 excludes ios-only');
select is(public.active_home_announcements('android', 23), '[]'::jsonb, 'android build 23 below min_build gets empty');
select ok(not has_table_privilege('anon', 'public.home_announcements', 'SELECT'), 'anon cannot select table');
select ok(not has_function_privilege('authenticated', 'public.active_home_announcements(text,integer)', 'EXECUTE'), 'authenticated cannot execute RPC');

select public.record_home_announcement_fetch('ios');
select public.record_home_announcement_fetch('ios');
select public.record_home_announcement_fetch('android');
select is(
  (select fetch_count from public.home_announcement_daily_fetches where day = (now() at time zone 'Asia/Tokyo')::date and platform = 'ios'),
  2::bigint,
  'ios fetch count increments to 2'
);
select is(
  (select fetch_count from public.home_announcement_daily_fetches where day = (now() at time zone 'Asia/Tokyo')::date and platform = 'android'),
  1::bigint,
  'android fetch count is recorded separately'
);
select throws_ok(
  $$select public.record_home_announcement_fetch('web')$$,
  '23514',
  null,
  'invalid platform is rejected'
);
select ok(not has_table_privilege('anon', 'public.home_announcement_daily_fetches', 'SELECT'), 'anon cannot select daily fetches');
select ok(not has_function_privilege('authenticated', 'public.record_home_announcement_fetch(text)', 'EXECUTE'), 'authenticated cannot execute record fetch RPC');

select * from finish();
rollback;
