package dev.miyado.shogisupplement.db

import dev.miyado.shogisupplement.drill.WeekStreaks
import dev.miyado.shogisupplement.drill.DrillMode
import dev.miyado.shogisupplement.util.currentEpochSeconds

/** ドリル出題・解答履歴のDB永続化リポジトリ（[DrillRepository]のSQLDelight実装）。 */
class SqlDelightDrillRepository(private val database: ShogiSupplementDatabase) : DrillRepository {

    override fun getFirstDrillCandidate(): BlunderRecord? {
        val first = database.shogiSupplementQueries.getFirstDrillCandidate().executeAsOneOrNull() ?: return null
        val selected = first.toBlunderRecordOrNull()
            ?: database.shogiSupplementQueries.getDrillCandidatesOrdered().executeAsList()
                .firstNotNullOfOrNull { it.toBlunderRecordOrNull() }
        return selected?.withVersion()
    }

    private fun BlunderRecord.withVersion() = copy(analysisVersion = database.analysisVersion(gameId))

    override fun getNextDrillQuestion(mode: DrillMode): DrillQuestionSelection = database.transactionWithResult {
        val queries = database.shogiSupplementQueries
        val mateOnly = if (mode == DrillMode.MATE) 1L else 0L
        val first = queries.nextDrillQuestion(mateOnly).executeAsOneOrNull()
        val candidate = first?.toBlunderRecordOrNull()
            ?: first?.let {
                queries.nextDrillQuestionCandidates(mateOnly).executeAsList()
                    .firstNotNullOfOrNull { row -> row.toBlunderRecordOrNull() }
            }
        DrillQuestionSelection(
            candidate = candidate?.withVersion(),
            attemptCount = candidate?.let { queries.countAttemptsForQuestion(it.id).executeAsOne().toInt() } ?: 0,
            totalCandidates = if (candidate == null) 0 else countSelectableDrillCandidates(mateOnly),
        )
    }

    override fun hasDrillCandidates(mode: DrillMode): Boolean {
        val mateOnly = if (mode == DrillMode.MATE) 1L else 0L
        return if (!database.shogiSupplementQueries.hasDrillCandidates(mateOnly).executeAsOne()) {
            false
        } else {
            countSelectableDrillCandidates(mateOnly) > 0
        }
    }

    private fun countSelectableDrillCandidates(mateOnly: Long): Int {
        val queries = database.shogiSupplementQueries
        val total = queries.countDrillCandidates(mateOnly).executeAsOne().toInt()
        val invalidLegacy = queries.getLegacyStartposDrillCandidates(mateOnly)
            .executeAsList()
            .count { it.toBlunderRecordOrNull() == null }
        return (total - invalidLegacy).coerceAtLeast(0)
    }

    override fun getDrillCandidatesByGame(gameId: Long): List<BlunderRecord> {
        val version = database.analysisVersion(gameId)
        return database.shogiSupplementQueries
            .getDrillCandidatesByGame(gameId)
            .executeAsList()
            .mapNotNull { it.toBlunderRecordOrNull()?.copy(analysisVersion = version) }
    }

    override fun getBlunderById(id: Long): BlunderRecord? {
        return database.shogiSupplementQueries
            .getBlunderById(id)
            .executeAsOneOrNull()
            ?.toBlunderRecord()?.withVersion()
    }

    override fun saveDrillAttempt(
        blunderReportId: Long,
        userMoveUsi: String,
        isCorrect: Boolean,
        lossWp: Double?,
        attemptedAt: Long,
        readPv: String?,
        elapsedMs: Long?,
    ): Long {
        return database.transactionWithResult {
            database.shogiSupplementQueries.insertDrillAttempt(
                blunder_report_id = blunderReportId,
                user_move_usi = userMoveUsi,
                is_correct = if (isCorrect) 1L else 0L,
                loss_wp = lossWp,
                attempted_at = attemptedAt,
                read_pv = readPv,
            )
            val id = database.shogiSupplementQueries.getLastInsertRowId().executeAsOne()
            if (elapsedMs != null) {
                database.shogiSupplementQueries.insertDrillAttemptTiming(
                    attempt_id = id,
                    elapsed_ms = elapsedMs,
                )
            }
            id
        }
    }

    override fun getDrillAttempts(blunderReportId: Long): List<DrillAttemptRecord> {
        return database.shogiSupplementQueries
            .getDrillAttemptsByBlunder(blunderReportId)
            .executeAsList()
            .map {
                DrillAttemptRecord(
                    id = it.id,
                    blunderReportId = it.blunder_report_id,
                    userMoveUsi = it.user_move_usi,
                    isCorrect = it.is_correct != 0L,
                    lossWp = it.loss_wp,
                    attemptedAt = it.attempted_at,
                    syncId = it.sync_id,
                    uploadedAt = it.uploaded_at,
                    readPv = it.read_pv,
                    elapsedMs = it.elapsed_ms,
                )
            }
    }

    override fun getDrillAttemptsNotUploaded(limit: Int): List<DrillAttemptRecord> {
        return database.shogiSupplementQueries
            .getDrillAttemptsNotUploaded(limit.toLong())
            .executeAsList()
            .map {
                DrillAttemptRecord(
                    id = it.id,
                    blunderReportId = it.blunder_report_id,
                    userMoveUsi = it.user_move_usi,
                    isCorrect = it.is_correct != 0L,
                    lossWp = it.loss_wp,
                    attemptedAt = it.attempted_at,
                    syncId = it.sync_id,
                    uploadedAt = it.uploaded_at,
                    readPv = it.read_pv,
                    elapsedMs = it.elapsed_ms,
                )
            }
    }

    override fun updateDrillAttemptSyncId(id: Long, syncId: String) {
        database.shogiSupplementQueries.updateDrillAttemptSyncId(syncId, id)
    }

    override fun updateDrillAttemptUploadedAt(id: Long, epochSeconds: Long) {
        database.shogiSupplementQueries.updateDrillAttemptUploadedAt(epochSeconds, id)
    }

    override fun getDrillAttemptActiveDayCount(windowDays: Int, asOfEpochSeconds: Long): Int {
        return database.shogiSupplementQueries
            .getDrillAttemptActiveDaysSince(asOfEpochSeconds.toString(), (windowDays - 1).toLong())
            .executeAsList()
            .size
    }

    override fun getDrillAttemptCountTotal(): Int {
        return database.shogiSupplementQueries
            .getDrillAttemptCountTotal()
            .executeAsOne()
            .toInt()
    }

    override fun getDrillAttemptWeekStreakCount(): Int =
        WeekStreaks.count(database.shogiSupplementQueries.getDrillAttemptDayNumbers().executeAsList())

    override fun getDrillAttemptDailyCounts(windowDays: Int, asOfEpochSeconds: Long): List<Int> {
        val byDaysAgo = database.shogiSupplementQueries
            .getDrillAttemptDailyCountsSince(asOfEpochSeconds.toString(), (windowDays - 1).toLong())
            .executeAsList()
            .associate { it.daysAgo to it.attempts.toInt() }
        return List(windowDays) { index -> byDaysAgo[(windowDays - 1 - index).toLong()] ?: 0 }
    }

    override fun getDrillAttemptCorrectCount(): Int =
        database.shogiSupplementQueries.getDrillAttemptCorrectCount().executeAsOne().toInt()

    override fun getDrillAttemptWeekStreakDays(): List<WeekStreakDays> {
        val days = database.shogiSupplementQueries.getDrillAttemptDays().executeAsList()
        return WeekStreaks.find(days.map { it.dayNumber }).map {
            WeekStreakDays(
                ordinal = it.ordinal,
                startDay = days[it.startDayIndex].day,
                endDay = days[it.endDayIndex].day,
            )
        }
    }
}
