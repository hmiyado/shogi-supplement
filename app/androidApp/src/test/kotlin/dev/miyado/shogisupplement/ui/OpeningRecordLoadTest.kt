package dev.miyado.shogisupplement.ui

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.miyado.shogisupplement.db.OpeningGameResult
import dev.miyado.shogisupplement.db.OpeningPerspective
import dev.miyado.shogisupplement.db.ShogiSupplementDatabase
import dev.miyado.shogisupplement.db.SqlDelightGameRepository
import dev.miyado.shogisupplement.db.SqlDelightSettingsRepository
import dev.miyado.shogisupplement.db.style
import dev.miyado.shogisupplement.ui.strength.StrengthDetailViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class OpeningRecordLoadTest {
    /** 未解析の対局も数え、端末に棋譜がある対局は秒読みから持ち時間を判定する。 */
    @Test
    fun loadsAnalyzedAndPendingGamesWithTimeControl() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        ShogiSupplementDatabase.Schema.create(driver)
        val database = ShogiSupplementDatabase(driver)
        val repository = SqlDelightGameRepository(database)
        val fourthFileRook = listOf("7g7f", "8c8d", "6g6f", "8d8e", "8h7g", "7a6b", "2h6h")
        repository.saveAnalysis(
            fileName = "a.kif", contentHash = "analyzed", moves = fourthFileRook, headers = emptyMap(),
            reports = emptyList(), rating = 1700, coefVersion = "test", userSide = "sente", gameWinner = "sente",
            sourcePlace = "wars", timeControlRaw = "0分", timeControlByoyomiRaw = "10秒",
        )
        repository.savePendingGame(
            fileName = "b.kif", contentHash = "pending", moves = fourthFileRook, headers = emptyMap(),
            kifText = "", userSide = "gote", gameWinner = "sente",
        )

        val games = requireNotNull(
            StrengthDetailViewModel(repository, SqlDelightSettingsRepository(database), Dispatchers.Unconfined)
                .loadStrengthDetail(),
        ).openingGames.associateBy { it.side }

        val analyzed = games.getValue("sente")
        assertEquals("四間飛車", analyzed.style(OpeningPerspective.OWN))
        assertEquals(OpeningGameResult.WIN, analyzed.result)
        assertEquals("1手10秒", analyzed.timeControl)
        val pending = games.getValue("gote")
        assertEquals("四間飛車", pending.style(OpeningPerspective.OPPONENT))
        assertEquals(OpeningGameResult.LOSS, pending.result)
    }
}
