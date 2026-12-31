package dev.miyado.shogisupplement.db

import app.cash.sqldelight.driver.native.NativeSqliteDriver

/**
 * iOS側のDB初期化。DBインスタンスと3リポジトリをそれぞれシングルトンで保持する。
 *
 * androidApp/src/main/kotlin/dev/miyado/shogisupplement/db/AppDatabase.kt のiOS版。
 * Androidと違い Context 相当の引数は不要（NativeSqliteDriverはアプリの
 * ドキュメントディレクトリ配下に自動でファイルを作る）。
 */
object DatabaseFactory {

    private var databaseName = "shogi_supplement.db"

    fun configureNamespace(namespace: String?) {
        val name = namespace?.let { "shogi_supplement_$it.db" } ?: "shogi_supplement.db"
        check(database == null || databaseName == name)
        databaseName = name
    }

    private var database: ShogiSupplementDatabase? = null
    private var gameRepositoryInstance: GameRepository? = null
    private var drillRepositoryInstance: DrillRepository? = null
    private var settingsRepositoryInstance: SettingsRepository? = null
    private var analyticsStorageInstance: dev.miyado.shogisupplement.analytics.AnalyticsStorage? = null

    fun gameRepository(): GameRepository =
        gameRepositoryInstance ?: SqlDelightGameRepository(getDatabase()).also { gameRepositoryInstance = it }

    fun drillRepository(): DrillRepository =
        drillRepositoryInstance ?: SqlDelightDrillRepository(getDatabase()).also { drillRepositoryInstance = it }

    fun settingsRepository(): SettingsRepository =
        settingsRepositoryInstance ?: SqlDelightSettingsRepository(getDatabase()).also { settingsRepositoryInstance = it }

    fun analyticsStorage(): dev.miyado.shogisupplement.analytics.AnalyticsStorage =
        analyticsStorageInstance ?: SqlDelightAnalyticsStorage(getDatabase()).also { analyticsStorageInstance = it }

    fun repertoireRepository(): dev.miyado.shogisupplement.repertoire.RepertoireRepository =
        SqlDelightRepertoireRepository(getDatabase())

    private fun getDatabase(): ShogiSupplementDatabase {
        return database ?: createDatabase().also { database = it }
    }

    private fun createDatabase(): ShogiSupplementDatabase {
        val driver = NativeSqliteDriver(
            schema = ShogiSupplementDatabase.Schema,
            name = databaseName,
        )
        return ShogiSupplementDatabase(driver)
    }
}
