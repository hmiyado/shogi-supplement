begin;
create extension if not exists pgtap with schema extensions;
select plan(42);
insert into auth.users(id, instance_id, aud, role) values
 ('50000000-0000-0000-0000-000000000007','00000000-0000-0000-0000-000000000000','authenticated','authenticated');
select is(public.admin_statistics_rollout()->>'stage','off','default off');
select ok(not has_function_privilege('authenticated','public.admin_statistics_rollout(jsonb)','execute'),'admin restricted');
select ok(not has_function_privilege('authenticated','public.stats_delete_internal(text,uuid,uuid,uuid)','execute'),'no bypass');
select is(public.admin_statistics_rollout('{"version":0,"paused":false,"stage":"off","overrides":{"50000000-0000-0000-0000-000000000007":"write"}}')->>'version','1','account trial');
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"50000000-0000-0000-0000-000000000007","role":"authenticated"}',true);
select ok(not has_table_privilege('authenticated','public.game_stats','insert'),'RPC only');
select throws_ok($$select public.game_stats_page(gen_random_uuid(),0)$$,'42501',null,'owner mismatch');
insert into public.uploaded_games(user_id,content_hash,moves_usi,private_enc)
values(auth.uid(),repeat('a',64),'["7g7f"]','cipher');
select is(public.game_stats_page(auth.uid(),0)->>'latest','1','legacy numbered');
select is(public.save_stat_game(repeat('a',64),'60000000-0000-0000-0000-000000000001',null,
'{"user_id":"50000000-0000-0000-0000-000000000007","moves_usi":["7g7f"],"private_enc":"cipher","side":"sente","estimated_rating":1500,"statistics":{"side":"sente","rating":1500,"moves":1,"analyzed":123,"sampled":1,"matched":1,"blunders":0}}','[]',1)->>'status','applied','atomic analysis');
select is(jsonb_array_length(public.game_stats_page(auth.uid(),0)->'rows'),1,'one game across both parents');
select is(public.game_stats_page(auth.uid(),1)#>>'{rows,0,payload,analyzed}','123','original timestamp');
select ok(public.complete_game_stats(auth.uid(),repeat('a',64),null,1,gen_random_uuid(),'{}') is null,'stale completion rejected');
select is(public.complete_game_stats(auth.uid(),repeat('a',64),'60000000-0000-0000-0000-000000000001',3,'60000000-0000-0000-0000-000000000003','{"side":"sente","rating":1500,"classifier":1}'),4::bigint,'completion');
select is(public.complete_game_stats(auth.uid(),repeat('a',64),'60000000-0000-0000-0000-000000000001',3,'60000000-0000-0000-0000-000000000003','{"side":"sente","rating":1500,"classifier":1}'),4::bigint,'retry');
select ok(not public.delete_stat_game(auth.uid(),repeat('a',64),'60000000-0000-0000-0000-000000000001',3,gen_random_uuid()),'stale delete rejected');
select is(public.replace_analysis_generation(repeat('a',64),gen_random_uuid(),'60000000-0000-0000-0000-000000000001',
 jsonb_build_object('user_id',auth.uid()),'[]')->>'status','conflict','old latest generation still blocked');
select throws_ok($$delete from public.uploaded_games where content_hash=repeat('a',64)$$,'P0001','client update required','legacy guarded');
reset role;
select is(public.admin_statistics_rollout()->>'mixed','1','mixed API account counted');
update public.statistics_rollout set paused=true;
set local role authenticated;
select is(public.statistics_stage(auth.uid()),'off','pause overrides trial');
select ok(not public.delete_analysis_generation(repeat('a',64),'60000000-0000-0000-0000-000000000001',gen_random_uuid(),auth.uid()),'rollback retains protection');
reset role;
select is(public.admin_statistics_rollout('{"version":1,"paused":false,"stage":"off","overrides":{"50000000-0000-0000-0000-000000000007":"read"}}')#>>'{overrides,50000000-0000-0000-0000-000000000007}','read','change account trial');
select is(public.admin_statistics_rollout('{"version":2,"paused":false,"stage":"read","overrides":{}}')->'overrides','{}'::jsonb,'remove last override');
select is(public.admin_statistics_rollout('{"version":3,"paused":false,"stage":"read","overrides":{}}')->>'version','4','save with no overrides');
set local role authenticated;
select throws_ok($$select public.complete_game_stats(auth.uid(),repeat('a',64),null,4,gen_random_uuid(),'{}')$$,'P0001','statistics writes disabled','read only');
select ok(public.delete_stat_game(auth.uid(),repeat('a',64),'60000000-0000-0000-0000-000000000001',4,'60000000-0000-0000-0000-000000000002'),'delete');
select is(public.game_stats_page(auth.uid(),1)#>'{rows,0,payload}','null'::jsonb,'offline device sees deletion');
reset role;
select is((select count(*) from public.game_stats where user_id=auth.uid()),0::bigint,'cascade');
select is((select count(*) from public.uploaded_games where user_id=auth.uid()),0::bigint,'legacy also gone');
select ok(not has_function_privilege('authenticated','public.pending_stats_openings(integer)','execute'),'classification job restricted');
insert into public.uploaded_games(user_id,content_hash,moves_usi,private_enc,result)
values(auth.uid(),repeat('b',64),'["7g7f"]','cipher','投了');
select is((select payload->>'winner' from public.game_stats where user_id=auth.uid()),'sente','legacy result');
select ok(public.save_stats_opening(auth.uid(),repeat('b',64),6,1,null,null),'classification CAS');
select ok(not public.save_stats_opening(auth.uid(),repeat('b',64),6,2,null,null),'stale classification rejected');
select is(jsonb_array_length(public.pending_stats_openings(1)),0,'current version not listed');
select is(public.pending_stats_openings(2)#>>'{0,hash}',repeat('b',64),'older version listed');
select ok(public.save_stats_opening(auth.uid(),repeat('b',64),7,2,'{"style":"new"}',null),'reclassified');
select ok(not public.save_stats_opening(auth.uid(),repeat('b',64),8,1,'{"style":"old"}',null),'older classifier rejected');
update public.statistics_rollout set stage='write';
set local role authenticated;
select is(public.save_stat_game(repeat('b',64),'60000000-0000-0000-0000-000000000004',null,
'{"user_id":"50000000-0000-0000-0000-000000000007","moves_usi":["7g7f"],"private_enc":"cipher","side":"sente","estimated_rating":1500,"statistics":{"side":"sente","rating":1500,"moves":1,"analyzed":123,"sampled":1,"matched":1,"blunders":0,"classifier":1,"black":{"style":"old"}}}','[]',8)->>'status','applied','reanalysis by an older classifier');
reset role;
select is((select payload#>>'{black,style}' from public.game_stats where user_id=auth.uid()),'new','newer classification kept');
select is((select payload->>'matched' from public.game_stats where user_id=auth.uid()),'1','analysis still saved');
set local role authenticated;
select ok(public.complete_game_stats(auth.uid(),repeat('b',64),'60000000-0000-0000-0000-000000000004',
 (public.game_stats_page(auth.uid(),8)#>>'{rows,0,revision}')::bigint,gen_random_uuid(),'{"side":"sente","rating":1500,"classifier":3,"black":null}') is not null,'newer classifier without an opening');
reset role;
select ok((select payload->'black' is null and payload->>'matched'='1' from public.game_stats where user_id=auth.uid()),'older opening removed');
delete from auth.users where id=auth.uid();
select is((select count(*) from public.game_stats_revision where user_id=auth.uid()),0::bigint,'account counter removed');
select is((select count(*) from public.deleted_analysis_generations where user_id=auth.uid()),0::bigint,'deletion records removed');
select * from finish();
rollback;
