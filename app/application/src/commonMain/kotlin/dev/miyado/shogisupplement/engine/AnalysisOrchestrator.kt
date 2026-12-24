package dev.miyado.shogisupplement.engine

import dev.miyado.shogisupplement.blunder.BlunderJudge
import dev.miyado.shogisupplement.blunder.Score
import dev.miyado.shogisupplement.crash.CrashReporter
import dev.miyado.shogisupplement.crash.NoopCrashReporter
import dev.miyado.shogisupplement.crash.isAlreadyReported
import dev.miyado.shogisupplement.db.GameRepository
import dev.miyado.shogisupplement.db.PositionEvalRow
import dev.miyado.shogisupplement.judge.CoefficientTable
import dev.miyado.shogisupplement.kifu.KifParser
import dev.miyado.shogisupplement.kifu.KifuDecomposer
import dev.miyado.shogisupplement.kifu.KifuParseException
import dev.miyado.shogisupplement.pipeline.ReportPipeline
import dev.miyado.shogisupplement.pipeline.toPositionEval
import dev.miyado.shogisupplement.opening.OpeningClassifier
import dev.miyado.shogisupplement.util.sha256Hex
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 判定ロジック・係数表・解析条件（go nodes 400000 / Threads=1 / MultiPV=2 / FV_SCALE=20）は
 * [GameAnalyzer] と [ReportPipeline] が保持し、この層では変更しない。
 */
class AnalysisOrchestrator(
    private val repository: GameRepository,
    private val coefTable: CoefficientTable,
    private val analyzer: GameAnalyzer,
    private val crashReporter: CrashReporter = NoopCrashReporter,
) {

    /** [analyzeAndSave] の結果。 */
    sealed class Outcome {
        /**
         * 解析完了（または既存game_idが見つかったため再解析をスキップ）。
         * @param alreadyExisted true = content_hash が既存レコードと一致し、再解析せずそのgame_idを返した
         */
        data class Completed(val gameId: Long, val alreadyExisted: Boolean) : Outcome()

        /**
         * @param message 元の診断メッセージ。表示文言はUIで解決する。
         * @param reason 失敗理由。省略時は [AnalysisFailureReason.Unknown]。
         */
        data class Failed(
            val message: String,
            val reason: AnalysisFailureReason = AnalysisFailureReason.Unknown,
            val remoteError: RemoteAnalysisException? = null,
        ) : Outcome()
    }

    /**
     * @param contentHash nullならKIFから算出。非nullは再構成で原本と書式が変わる場合の原本ハッシュ。
     * @param sourcePlaceOverride nullならKIFから判定。非nullは再構成で失われた出典の正規化済み値。
     * @param onPositionResult 局面ごとの中間結果。nullは進捗を表示しないホストで、テンポを作らず解析する。
     */
    suspend fun analyzeAndSave(
        kifContent: String,
        fileName: String,
        userSide: String? = null,
        ratingService: String? = null,
        ratingRaw: Long? = null,
        ratingRule: String? = null,
        contentHash: String? = null,
        sourcePlaceOverride: String? = null,
        /** true only for an explicit user-requested reanalysis. */
        forceReanalysis: Boolean = false,
        /** One explicit request's stable id, reused after transport/session retry. */
        requestId: String? = null,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        onPositionResult: ((ply: Int, pvs: List<PvInfo>) -> Unit)? = null,
    ): Outcome {
        return try {
            val effectiveContentHash = contentHash ?: sha256Hex(kifContent)
            requestId?.let { id ->
                repository.getAppliedAnalysis(effectiveContentHash, id)?.let {
                    return Outcome.Completed(it, alreadyExisted = true)
                }
            }

            val existingId = repository.getByHash(effectiveContentHash)
            val existing = existingId?.let(repository::getGameById)
            if (!forceReanalysis && existingId != null && existing?.analysisStatus == dev.miyado.shogisupplement.db.GameAnalysisStatus.COMPLETED) {
                return Outcome.Completed(existingId, alreadyExisted = true)
            }

            val version = analyzer.analysisVersion
            check(version != AnalysisVersion.UNSUPPORTED)
            existing?.storedAnalysisVersion()?.let { check(it == version) }
            val game = KifParser().parse(kifContent)

            // Why not 届いた順にそのまま渡す: 並列ワーカーの完了はまとまって届くため、
            // 盤が数手ぶん飛んでから止まる見え方になる。一定間隔で1手ずつ出す。
            val analyzed = if (onPositionResult == null) {
                analyzer.analyzeGame(
                    moves = game.moves,
                    onProgress = onProgress,
                    forceReanalysis = forceReanalysis,
                    requestId = requestId,
                )
            } else {
                coroutineScope {
                    val pacer = PositionRevealPacer(onPositionResult)
                    val pacing = launch { pacer.pace() }
                    val analyzed = analyzer.analyzeGame(
                        moves = game.moves,
                        onPositionResult = pacer::submit,
                        onProgress = onProgress,
                        forceReanalysis = forceReanalysis,
                        requestId = requestId,
                    )
                    pacing.cancelAndJoin()
                    pacer.revealRemaining()
                    analyzed
                }
            }
            val allPv = analyzed.positions
            val engineMetaJson = analyzed.engineMeta?.let { Json.encodeToString(it) }
            check(AnalysisVersion.read(engineMetaJson) == version)

            // 再解析なしで第2候補まで判定できるよう、MultiPV=2の結果を保持する。
            val evals = allPv.map { pvList -> pvList.toPositionEval() }

            val sides = if (userSide != null) setOf(userSide) else setOf("sente", "gote")
            val analysisResult = ReportPipeline.analyze(
                moves = game.moves,
                evals = evals,
                sides = sides,
                coef = coefTable,
                version = version,
            )

            val source = KifuDecomposer.classifySource(kifContent, game.headers["場所"], game.headers["棋戦"])
            val players = KifuDecomposer.resolvePlayers(source, game.headers)

            val opening = when (userSide) {
                "sente" -> OpeningClassifier.classify(game.moves).black
                "gote" -> OpeningClassifier.classify(game.moves).white
                else -> null
            }
            // 判定が付かなかった対局は列を空のままにする。画面の絞り込みは保存済みの値から
            // 選択肢を作るため、「未分類」を保存すると選べる項目として出てしまう。
            fun classified(value: String?): String? = value?.takeIf { it != OpeningClassifier.UNCLASSIFIED }

            val saveRequest = GameRepository.AnalysisSaveRequest(
                requestId = requestId,
                fileName = fileName,
                contentHash = effectiveContentHash,
                moves = game.moves,
                headers = players.headers,
                reports = analysisResult.reports,
                rating = analysisResult.estimatedRating,
                ratingSampleMoves = analysisResult.ratingSampleMoves,
                coefVersion = coefTable.version,
                kifText = kifContent,
                userSide = userSide,
                ratingService = ratingService,
                ratingRaw = ratingRaw,
                ratingRule = ratingRule,
                // 「場所」には対局識別URLが入り得るため保存せず、正規化した出典だけを残す。
                sourcePlace = sourcePlaceOverride ?: source.wireValue,
                gameWinner = game.winner,
                endReason = game.endReason,
                openingStyle = classified(opening?.style),
                openingCastle = classified(opening?.castle),
                // 並び順は代表の戦型から。画面はこの順のまま並べて出す。
                openingTags = opening?.tags?.let { tags ->
                    val ordered = OpeningClassifier.PRIMARY_STYLE_PRIORITY.filter { it in tags }
                    (ordered + (tags - ordered.toSet()).sorted()).joinToString("|")
                },
                senteRating = players.senteRating,
                goteRating = players.goteRating,
                timeControlRaw = game.headers["持ち時間"],
                timeControlByoyomiRaw = game.headers["秒読み"],
                engineMetaJson = engineMetaJson,
            )

            // 評価値はsente視点に正規化し、後からの計算に必要な第2候補も保存する。
            val positionEvalRows = evals.mapIndexedNotNull { t, posEval ->
                val score = posEval.score ?: return@mapIndexedNotNull null
                val flip = t % 2 == 1
                val bestUsi = posEval.pv.firstOrNull()
                val (secondScoreCp, secondMateIn) = when (val pv2Score = posEval.pv2Score) {
                    null -> null to null
                    is Score.Cp -> BlunderJudge.toCp(pv2Score).let { if (flip) -it else it } to null
                    is Score.Mate -> null to pv2Score.plies.let { if (flip) -it else it }
                }
                when (score) {
                    is Score.Cp -> PositionEvalRow(
                        ply = t,
                        scoreCp = BlunderJudge.toCp(score).let { if (flip) -it else it },
                        mateIn = null,
                        bestUsi = bestUsi,
                        secondScoreCp = secondScoreCp,
                        secondMateIn = secondMateIn,
                        secondUsi = posEval.pv2MoveUsi,
                        mateVerified = false,
                        secondMateVerified = (posEval.pv2Score as? Score.Mate)?.verified == true,
                    )
                    is Score.Mate -> PositionEvalRow(
                        ply = t,
                        scoreCp = null,
                        mateIn = score.plies.let { if (flip) -it else it },
                        bestUsi = bestUsi,
                        secondScoreCp = secondScoreCp,
                        secondMateIn = secondMateIn,
                        secondUsi = posEval.pv2MoveUsi,
                        mateVerified = score.verified,
                        secondMateVerified = (posEval.pv2Score as? Score.Mate)?.verified == true,
                    )
                }
            }
            val gameId = repository.saveAnalysisAtomically(
                saveRequest.copy(positionEvalRows = positionEvalRows),
            )

            Outcome.Completed(gameId, alreadyExisted = false)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // キャンセルは失敗結果へ変換せず、構造化並行性を保つため必ず伝播させる。
            throw e
        } catch (e: Exception) {
            // 想定内のリモート失敗は二重報告しない。KIF解析失敗は棋譜断片を含み得るため送信しない。
            // その他の未報告例外だけをクラッシュレポートへ送る。
            val expected = e is RemoteAnalysisException || e is KifuParseException
            if (!expected && !e.isAlreadyReported()) {
                crashReporter.captureException(e)
            }
            Outcome.Failed(e.message.orEmpty(), AnalysisFailureReason.from(e), e as? RemoteAnalysisException)
        }
    }
}

/** 復元待ちの棋譜も保存時の方式に固定する。新規の未解析棋譜だけが端末の既定方式を使える。 */
fun dev.miyado.shogisupplement.db.GameRecord.storedAnalysisVersion(): AnalysisVersion? =
    if (analysisStatus == dev.miyado.shogisupplement.db.GameAnalysisStatus.COMPLETED ||
        engineMetaJson != null || uploadedAt != null
    ) AnalysisVersion.read(engineMetaJson) else null
