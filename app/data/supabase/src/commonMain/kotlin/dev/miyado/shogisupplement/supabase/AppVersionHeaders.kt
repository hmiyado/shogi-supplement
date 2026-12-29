package dev.miyado.shogisupplement.supabase

import dev.miyado.shogisupplement.api.ApiHeaders
import dev.miyado.shogisupplement.policy.currentBuildNumber
import io.github.jan.supabase.SupabaseClientBuilder
import io.github.jan.supabase.annotations.SupabaseInternal
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header

/** @param platform `app_policy.platform` と同じ語彙。 */
@OptIn(SupabaseInternal::class)
fun SupabaseClientBuilder.sendAppVersion(platform: String, build: Int = currentBuildNumber()) {
    httpConfig {
        defaultRequest {
            header(ApiHeaders.APP_PLATFORM, platform)
            header(ApiHeaders.APP_BUILD, build.toString())
        }
    }
}
