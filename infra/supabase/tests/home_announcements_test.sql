begin;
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
do $$
declare rows jsonb := public.active_home_announcements('ios',24);
begin
    assert jsonb_array_length(rows) = 2;
    assert rows->0->>'message' = 'release';
    assert rows->1->>'message' = 'general';
    assert not ((rows->0) ? 'priority');
    assert jsonb_array_length(public.active_home_announcements('ios',25)) = 1;
    assert jsonb_array_length(public.active_home_announcements('ios',26)) = 1;
    assert jsonb_array_length(public.active_home_announcements('android',24)) = 1;
    assert public.active_home_announcements('android',23) = '[]'::jsonb;
    assert not has_table_privilege('anon','public.home_announcements','SELECT');
    assert not has_function_privilege('authenticated','public.active_home_announcements(text,integer)','EXECUTE');
end;
$$;
rollback;
