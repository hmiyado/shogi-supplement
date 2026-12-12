package dev.miyado.shogisupplement.ui

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.miyado.shogisupplement.classify.ClassificationResult
import dev.miyado.shogisupplement.crash.RecoveryDiagnostic
import dev.miyado.shogisupplement.db.DrillRepository
import dev.miyado.shogisupplement.db.GameRepository
import dev.miyado.shogisupplement.db.LocalStats
import dev.miyado.shogisupplement.db.ShogiSupplementDatabase
import dev.miyado.shogisupplement.db.SqlDelightDrillRepository
import dev.miyado.shogisupplement.db.SqlDelightGameRepository
import dev.miyado.shogisupplement.db.SqlDelightSettingsRepository
import dev.miyado.shogisupplement.judge.Judgement
import dev.miyado.shogisupplement.judge.VerdictKind
import dev.miyado.shogisupplement.pipeline.BlunderReport
import dev.miyado.shogisupplement.ui.home.HomeViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class HomeRecoveryTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    private val database = ShogiSupplementDatabase(driver)
    private val games = SqlDelightGameRepository(database)
    private val drills = SqlDelightDrillRepository(database)
    private val settings = SqlDelightSettingsRepository(database)

    @Before
    fun setup() {
        ShogiSupplementDatabase.Schema.create(driver)
    }

    @After
    fun cleanup() {
        driver.close()
    }

    @Test
    fun `統計集計が例外を投げても棋譜一覧とドリルヒントを表示し秘匿診断だけ通知する`() = runTest {
        games.saveAnalysis(
            fileName = "normal.kif",
            contentHash = "home-stats-fail",
            moves = listOf("7g7f", "3c3d"),
            headers = emptyMap(),
            reports = listOf(
                BlunderReport(
                    ply = 1, side = "sente", moveUsi = "7g7f", bestUsi = "2g2f", lossWp = 0.2,
                    classification = ClassificationResult("序盤", 0, 0, false, null),
                    judgement = Judgement(VerdictKind.TARGET, "◎ 最優先", "note", "note", 5.0),
                ),
            ),
            rating = 1750,
            coefVersion = "v2",
            analyzedAt = 1000L,
            userSide = "sente",
        )
        val failingGames = object : GameRepository by games {
            override fun statistics(owner: String?): List<LocalStats> =
                throw IllegalStateException("sensitive kif text should not leak")
        }
        val diagnostics = mutableListOf<RecoveryDiagnostic>()
        val vm = HomeViewModel(
            gameRepository = failingGames,
            drillRepository = drills,
            settingsRepository = settings,
            ioDispatcher = dispatcher,
            onDiagnostic = diagnostics::add,
        )

        val result = vm.loadHomeData()
        assertEquals(1, result.games.size)
        assertNull(result.strengthCard)
        assertNotNull(result.todaysDrillHint)
        assertEquals(1, diagnostics.size)
        assertEquals("home.statistics", diagnostics.single().operation)
        assertEquals("IllegalStateException", diagnostics.single().exceptionType)
    }

    @Test
    fun `ドリル候補取得が例外を投げても棋譜一覧と推定棋力を表示する`() = runTest {
        games.saveAnalysis(
            fileName = "normal.kif",
            contentHash = "home-drill-fail",
            moves = listOf("7g7f", "3c3d"),
            headers = emptyMap(),
            reports = emptyList(),
            rating = 1750,
            coefVersion = "v2",
            analyzedAt = 1000L,
            userSide = "sente",
        )
        val failingDrills = object : DrillRepository by drills {
            override fun getFirstDrillCandidate() = throw IllegalStateException("broken drill row")
        }
        val diagnostics = mutableListOf<RecoveryDiagnostic>()
        val vm = HomeViewModel(
            gameRepository = games,
            drillRepository = failingDrills,
            settingsRepository = settings,
            ioDispatcher = dispatcher,
            onDiagnostic = diagnostics::add,
        )

        val result = vm.loadHomeData()
        assertEquals(1, result.games.size)
        assertNotNull(result.strengthCard)
        assertNull(result.todaysDrillHint)
        assertEquals("home.drillHint", diagnostics.single().operation)
    }

    @Test
    fun `棋譜一覧そのもののDB障害は握りつぶさず再送出する`() = runTest {
        val brokenGames = object : GameRepository by games {
            override fun getRecentGames(limit: Int) = throw IllegalStateException("db unavailable")
        }
        val vm = HomeViewModel(
            gameRepository = brokenGames,
            drillRepository = drills,
            settingsRepository = settings,
            ioDispatcher = dispatcher,
        )

        var thrown = false
        try {
            vm.loadHomeData()
        } catch (_: IllegalStateException) {
            thrown = true
        }
        assertTrue(thrown)
    }

    @Test
    fun `統計集計中のCancellationExceptionは握りつぶさず再送出する`() = runTest {
        val cancellingGames = object : GameRepository by games {
            override fun statistics(owner: String?): List<LocalStats> =
                throw CancellationException("cancelled")
        }
        val diagnostics = mutableListOf<RecoveryDiagnostic>()
        val vm = HomeViewModel(
            gameRepository = cancellingGames,
            drillRepository = drills,
            settingsRepository = settings,
            ioDispatcher = dispatcher,
            onDiagnostic = diagnostics::add,
        )

        var cancelled = false
        try {
            vm.loadHomeData()
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertTrue(diagnostics.isEmpty())
    }

    @Test
    fun `異常手順の棋譜と先頭破損startposが混在するDBでもホーム読込が完走する`() = runTest {
        val id = games.saveAnalysis(
            fileName = "repro-121.kif",
            contentHash = "repro-121",
            moves = listOf("5e5d"),
            headers = emptyMap(),
            reports = listOf(
                BlunderReport(
                    ply = 1, side = "sente", moveUsi = "5e5d", bestUsi = "7g7f", lossWp = 0.2,
                    classification = ClassificationResult("序盤", 0, 0, false, null),
                    judgement = Judgement(VerdictKind.TARGET, "◎ 最優先", "corrupt", "corrupt", 10.0),
                ),
            ),
            rating = 1760,
            coefVersion = "v2",
            analyzedAt = 1000L,
            userSide = "sente",
        )
        driver.execute(
            null,
            "UPDATE blunder_report SET sfen_before = 'startpos moves 5e5d' WHERE game_id = $id",
            0,
        )
        val diagnostics = mutableListOf<RecoveryDiagnostic>()
        val vm = HomeViewModel(
            gameRepository = games,
            drillRepository = drills,
            settingsRepository = settings,
            ioDispatcher = dispatcher,
            onDiagnostic = diagnostics::add,
        )

        val result = vm.loadHomeData()
        assertEquals(1, result.games.size)
        assertNotNull(result.strengthCard)
        assertNull(result.todaysDrillHint)
        assertTrue(diagnostics.isEmpty())
    }
}
