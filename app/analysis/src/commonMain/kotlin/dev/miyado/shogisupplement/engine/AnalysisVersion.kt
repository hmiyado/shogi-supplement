package dev.miyado.shogisupplement.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** 保存した評価値の解釈。エンジンのリビジョンや表示名から推測しない。 */
enum class AnalysisVersion {
    LEGACY, KUROGANE_V2, UNSUPPORTED;

    companion object {
        fun read(metadata: String?): AnalysisVersion {
            if (metadata == null) return LEGACY
            val fields = runCatching { Json.parseToJsonElement(metadata).jsonObject }
                .getOrNull() ?: return UNSUPPORTED
            val id = fields["engine_id"]
            val version = fields["analysis_version"]
            return when {
                id == null && version == null -> LEGACY
                id == JsonPrimitive("kurogane") && version == JsonPrimitive(2) -> KUROGANE_V2
                else -> UNSUPPORTED
            }
        }
    }
}
