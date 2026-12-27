-- 棋譜の内容が同じなら戦型の判定も変わらないため、解析の置換後も判定結果を引き継ぐ。
CREATE OR REPLACE FUNCTION public.seed_game_stats(g jsonb, modern boolean) RETURNS void
LANGUAGE plpgsql SET search_path='' AS $$
DECLARE
 u uuid := (g->>'user_id')::uuid;
 h text := g->>'content_hash';
 n int := coalesce((g->>'move_count')::int,jsonb_array_length(g->'moves_usi'));
BEGIN
 IF NOT modern AND (EXISTS(SELECT 1 FROM public.deleted_analysis_generations WHERE user_id=u AND content_hash=h)
    OR EXISTS(SELECT 1 FROM public.uploaded_games_v2 WHERE user_id=u AND content_hash=h)) THEN RETURN; END IF;
 INSERT INTO public.game_stats(user_id,content_hash,legacy_hash,v2_hash,revision,analysis_generation,payload)
 VALUES(u,h,CASE WHEN NOT modern THEN h END,CASE WHEN modern THEN h END,public.next_stats_revision(u),
 (g->>'analysis_generation')::uuid,jsonb_build_object(
 'winner',CASE WHEN g->>'result' IN ('投了','切れ負け','時間切れ','反則負け','詰み','反則')
   THEN CASE WHEN n%2=0 THEN 'gote' ELSE 'sente' END END,
 'draw',coalesce(g->>'result' IN ('千日手','持将棋','引き分け'),false),
 'side',g->'side','rating',g->'estimated_rating','coef',g->'coef_version',
 'played',extract(epoch FROM (g->>'started_at')::timestamptz)::bigint,
 'source',g->'source_place','time',g->'time_control',
 'moves',coalesce((n + CASE WHEN g->>'side'='sente' THEN 1 ELSE 0 END)/2,0)))
 ON CONFLICT(user_id,content_hash) DO UPDATE SET legacy_hash=excluded.legacy_hash,
 v2_hash=excluded.v2_hash,revision=excluded.revision,analysis_generation=excluded.analysis_generation,
 payload=excluded.payload || coalesce((SELECT jsonb_object_agg(key,value) FROM jsonb_each(game_stats.payload)
    WHERE key IN ('classifier','black','white')),'{}'::jsonb);
END $$;

-- Why not 古い版の判定を拒否する: 判定の版が古いアプリは送信のたびに失敗し、統計の同期が進まなくなる。
CREATE OR REPLACE FUNCTION public.stats_complete_internal(p_owner uuid,p_hash text,p_generation uuid,p_revision bigint,p_operation uuid,p_stats jsonb)
RETURNS bigint LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
DECLARE
 current_row public.game_stats;
 receipt public.game_stats_receipts;
 fingerprint bytea := sha256(convert_to(jsonb_build_array(p_hash,p_generation,p_revision,p_stats)::text,'UTF8'));
 rev bigint;
 sampled int := (p_stats->>'sampled')::int;
BEGIN
 IF auth.uid() IS NULL OR auth.uid() IS DISTINCT FROM p_owner THEN RAISE insufficient_privilege; END IF;
 PERFORM pg_advisory_xact_lock(hashtextextended(p_owner::text || ':' || p_hash,0));
 SELECT * INTO receipt FROM public.game_stats_receipts WHERE user_id=p_owner AND operation_id=p_operation;
 IF FOUND THEN
   IF receipt.digest<>fingerprint THEN RAISE EXCEPTION 'operation reused'; END IF;
   RETURN receipt.revision;
 END IF;
 SELECT * INTO current_row FROM public.game_stats WHERE user_id=p_owner AND content_hash=p_hash FOR UPDATE;
 IF NOT FOUND OR current_row.analysis_generation IS DISTINCT FROM p_generation OR current_row.revision IS DISTINCT FROM p_revision THEN RETURN NULL; END IF;
 IF jsonb_typeof(p_stats) IS DISTINCT FROM 'object' OR octet_length(p_stats::text)>16384
 OR p_stats - ARRAY['side','rating','coef','played','analyzed','source','time','moves','winner','draw','black','white','classifier','sampled','matched','blunders','method'] <> '{}'::jsonb
 OR p_stats->>'side' IS DISTINCT FROM current_row.payload->>'side'
 OR p_stats->>'rating' IS DISTINCT FROM current_row.payload->>'rating'
 OR (p_stats ? 'moves' AND (p_stats->>'moves')::int IS DISTINCT FROM (current_row.payload->>'moves')::int)
 OR num_nonnulls(sampled,p_stats->>'matched',p_stats->>'blunders') NOT IN (0,3)
 OR (sampled IS NOT NULL AND (p_stats->>'moves') IS NULL)
 OR (p_stats->>'winner') NOT IN ('sente','gote')
 OR (p_stats->>'method')::int NOT IN (0,1)
 OR (p_stats->>'analyzed')::bigint NOT BETWEEN 0 AND 253402300799
 OR sampled<0 OR sampled>(p_stats->>'moves')::int
 OR (p_stats->>'matched')::int NOT BETWEEN 0 AND sampled
 OR (p_stats->>'blunders')::int NOT BETWEEN 0 AND sampled THEN RAISE EXCEPTION 'invalid statistics'; END IF;
 IF coalesce((p_stats->>'classifier')::int,0)<coalesce((current_row.payload->>'classifier')::int,0) THEN
   p_stats := p_stats - ARRAY['classifier','black','white'];
 ELSIF (p_stats->>'classifier')::int>coalesce((current_row.payload->>'classifier')::int,0) THEN
   current_row.payload := current_row.payload - ARRAY['black','white'];
 END IF;
 rev := public.next_stats_revision(p_owner);
 UPDATE public.game_stats SET revision=rev,payload=current_row.payload || jsonb_strip_nulls(p_stats)
 WHERE user_id=p_owner AND content_hash=p_hash;
 INSERT INTO public.game_stats_receipts VALUES(p_owner,p_operation,p_hash,'complete',fingerprint,rev);
 RETURN rev;
END $$;

DROP FUNCTION public.pending_stats_openings();
DROP FUNCTION public.save_stats_opening(uuid,text,bigint,jsonb,jsonb);
DROP INDEX public.pending_stats_openings;
CREATE INDEX stats_opening_classifier ON public.game_stats((coalesce((payload->>'classifier')::int,0)),user_id,content_hash);

-- 判定の版は実行するWorkerが渡す。SQLに固定すると、古いWorkerの判定結果に新しい版が付く。
CREATE FUNCTION public.pending_stats_openings(p_classifier int) RETURNS jsonb
LANGUAGE sql STABLE SECURITY DEFINER SET search_path='' AS $$
 SELECT coalesce(jsonb_agg(to_jsonb(r)),'[]'::jsonb) FROM (
    SELECT s.user_id AS owner,s.content_hash AS hash,s.revision,
       coalesce(v.moves_usi,l.moves_usi) AS moves,
       coalesce(v.headers,l.headers)->>'手合割' AS handicap
    FROM public.game_stats s
    LEFT JOIN public.uploaded_games_v2 v ON (v.user_id,v.content_hash)=(s.user_id,s.v2_hash)
    LEFT JOIN public.uploaded_games l ON (l.user_id,l.content_hash)=(s.user_id,s.legacy_hash)
    WHERE coalesce((s.payload->>'classifier')::int,0)<p_classifier ORDER BY s.user_id,s.content_hash LIMIT 32
 ) r;
$$;

CREATE FUNCTION public.save_stats_opening(p_owner uuid,p_hash text,p_revision bigint,p_classifier int,p_black jsonb,p_white jsonb)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
BEGIN
 PERFORM pg_advisory_xact_lock(hashtextextended(p_owner::text || ':' || p_hash,0));
 UPDATE public.game_stats SET payload=payload||jsonb_build_object('classifier',p_classifier,'black',p_black,'white',p_white),
    revision=public.next_stats_revision(p_owner)
 WHERE user_id=p_owner AND content_hash=p_hash AND revision=p_revision
    AND coalesce((payload->>'classifier')::int,0)<p_classifier;
 RETURN FOUND;
END $$;
REVOKE ALL ON FUNCTION public.pending_stats_openings(int), public.save_stats_opening(uuid,text,bigint,int,jsonb,jsonb) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.pending_stats_openings(int), public.save_stats_opening(uuid,text,bigint,int,jsonb,jsonb) TO service_role;
