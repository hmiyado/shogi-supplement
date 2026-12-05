CREATE TABLE public.game_stats_revision (
    user_id uuid PRIMARY KEY REFERENCES auth.users ON DELETE CASCADE,
    latest_revision bigint NOT NULL
);
CREATE TABLE public.game_stats (
    user_id uuid NOT NULL REFERENCES auth.users ON DELETE CASCADE,
    content_hash text NOT NULL,
    legacy_hash text,
    v2_hash text,
    revision bigint NOT NULL,
    analysis_generation uuid,
    schema_version int NOT NULL DEFAULT 1,
    payload jsonb NOT NULL,
    PRIMARY KEY(user_id, content_hash),
    UNIQUE(user_id, revision),
    CHECK (num_nonnulls(legacy_hash,v2_hash)=1 AND coalesce(legacy_hash,v2_hash)=content_hash),
    FOREIGN KEY(user_id,legacy_hash) REFERENCES public.uploaded_games(user_id,content_hash) ON DELETE CASCADE,
    FOREIGN KEY(user_id,v2_hash) REFERENCES public.uploaded_games_v2(user_id,content_hash) ON DELETE CASCADE
);
CREATE TABLE public.game_stats_receipts (
    user_id uuid NOT NULL REFERENCES auth.users ON DELETE CASCADE,
    operation_id uuid NOT NULL,
    content_hash text NOT NULL,
    kind text NOT NULL,
    digest bytea NOT NULL,
    revision bigint NOT NULL,
    PRIMARY KEY(user_id,operation_id)
);
ALTER TABLE public.game_stats ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.game_stats_revision ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.game_stats_receipts ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.game_stats,public.game_stats_revision,public.game_stats_receipts FROM PUBLIC,anon,authenticated;
ALTER TABLE public.deleted_analysis_generations ADD COLUMN stats_revision bigint;
CREATE UNIQUE INDEX deleted_stats_revision ON public.deleted_analysis_generations(user_id,stats_revision);

CREATE FUNCTION public.next_stats_revision(owner_id uuid) RETURNS bigint
LANGUAGE sql SET search_path='' AS $$
 INSERT INTO public.game_stats_revision VALUES(owner_id,1)
 ON CONFLICT(user_id) DO UPDATE SET latest_revision=game_stats_revision.latest_revision+1
 RETURNING latest_revision;
$$;
REVOKE ALL ON FUNCTION public.next_stats_revision FROM PUBLIC,anon,authenticated;

CREATE FUNCTION public.number_stats_deletion() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
BEGIN
 NEW.stats_revision := public.next_stats_revision(NEW.user_id);
 RETURN NEW;
END $$;
CREATE TRIGGER number_stats_deletion BEFORE INSERT ON public.deleted_analysis_generations
FOR EACH ROW EXECUTE FUNCTION public.number_stats_deletion();
UPDATE public.deleted_analysis_generations SET stats_revision=public.next_stats_revision(user_id);
ALTER TABLE public.deleted_analysis_generations ALTER COLUMN stats_revision SET NOT NULL;

CREATE FUNCTION public.seed_game_stats(g jsonb, modern boolean) RETURNS void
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
 payload=excluded.payload;
END $$;
REVOKE ALL ON FUNCTION public.seed_game_stats FROM PUBLIC,anon,authenticated;

CREATE FUNCTION public.track_game_stats() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
DECLARE modern boolean := TG_TABLE_NAME='uploaded_games_v2';
BEGIN
 IF TG_OP='DELETE' THEN
   IF EXISTS(SELECT 1 FROM auth.users WHERE id=OLD.user_id)
      AND NOT EXISTS(SELECT 1 FROM public.deleted_analysis_generations WHERE user_id=OLD.user_id AND content_hash=OLD.content_hash)
      AND (modern OR NOT EXISTS(SELECT 1 FROM public.uploaded_games_v2 WHERE user_id=OLD.user_id AND content_hash=OLD.content_hash)) THEN
     INSERT INTO public.deleted_analysis_generations(user_id,content_hash,generation)
     VALUES(OLD.user_id,OLD.content_hash,gen_random_uuid()) ON CONFLICT DO NOTHING;
   END IF;
   RETURN OLD;
 END IF;
 IF TG_OP='UPDATE' AND (NEW.content_hash,NEW.user_id) IS DISTINCT FROM (OLD.content_hash,OLD.user_id) THEN
   RAISE EXCEPTION 'immutable game identity';
 END IF;
 IF NOT modern AND EXISTS(SELECT 1 FROM public.deleted_analysis_generations WHERE user_id=NEW.user_id AND content_hash=NEW.content_hash) THEN
   RAISE EXCEPTION 'deleted game';
 END IF;
 PERFORM public.seed_game_stats(to_jsonb(NEW),modern);
 RETURN NEW;
END $$;
CREATE TRIGGER stats_legacy AFTER INSERT OR DELETE OR UPDATE OF user_id,content_hash,side,result,moves_usi,estimated_rating,started_at,analysis_json
 ON public.uploaded_games FOR EACH ROW EXECUTE FUNCTION public.track_game_stats();
CREATE TRIGGER stats_v2 AFTER INSERT OR DELETE OR UPDATE OF analysis_generation,side,result
 ON public.uploaded_games_v2 FOR EACH ROW EXECUTE FUNCTION public.track_game_stats();

DO $$ BEGIN
 PERFORM public.seed_game_stats(to_jsonb(g),false) FROM public.uploaded_games g;
 PERFORM public.seed_game_stats(to_jsonb(g),true) FROM public.uploaded_games_v2 g;
END $$;

CREATE FUNCTION public.game_stats_page(p_owner uuid,p_after bigint,p_limit int DEFAULT 200)
RETURNS jsonb LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path='' AS $$
BEGIN
 IF auth.uid() IS NULL OR auth.uid() IS DISTINCT FROM p_owner THEN RAISE insufficient_privilege; END IF;
 RETURN jsonb_build_object('latest',coalesce((SELECT latest_revision FROM public.game_stats_revision WHERE user_id=p_owner),0),
 'rows',coalesce((SELECT jsonb_agg(to_jsonb(r) ORDER BY revision) FROM (
    SELECT content_hash AS hash, revision, analysis_generation AS generation, payload FROM public.game_stats
     WHERE user_id=p_owner AND revision>p_after
    UNION ALL
    SELECT content_hash,stats_revision,generation,NULL::jsonb FROM public.deleted_analysis_generations
     WHERE user_id=p_owner AND stats_revision>p_after
    ORDER BY revision LIMIT greatest(1,least(p_limit,200))
 ) r),'[]'::jsonb));
END $$;
REVOKE ALL ON FUNCTION public.game_stats_page FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.game_stats_page TO authenticated;

CREATE FUNCTION public.complete_game_stats(p_owner uuid,p_hash text,p_generation uuid,p_revision bigint,p_operation uuid,p_stats jsonb)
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
 OR coalesce((p_stats->>'classifier')::int,0)<coalesce((current_row.payload->>'classifier')::int,0)
 OR (p_stats ? 'moves' AND (p_stats->>'moves')::int IS DISTINCT FROM (current_row.payload->>'moves')::int)
 OR num_nonnulls(sampled,p_stats->>'matched',p_stats->>'blunders') NOT IN (0,3)
 OR (sampled IS NOT NULL AND (p_stats->>'moves') IS NULL)
 OR (p_stats->>'winner') NOT IN ('sente','gote')
 OR (p_stats->>'method')::int NOT IN (0,1)
 OR (p_stats->>'analyzed')::bigint NOT BETWEEN 0 AND 253402300799
 OR sampled<0 OR sampled>(p_stats->>'moves')::int
 OR (p_stats->>'matched')::int NOT BETWEEN 0 AND sampled
 OR (p_stats->>'blunders')::int NOT BETWEEN 0 AND sampled THEN RAISE EXCEPTION 'invalid statistics'; END IF;
 rev := public.next_stats_revision(p_owner);
 UPDATE public.game_stats SET revision=rev,payload=payload || jsonb_strip_nulls(p_stats)
 WHERE user_id=p_owner AND content_hash=p_hash;
 INSERT INTO public.game_stats_receipts VALUES(p_owner,p_operation,p_hash,'complete',fingerprint,rev);
 RETURN rev;
END $$;
REVOKE ALL ON FUNCTION public.complete_game_stats FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.complete_game_stats TO authenticated;
-- 解析世代の再送では派生問題・回答を再作成しない。旧方式のテーブルへは書き込まない。
CREATE OR REPLACE FUNCTION public.replace_analysis_generation(
    p_content_hash text, p_generation uuid, p_expected_generation uuid,
    p_game jsonb, p_problems jsonb
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    owner_id uuid := auth.uid();
    current_generation uuid;
    prior_fingerprint bytea;
    prior_private_written boolean;
    stable_payload jsonb;
    game_row public.uploaded_games_v2;
    inserted boolean;
BEGIN
    IF owner_id IS NULL THEN RAISE EXCEPTION 'authentication required' USING ERRCODE = '42501'; END IF;
    IF (p_game->>'user_id')::uuid IS DISTINCT FROM owner_id THEN
        RAISE EXCEPTION 'owner changed' USING ERRCODE = '42501';
    END IF;
    IF p_generation IS NULL OR p_content_hash IS NULL OR p_content_hash !~ '^[0-9a-f]{64}$'
       OR p_game IS NULL OR jsonb_typeof(p_game) <> 'object'
       OR p_problems IS NULL OR jsonb_typeof(p_problems) <> 'array'
       OR jsonb_array_length(p_problems) > 10000
       OR pg_column_size(p_game) > 524288 OR pg_column_size(p_problems) > 4194304 THEN
        RAISE EXCEPTION 'invalid analysis snapshot' USING ERRCODE = '22023';
    END IF;
    -- 行がまだない初回送信も、同じ所有者・棋譜の送信同士で直列化する。
    PERFORM pg_advisory_xact_lock(hashtextextended(owner_id::text || ':' || p_content_hash, 0));
    SELECT analysis_generation INTO current_generation FROM public.uploaded_games_v2
        WHERE user_id = owner_id AND content_hash = p_content_hash FOR UPDATE;
    inserted := NOT FOUND;
    IF inserted THEN
        SELECT generation INTO current_generation FROM public.deleted_analysis_generations
            WHERE user_id = owner_id AND content_hash = p_content_hash;
    END IF;
    -- 暗号文はnonceで変わるため再送の同一性に含めない。検討は専用CASが所有する。
    stable_payload := jsonb_build_object('game', p_game - ARRAY['statistics', 'private_enc', 'id', 'user_id',
        'content_hash', 'created_at', 'analysis_generation'], 'problems', p_problems);
    SELECT fingerprint, initial_private_written INTO prior_fingerprint, prior_private_written FROM public.analysis_generation_receipts
        WHERE user_id = owner_id AND content_hash = p_content_hash AND generation = p_generation;
    IF FOUND THEN
        IF prior_fingerprint IS DISTINCT FROM sha256(convert_to(stable_payload::text, 'UTF8')) THEN
            RAISE EXCEPTION 'generation payload mismatch' USING ERRCODE = '22023';
        END IF;
        RETURN jsonb_build_object('status', CASE WHEN current_generation = p_generation
            THEN 'already_applied' ELSE 'superseded' END, 'generation', current_generation,
            'private_written', false, 'initial_private_written', prior_private_written) ||
        CASE WHEN p_game ? 'statistics' THEN jsonb_build_object('statistic',
          (SELECT jsonb_build_object('hash',content_hash,'revision',revision,'generation',analysis_generation,'payload',payload)
           FROM public.game_stats WHERE user_id=owner_id AND content_hash=p_content_hash)) ELSE '{}'::jsonb END;
    END IF;
    IF current_generation IS DISTINCT FROM p_expected_generation THEN
        RETURN jsonb_build_object('status', 'conflict', 'generation', current_generation,
            'private_written', false);
    END IF;
    game_row := jsonb_populate_record(NULL::public.uploaded_games_v2, p_game);
    IF inserted THEN
    INSERT INTO public.uploaded_games_v2 (
        user_id, content_hash, moves_usi, move_times, headers, result, source_place, side,
        private_enc, rating_service, rating_raw, rating_rule, rating_declared_at, user_rank,
        opponent_rank, started_at, time_control, byoyomi, estimated_rating,
        rating_sample_moves, move_count, coef_version, analysis_json, engine_meta, analysis_generation
    ) VALUES (
        owner_id, p_content_hash, game_row.moves_usi, game_row.move_times, game_row.headers,
        game_row.result, game_row.source_place, game_row.side, game_row.private_enc,
        game_row.rating_service, game_row.rating_raw, game_row.rating_rule, game_row.rating_declared_at,
        game_row.user_rank, game_row.opponent_rank, game_row.started_at, game_row.time_control,
        game_row.byoyomi, game_row.estimated_rating, game_row.rating_sample_moves, game_row.move_count,
        game_row.coef_version, game_row.analysis_json, game_row.engine_meta, p_generation
    );
    ELSE
        UPDATE public.uploaded_games_v2 SET
            moves_usi = game_row.moves_usi, move_times = game_row.move_times, headers = game_row.headers,
            result = game_row.result, source_place = game_row.source_place, side = game_row.side,
            rating_service = game_row.rating_service, rating_raw = game_row.rating_raw,
            rating_rule = game_row.rating_rule, rating_declared_at = game_row.rating_declared_at,
            user_rank = game_row.user_rank, opponent_rank = game_row.opponent_rank,
            started_at = game_row.started_at, time_control = game_row.time_control, byoyomi = game_row.byoyomi,
            estimated_rating = game_row.estimated_rating, rating_sample_moves = game_row.rating_sample_moves,
            move_count = game_row.move_count, coef_version = game_row.coef_version,
            analysis_json = game_row.analysis_json, engine_meta = game_row.engine_meta,
            analysis_generation = p_generation
        WHERE user_id = owner_id AND content_hash = p_content_hash;
    END IF;
    DELETE FROM public.drill_problems_v2 WHERE user_id = owner_id AND content_hash = p_content_hash;
    INSERT INTO public.drill_problems_v2 (user_id, content_hash, ply, side, sfen_before, move_usi,
        best_usi, loss_wp, category, verdict, note, problem_type, priority, second_usi, second_cp)
    SELECT owner_id, p_content_hash, p.ply, p.side, p.sfen_before, p.move_usi, p.best_usi,
        p.loss_wp, p.category, p.verdict, p.note, p.problem_type, p.priority, p.second_usi, p.second_cp
    FROM jsonb_populate_recordset(NULL::public.drill_problems_v2, p_problems) p;
    INSERT INTO public.analysis_generation_receipts VALUES
        (owner_id, p_content_hash, p_generation, sha256(convert_to(stable_payload::text, 'UTF8')), inserted);
    DELETE FROM public.deleted_analysis_generations WHERE user_id = owner_id AND content_hash = p_content_hash;
    IF p_game ? 'statistics' THEN
        PERFORM public.complete_game_stats(owner_id,p_content_hash,p_generation,
            (SELECT revision FROM public.game_stats WHERE user_id=owner_id AND content_hash=p_content_hash),
            p_generation,p_game->'statistics');
    END IF;
    RETURN jsonb_build_object('status', 'applied', 'generation', p_generation, 'private_written', inserted) ||
        CASE WHEN p_game ? 'statistics' THEN jsonb_build_object('statistic',
          (SELECT jsonb_build_object('hash',content_hash,'revision',revision,'generation',analysis_generation,'payload',payload)
           FROM public.game_stats WHERE user_id=owner_id AND content_hash=p_content_hash)) ELSE '{}'::jsonb END;
END;
$$;

CREATE OR REPLACE FUNCTION public.delete_analysis_generation(
    p_content_hash text, p_expected_generation uuid, p_delete_generation uuid, p_expected_user_id uuid
) RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    owner_id uuid := auth.uid();
    current_generation uuid;
BEGIN
    IF owner_id IS NULL THEN RAISE EXCEPTION 'authentication required' USING ERRCODE = '42501'; END IF;
    IF p_expected_user_id IS DISTINCT FROM owner_id THEN RAISE EXCEPTION 'owner changed' USING ERRCODE = '42501'; END IF;
    IF p_delete_generation IS NULL OR p_content_hash IS NULL OR p_content_hash !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'invalid deletion' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(owner_id::text || ':' || p_content_hash, 0));
    SELECT generation INTO current_generation FROM public.deleted_analysis_generations
        WHERE user_id = owner_id AND content_hash = p_content_hash;
    IF FOUND THEN RETURN current_generation = p_delete_generation; END IF;
    SELECT analysis_generation INTO current_generation FROM public.uploaded_games_v2
        WHERE user_id = owner_id AND content_hash = p_content_hash FOR UPDATE;
    IF current_generation IS DISTINCT FROM p_expected_generation THEN RETURN false; END IF;
    -- 存在しない棋譜も削除要求と競合する初回送信から保護する。
    INSERT INTO public.deleted_analysis_generations(user_id,content_hash,generation) VALUES (owner_id, p_content_hash, p_delete_generation);
    DELETE FROM public.uploaded_games WHERE user_id=owner_id AND content_hash=p_content_hash;
    DELETE FROM public.uploaded_games_v2 WHERE user_id = owner_id AND content_hash = p_content_hash;
    RETURN true;
END;
$$;


REVOKE ALL ON FUNCTION public.number_stats_deletion(), public.track_game_stats() FROM PUBLIC,anon,authenticated;

CREATE FUNCTION public.delete_stat_game(p_owner uuid,p_hash text,p_generation uuid,p_revision bigint,p_operation uuid)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
BEGIN
 IF auth.uid() IS NULL OR auth.uid() IS DISTINCT FROM p_owner THEN RAISE insufficient_privilege; END IF;
 PERFORM pg_advisory_xact_lock(hashtextextended(p_owner::text || ':' || p_hash,0));
 IF EXISTS(SELECT 1 FROM public.deleted_analysis_generations WHERE user_id=p_owner AND content_hash=p_hash)
 THEN RETURN true; END IF;
 IF NOT EXISTS(SELECT 1 FROM public.game_stats WHERE user_id=p_owner AND content_hash=p_hash AND revision=p_revision
     AND analysis_generation IS NOT DISTINCT FROM p_generation) THEN RETURN false; END IF;
 RETURN public.delete_analysis_generation(p_hash,p_generation,p_operation,p_owner);
END $$;
REVOKE ALL ON FUNCTION public.delete_stat_game FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.delete_stat_game TO authenticated;

CREATE INDEX pending_stats_openings ON public.game_stats(user_id,content_hash)
 WHERE coalesce((payload->>'classifier')::int,0)<1;

CREATE FUNCTION public.pending_stats_openings() RETURNS jsonb
LANGUAGE sql STABLE SECURITY DEFINER SET search_path='' AS $$
 SELECT coalesce(jsonb_agg(to_jsonb(r)),'[]'::jsonb) FROM (
    SELECT s.user_id AS owner,s.content_hash AS hash,s.revision,
       coalesce(v.moves_usi,l.moves_usi) AS moves,
       coalesce(v.headers,l.headers)->>'手合割' AS handicap
    FROM public.game_stats s
    LEFT JOIN public.uploaded_games_v2 v ON (v.user_id,v.content_hash)=(s.user_id,s.v2_hash)
    LEFT JOIN public.uploaded_games l ON (l.user_id,l.content_hash)=(s.user_id,s.legacy_hash)
    WHERE coalesce((s.payload->>'classifier')::int,0)<1 ORDER BY s.user_id,s.content_hash LIMIT 32
 ) r;
$$;

CREATE FUNCTION public.save_stats_opening(p_owner uuid,p_hash text,p_revision bigint,p_black jsonb,p_white jsonb)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
BEGIN
 PERFORM pg_advisory_xact_lock(hashtextextended(p_owner::text || ':' || p_hash,0));
 UPDATE public.game_stats SET payload=payload||jsonb_build_object('classifier',1,'black',p_black,'white',p_white),
    revision=public.next_stats_revision(p_owner)
 WHERE user_id=p_owner AND content_hash=p_hash AND revision=p_revision AND coalesce((payload->>'classifier')::int,0)<1;
 RETURN FOUND;
END $$;
REVOKE ALL ON FUNCTION public.pending_stats_openings(), public.save_stats_opening(uuid,text,bigint,jsonb,jsonb) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.pending_stats_openings(), public.save_stats_opening(uuid,text,bigint,jsonb,jsonb) TO service_role;
