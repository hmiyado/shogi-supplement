-- ドリル解答の所要時間（ミリ秒）を記録する。
-- 旧アプリからの送信では省略（NULL）になるため、NULL許容で後方互換を保つ。

ALTER TABLE public.drill_attempts
    ADD COLUMN IF NOT EXISTS elapsed_ms integer CHECK (elapsed_ms IS NULL OR elapsed_ms >= 0);

ALTER TABLE public.drill_attempts_v2
    ADD COLUMN IF NOT EXISTS elapsed_ms integer CHECK (elapsed_ms IS NULL OR elapsed_ms >= 0);

CREATE OR REPLACE FUNCTION public.record_generation_attempt(
    p_content_hash text, p_generation uuid, p_ply integer, p_attempt jsonb
) RETURNS boolean
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    owner_id uuid := auth.uid();
    target_problem_id uuid;
    attempt public.drill_attempts_v2;
BEGIN
    IF owner_id IS NULL THEN RAISE EXCEPTION 'authentication required' USING ERRCODE = '42501'; END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(owner_id::text || ':' || p_content_hash, 0));
    PERFORM 1 FROM public.uploaded_games_v2 WHERE user_id = owner_id AND content_hash = p_content_hash
        AND analysis_generation = p_generation FOR UPDATE;
    IF NOT FOUND THEN RETURN false; END IF;
    SELECT id INTO target_problem_id FROM public.drill_problems_v2
        WHERE user_id = owner_id AND content_hash = p_content_hash AND ply = p_ply;
    IF NOT FOUND THEN RETURN false; END IF;
    attempt := jsonb_populate_record(NULL::public.drill_attempts_v2, p_attempt);
    IF attempt.user_id IS DISTINCT FROM owner_id THEN
        RAISE EXCEPTION 'owner changed' USING ERRCODE = '42501';
    END IF;
    INSERT INTO public.drill_attempts_v2 (user_id, problem_id, client_attempt_id, user_move_usi,
        is_correct, loss_wp, attempted_at, elapsed_ms)
    VALUES (owner_id, target_problem_id, attempt.client_attempt_id, attempt.user_move_usi,
        attempt.is_correct, attempt.loss_wp, attempt.attempted_at, attempt.elapsed_ms)
    ON CONFLICT (user_id, client_attempt_id) DO NOTHING;
    RETURN EXISTS (SELECT 1 FROM public.drill_attempts_v2 a
        WHERE a.user_id = owner_id AND a.client_attempt_id = attempt.client_attempt_id
        AND a.problem_id = target_problem_id AND a.user_move_usi = attempt.user_move_usi
        AND a.is_correct = attempt.is_correct AND a.loss_wp IS NOT DISTINCT FROM attempt.loss_wp
        AND a.attempted_at = attempt.attempted_at AND a.elapsed_ms IS NOT DISTINCT FROM attempt.elapsed_ms);
END;
$$;
