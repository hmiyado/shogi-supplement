package dev.miyado.shogisupplement.announcement

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Announcement(val id: String, val message: String, val actionLabel: String, val actionUrl: String)

class Announcements(
    private val fetch: suspend () -> List<Announcement>,
    private val readDismissed: () -> Set<String>,
    private val saveDismissed: (Set<String>) -> Unit,
) {
    private var active = emptyList<Announcement>()
    private val current = MutableStateFlow<Announcement?>(null)
    val visible = current.asStateFlow()
    private var loading = false

    // 表示更新と永続化はともにメインスレッド。通信中に閉じたIDも応答後に読み直す。
    suspend fun refresh() {
        if (loading) return
        loading = true
        try {
            val items = fetch()
            val dismissed = readDismissed()
            val remaining = dismissed.intersect(items.map { it.id }.toSet())
            if (remaining != dismissed) saveDismissed(remaining)
            active = items
            current.value = items.firstOrNull { it.id !in remaining }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 期限切れや停止済みの可能性があるため、取得失敗時は表示だけを取り下げる。
            active = emptyList()
            current.value = null
        } finally {
            loading = false
        }
    }

    fun dismiss(id: String) {
        if (current.value?.id != id) return
        val dismissed = readDismissed() + id
        saveDismissed(dismissed)
        current.value = active.firstOrNull { it.id !in dismissed }
    }
}
