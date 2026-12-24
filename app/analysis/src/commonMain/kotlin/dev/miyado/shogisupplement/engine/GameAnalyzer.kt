package dev.miyado.shogisupplement.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** エンジンの実行条件と成果物を識別する来歴。取得できない経路ではnullになる。 */
@Serializable
data class AnalysisEngineMeta(
    @SerialName("engine_rev") val engineRev: String,
    @SerialName("eval_sha256") val evalSha256: String,
    val nodes: Int,
    val threads: Int,
    @SerialName("multi_pv") val multiPv: Int,
    @SerialName("usi_hash") val usiHash: Int,
    @SerialName("fv_scale") val fvScale: Int,
    @SerialName("condition_name") val conditionName: String = "",
    @SerialName("engine_id") val engineId: String? = null,
    @SerialName("analysis_version") val analysisVersion: Int? = null,
)

/** 1局の全局面解析と、その解析に使った来歴。 */
data class GameAnalysisResult(
    val positions: List<List<PvInfo>>,
    val engineMeta: AnalysisEngineMeta? = null,
)

/**
 * 1局の全局面を解析して局面ごとの結果を返す契約。
 */
interface GameAnalyzer {
    val analysisVersion: AnalysisVersion get() = AnalysisVersion.LEGACY


    /** @param moves 棋譜のUSI手列。 @param onPositionResult 局面ごとの結果。 @param onProgress 進捗。 @return 局面順のMultiPV結果と解析来歴。 */
    suspend fun analyzeGame(
        moves: List<String>,
        forceReanalysis: Boolean = false,
        requestId: String? = null,
        onPositionResult: ((ply: Int, pvs: List<PvInfo>) -> Unit)? = null,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): GameAnalysisResult
}
