package dev.miyado.shogisupplement.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AnnouncementJson(
    val id: String,
    val message: String,
    @SerialName("action_label") val actionLabel: String,
    @SerialName("action_url") val actionUrl: String,
)
