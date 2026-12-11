package dev.miyado.shogisupplement.mcp

import java.io.File
import java.util.Properties

/**
 * ローカル MCP サーバの接続設定。
 *
 * 引き継ぎコードは環境変数 [ENV_TRANSFER_CODE] から受け取り、
 * Supabase / API 接続先は環境変数（未設定時は任意の設定ファイル / `app/local.properties`）から読む。
 */
data class McpConfig(
    val transferCode: String,
    val apiBaseUrl: String,
    val supabaseUrl: String,
    val supabaseAnonKey: String,
) {
    companion object {
        const val ENV_TRANSFER_CODE = "SHOGI_SUPPLEMENT_TRANSFER_CODE"
        const val ENV_API_BASE_URL = "SHOGI_SUPPLEMENT_API_BASE_URL"
        const val ENV_SUPABASE_URL = "SHOGI_SUPPLEMENT_SUPABASE_URL"
        const val ENV_SUPABASE_ANON_KEY = "SHOGI_SUPPLEMENT_SUPABASE_ANON_KEY"
        const val ENV_CONFIG_FILE = "SHOGI_SUPPLEMENT_CONFIG_FILE"

        fun load(env: Map<String, String> = System.getenv()): McpConfig {
            val fileProps = loadFallbackProperties(env[ENV_CONFIG_FILE])
            val transferCode = env[ENV_TRANSFER_CODE]?.trim().orEmpty()
            require(transferCode.isNotEmpty()) {
                "環境変数 $ENV_TRANSFER_CODE に引き継ぎコードを設定してください"
            }
            val apiBaseUrl = resolveValue(env, ENV_API_BASE_URL, fileProps, "ANALYSIS_BASE_URL")
                .trimEnd('/')
            val supabaseUrl = resolveValue(env, ENV_SUPABASE_URL, fileProps, "SUPABASE_URL")
                .trimEnd('/')
            val supabaseAnonKey = resolveValue(env, ENV_SUPABASE_ANON_KEY, fileProps, "SUPABASE_KEY")
            return McpConfig(
                transferCode = transferCode,
                apiBaseUrl = apiBaseUrl,
                supabaseUrl = supabaseUrl,
                supabaseAnonKey = supabaseAnonKey,
            )
        }

        private fun resolveValue(
            env: Map<String, String>,
            envKey: String,
            props: Properties,
            propKey: String,
        ): String {
            val value = env[envKey]?.trim()?.takeIf { it.isNotEmpty() }
                ?: props.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }
            require(!value.isNullOrEmpty()) {
                "環境変数 $envKey（または設定ファイルの $propKey）が未設定です"
            }
            return value
        }

        private fun loadFallbackProperties(explicitPath: String?): Properties {
            val props = Properties()
            val candidates = listOfNotNull(
                explicitPath?.takeIf { it.isNotBlank() }?.let(::File),
                File("app/local.properties"),
                File("local.properties"),
            )
            val file = candidates.firstOrNull { it.isFile } ?: return props
            file.inputStream().use(props::load)
            return props
        }
    }
}
