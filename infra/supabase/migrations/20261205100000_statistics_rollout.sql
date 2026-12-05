CREATE TABLE public.statistics_rollout (
 singleton boolean PRIMARY KEY DEFAULT true CHECK(singleton),
 version bigint NOT NULL DEFAULT 0,
 stage text NOT NULL DEFAULT 'off' CHECK(stage IN ('off','read','write')),
 paused boolean NOT NULL DEFAULT false
);
INSERT INTO public.statistics_rollout DEFAULT VALUES;
CREATE TABLE public.statistics_overrides (
 user_id uuid PRIMARY KEY REFERENCES auth.users ON DELETE CASCADE,
 stage text NOT NULL CHECK(stage IN ('off','read','write'))
);
CREATE TABLE public.statistics_api_usage (
 user_id uuid REFERENCES auth.users ON DELETE CASCADE,
 day date, api text, operation text, blocked boolean,
 calls bigint NOT NULL,
 PRIMARY KEY(user_id,day,api,operation,blocked)
);
ALTER TABLE public.statistics_rollout ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.statistics_overrides ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.statistics_api_usage ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.statistics_rollout,public.statistics_overrides,public.statistics_api_usage FROM PUBLIC,anon,authenticated;
ALTER TABLE public.game_stats ADD COLUMN protected boolean NOT NULL DEFAULT false;

CREATE FUNCTION public.statistics_stage(p_owner uuid) RETURNS text
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path='' AS $$
BEGIN
 IF auth.uid() IS NULL OR auth.uid() IS DISTINCT FROM p_owner THEN RAISE insufficient_privilege; END IF;
 RETURN (SELECT CASE WHEN paused THEN 'off' ELSE coalesce(o.stage,r.stage) END
 FROM public.statistics_rollout r LEFT JOIN public.statistics_overrides o ON o.user_id=p_owner);
END $$;

CREATE FUNCTION public.admin_statistics_rollout(p_config jsonb DEFAULT NULL) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
BEGIN
 IF p_config IS NOT NULL THEN
   IF jsonb_typeof(p_config->'overrides') IS DISTINCT FROM 'object' THEN RAISE invalid_parameter_value; END IF;
   UPDATE public.statistics_rollout SET stage=p_config->>'stage',paused=(p_config->>'paused')::boolean,version=version+1
    WHERE version=(p_config->>'version')::bigint;
   IF NOT FOUND THEN RAISE EXCEPTION 'stale rollout configuration'; END IF;
   DELETE FROM public.statistics_overrides;
   INSERT INTO public.statistics_overrides SELECT key::uuid,value FROM jsonb_each_text(p_config->'overrides');
 END IF;
 RETURN (WITH recent AS (SELECT * FROM public.statistics_api_usage
    WHERE day >= (now() AT TIME ZONE 'Asia/Tokyo')::date-29),
   counts AS (SELECT api,operation,count(DISTINCT user_id) AS accounts,sum(calls) AS calls,
    coalesce(sum(calls) FILTER(WHERE blocked),0) AS blocked FROM recent GROUP BY api,operation)
   SELECT jsonb_build_object('version',version,'stage',stage,'paused',paused,
    'overrides',coalesce((SELECT jsonb_object_agg(user_id,stage) FROM public.statistics_overrides),'{}'::jsonb),
    'usage',coalesce((SELECT jsonb_agg(to_jsonb(c)) FROM counts c),'[]'::jsonb),
    'mixed',(SELECT count(*) FROM (SELECT user_id FROM recent GROUP BY user_id HAVING count(DISTINCT api)>1) a),
    'protected',(SELECT count(*) FROM public.game_stats WHERE protected))
   FROM public.statistics_rollout);
END $$;
REVOKE ALL ON FUNCTION public.admin_statistics_rollout(jsonb) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.admin_statistics_rollout(jsonb) TO service_role;

CREATE FUNCTION public.count_stats_api(u uuid,a text,op text,denied boolean) RETURNS void
LANGUAGE plpgsql SET search_path='' AS $$
DECLARE today date := (now() AT TIME ZONE 'Asia/Tokyo')::date;
BEGIN
 INSERT INTO public.statistics_api_usage VALUES(u,today,a,op,denied,1)
 ON CONFLICT(user_id,day,api,operation,blocked) DO UPDATE SET calls=statistics_api_usage.calls+1;
 DELETE FROM public.statistics_api_usage WHERE user_id=u AND day<today-29;
END $$;

ALTER FUNCTION public.replace_analysis_generation RENAME TO stats_replace_internal;
ALTER FUNCTION public.delete_analysis_generation RENAME TO stats_delete_internal;
ALTER FUNCTION public.game_stats_page RENAME TO stats_page_internal;
ALTER FUNCTION public.complete_game_stats RENAME TO stats_complete_internal;
REVOKE ALL ON FUNCTION public.stats_replace_internal,public.stats_delete_internal,public.stats_page_internal,
 public.stats_complete_internal,public.count_stats_api FROM PUBLIC,anon,authenticated;

CREATE FUNCTION public.game_stats_page(p_owner uuid,p_after bigint,p_limit int DEFAULT 200)
RETURNS jsonb LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path='' AS $$
BEGIN
 IF public.statistics_stage(p_owner)='off' THEN RAISE EXCEPTION 'statistics disabled'; END IF;
 RETURN public.stats_page_internal(p_owner,p_after,p_limit);
END $$;

CREATE FUNCTION public.complete_game_stats(p_owner uuid,p_hash text,p_generation uuid,p_revision bigint,p_operation uuid,p_stats jsonb)
RETURNS bigint LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
BEGIN
 IF public.statistics_stage(p_owner)<>'write' THEN RAISE EXCEPTION 'statistics writes disabled'; END IF;
 RETURN public.stats_complete_internal(p_owner,p_hash,p_generation,p_revision,p_operation,p_stats);
END $$;

CREATE FUNCTION public.replace_analysis_generation(p_content_hash text,p_generation uuid,p_expected_generation uuid,p_game jsonb,p_problems jsonb)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
DECLARE u uuid:=auth.uid(); denied boolean; answer jsonb;
BEGIN
 IF u IS NULL OR u IS DISTINCT FROM (p_game->>'user_id')::uuid THEN RAISE insufficient_privilege; END IF;
 PERFORM pg_advisory_xact_lock(hashtextextended(u::text||':'||p_content_hash,0));
 denied:=EXISTS(SELECT FROM public.game_stats WHERE user_id=u AND content_hash=p_content_hash AND protected);
 IF denied THEN
   answer:=jsonb_build_object('status','conflict','private_written',false);
 ELSE
   answer:=public.stats_replace_internal(p_content_hash,p_generation,p_expected_generation,p_game-'statistics',p_problems);
 END IF;
 PERFORM public.count_stats_api(u,'old','save',denied);
 RETURN answer;
END $$;

CREATE FUNCTION public.save_stat_game(p_content_hash text,p_generation uuid,p_expected_generation uuid,
 p_game jsonb,p_problems jsonb,p_revision bigint)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
DECLARE u uuid:=auth.uid(); mode text; current_row public.game_stats; answer jsonb; enable boolean;
BEGIN
 IF u IS NULL OR u IS DISTINCT FROM (p_game->>'user_id')::uuid THEN RAISE insufficient_privilege; END IF;
 PERFORM pg_advisory_xact_lock(hashtextextended(u::text||':'||p_content_hash,0));
 SELECT * INTO current_row FROM public.game_stats WHERE user_id=u AND content_hash=p_content_hash;
 mode:=public.statistics_stage(u);
 enable:=mode='write' AND p_game ? 'statistics';
 IF (coalesce(current_row.protected,false) AND NOT enable)
    OR ((mode='write') IS DISTINCT FROM (p_game ? 'statistics'))
    OR (enable AND current_row.revision IS DISTINCT FROM p_revision
        AND NOT EXISTS(SELECT FROM public.analysis_generation_receipts WHERE user_id=u AND content_hash=p_content_hash AND generation=p_generation)) THEN
   answer:=jsonb_build_object('status','conflict','generation',current_row.analysis_generation);
 ELSE
   answer:=public.stats_replace_internal(p_content_hash,p_generation,p_expected_generation,
       CASE WHEN enable THEN p_game ELSE p_game-'statistics' END,p_problems);
   IF enable AND answer->>'status'='applied' THEN
     UPDATE public.game_stats SET protected=true WHERE user_id=u AND content_hash=p_content_hash;
   END IF;
 END IF;
 PERFORM public.count_stats_api(u,'new','save',answer->>'status'='conflict');
 RETURN answer;
END $$;

CREATE FUNCTION public.delete_analysis_generation(p_content_hash text,p_expected_generation uuid,p_delete_generation uuid,p_expected_user_id uuid)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
DECLARE denied boolean; success boolean:=false;
BEGIN
 IF auth.uid() IS NULL OR auth.uid() IS DISTINCT FROM p_expected_user_id THEN RAISE insufficient_privilege; END IF;
 PERFORM pg_advisory_xact_lock(hashtextextended(p_expected_user_id::text||':'||p_content_hash,0));
 denied:=EXISTS(SELECT FROM public.game_stats WHERE user_id=p_expected_user_id AND content_hash=p_content_hash AND protected);
 IF NOT denied THEN success:=public.stats_delete_internal(p_content_hash,p_expected_generation,p_delete_generation,p_expected_user_id); END IF;
 PERFORM public.count_stats_api(p_expected_user_id,'old','delete',denied);
 RETURN success;
END $$;

CREATE OR REPLACE FUNCTION public.delete_stat_game(p_owner uuid,p_hash text,p_generation uuid,p_revision bigint,p_operation uuid)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
DECLARE s public.game_stats; success boolean;
BEGIN
 IF auth.uid() IS NULL OR auth.uid() IS DISTINCT FROM p_owner THEN RAISE insufficient_privilege; END IF;
 PERFORM pg_advisory_xact_lock(hashtextextended(p_owner::text||':'||p_hash,0));
 SELECT * INTO s FROM public.game_stats WHERE user_id=p_owner AND content_hash=p_hash;
 IF EXISTS(SELECT FROM public.deleted_analysis_generations WHERE user_id=p_owner AND content_hash=p_hash) THEN
   success:=true;
 ELSIF (s.protected OR p_revision IS NOT NULL) AND s.revision IS DISTINCT FROM p_revision THEN
   success:=false;
 ELSE
   success:=public.stats_delete_internal(p_hash,p_generation,p_operation,p_owner);
 END IF;
 PERFORM public.count_stats_api(p_owner,'new','delete',NOT success);
 RETURN success;
END $$;

CREATE FUNCTION public.guard_legacy_stats() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
DECLARE u uuid; h text;
BEGIN
 IF TG_OP='DELETE' THEN u:=OLD.user_id; h:=OLD.content_hash;
 ELSE u:=NEW.user_id; h:=NEW.content_hash; END IF;
 IF EXISTS(SELECT FROM auth.users WHERE id=u)
   AND NOT EXISTS(SELECT FROM public.deleted_analysis_generations WHERE user_id=u AND content_hash=h) THEN
   PERFORM pg_advisory_xact_lock(hashtextextended(u::text||':'||h,0));
   IF EXISTS(SELECT FROM public.game_stats WHERE user_id=u AND content_hash=h AND protected) THEN
     RAISE EXCEPTION 'client update required';
   END IF;
   PERFORM public.count_stats_api(u,'old',CASE WHEN TG_OP='DELETE' THEN 'delete' ELSE 'save' END,false);
 END IF;
 IF TG_OP='DELETE' THEN RETURN OLD; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_legacy_stats BEFORE INSERT OR UPDATE OR DELETE ON public.uploaded_games
 FOR EACH ROW EXECUTE FUNCTION public.guard_legacy_stats();
REVOKE ALL ON FUNCTION public.guard_legacy_stats,public.statistics_stage,public.game_stats_page,public.complete_game_stats,
 public.replace_analysis_generation,public.save_stat_game,public.delete_analysis_generation FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.statistics_stage,public.game_stats_page,public.complete_game_stats,
 public.replace_analysis_generation,public.save_stat_game,public.delete_analysis_generation TO authenticated;
