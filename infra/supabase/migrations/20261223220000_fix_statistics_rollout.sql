CREATE OR REPLACE FUNCTION public.admin_statistics_rollout(p_config jsonb DEFAULT NULL) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path='' AS $$
BEGIN
 IF p_config IS NOT NULL THEN
   IF jsonb_typeof(p_config->'overrides') IS DISTINCT FROM 'object' THEN RAISE invalid_parameter_value; END IF;
   UPDATE public.statistics_rollout SET stage=p_config->>'stage',paused=(p_config->>'paused')::boolean,version=version+1
    WHERE version=(p_config->>'version')::bigint;
   IF NOT FOUND THEN RAISE EXCEPTION 'stale rollout configuration'; END IF;
   DELETE FROM public.statistics_overrides AS existing
    WHERE NOT EXISTS (
      SELECT 1 FROM jsonb_object_keys(p_config->'overrides') AS incoming(id)
      WHERE incoming.id::uuid = existing.user_id
    );
   INSERT INTO public.statistics_overrides AS existing (user_id, stage)
    SELECT key::uuid, value FROM jsonb_each_text(p_config->'overrides')
    ON CONFLICT (user_id) DO UPDATE SET stage = excluded.stage
    WHERE existing.stage IS DISTINCT FROM excluded.stage;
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
