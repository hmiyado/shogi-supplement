package dev.miyado.shogisupplement.upload

import dev.miyado.shogisupplement.db.GameRepository
import dev.miyado.shogisupplement.db.SettingsRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 解析結果の自動アップロードを、成功するまで覚えておく。端末内解析は通信できなくても終わる。
 *
 * Why not 未送信の棋譜をすべて送る: 自動アップロードを切っていた間の棋譜まで送ってしまう。
 */
class AnalysisBackup(
    private val orchestrator: UploadOrchestrator,
    private val games: GameRepository,
    private val settings: SettingsRepository,
    private val readPending: () -> Set<String>,
    private val savePending: (Set<String>) -> Unit,
) {
    private val lock = Mutex()

    suspend fun backUp(gameId: Long) {
        if (!settings.getAutoUpload()) return
        val hash = games.getGameById(gameId)?.contentHash ?: return
        lock.withLock { savePending(readPending() + hash) }
        retry()
    }

    suspend fun retry() = lock.withLock {
        if (!settings.getAutoUpload()) return@withLock
        for (hash in readPending()) {
            val id = games.getByHash(hash)
            if (id != null) orchestrator.maybeAutoUpload(id)
            if (id == null || games.getGameById(id)?.uploadedAt != null) savePending(readPending() - hash)
        }
    }
}
