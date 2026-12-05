package dev.miyado.shogisupplement.upload

import dev.miyado.shogisupplement.db.GameRecord
import dev.miyado.shogisupplement.db.GameRepository

/** 棋譜の削除。 */
class GameDeleter(
    private val gameRepository: GameRepository,
    private val uploadOrchestrator: UploadOrchestrator?,
) {

    /**
     * サーバー削除に失敗したらローカルも残す。端末から消えたのにサーバーには残る状態を作らないため。
     *
     * @param deleteServer アップロード済みの分もサーバーから消すかどうか。
     */
    suspend fun delete(game: GameRecord, deleteServer: Boolean): DeleteGameOutcome {
        val owner = uploadOrchestrator?.statisticsOwner
        val synchronized = game.uploadedAt != null || gameRepository.statisticsOwners(game.id).isNotEmpty() || owner != null &&
            (gameRepository.getAnalysisRemoteBase(game.id, owner) != null ||
                gameRepository.remoteStatistics(owner).any { it.hash == game.contentHash && it.payload != null })
        if (deleteServer && synchronized) {
            val deleted = uploadOrchestrator?.deleteUploadedGame(game.contentHash) ?: false
            if (!deleted) return DeleteGameOutcome.ServerFailed
        }
        gameRepository.deleteGame(game.id)
        return DeleteGameOutcome.Success
    }
}
