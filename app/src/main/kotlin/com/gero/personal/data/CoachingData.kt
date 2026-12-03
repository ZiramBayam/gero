package com.gero.personal.data

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.withTransaction
import com.gero.personal.domain.CoachingCoverage
import com.gero.personal.domain.CoachingDay
import com.gero.personal.domain.CoachingDecision
import com.gero.personal.domain.CoachingDomain
import com.gero.personal.domain.CoachingEngine
import com.gero.personal.domain.CoachingHabit
import com.gero.personal.domain.CoachingPriority
import com.gero.personal.domain.CoachingProposal
import com.gero.personal.domain.CoachingWalkingTarget
import com.gero.personal.domain.CoachingWindow
import com.gero.personal.domain.coachingCoverage
import com.gero.personal.domain.coachingMovementGuard
import com.gero.personal.domain.coachingReviewDay
import com.gero.personal.domain.coachingReviewTime
import com.gero.personal.domain.coachingWindow
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@Entity(tableName = "coaching_settings")
internal data class CoachingSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val calibrationLast: String? = null,
    val calibrationSkipped: Boolean = false,
    val weekday: Int = coachingReviewDay.value,
    val minuteOfDay: Int = coachingReviewTime.toSecondOfDay() / 60,
) {
    val day: DayOfWeek get() = DayOfWeek.of(weekday)
    val time: LocalTime get() = LocalTime.ofSecondOfDay(minuteOfDay * 60L)
}

@Entity(tableName = "coaching_review", indices = [Index(value = ["firstDate", "lastDate"], unique = true)])
internal data class CoachingReviewEntity(
    @PrimaryKey val id: String,
    val firstDate: String,
    val lastDate: String,
    val calibration: Boolean,
    val createdAt: Long,
    val ruleVersion: Int,
    @Embedded(prefix = "coverage_") val coverage: CoachingCoverage,
    val finishedAt: Long? = null,
) {
    fun window() = CoachingWindow(LocalDate.parse(firstDate), LocalDate.parse(lastDate), calibration)
}

@Entity(
    tableName = "coaching_suggestion",
    foreignKeys = [ForeignKey(
        entity = CoachingReviewEntity::class,
        parentColumns = ["id"],
        childColumns = ["reviewId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index(value = ["reviewId", "position"], unique = true)],
)
internal data class CoachingSuggestionEntity(
    @PrimaryKey val id: String,
    val reviewId: String,
    val position: Int,
    val ruleId: String,
    val domain: String,
    val priority: String,
    val title: String,
    val reason: String,
    val evidence: String,
    val goalId: String?,
    val currentTarget: Int?,
    val proposedTarget: Int?,
    val easierTarget: Int?,
    val unit: String,
    val targetEffective: String?,
    val guarded: Boolean,
    val insufficient: Boolean,
    val decision: String? = null,
    val decidedAt: Long? = null,
) {
    companion object {
        fun from(reviewId: String, index: Int, proposal: CoachingProposal) = with(proposal) {
            CoachingSuggestionEntity(
                "$reviewId/$index", reviewId, index, ruleId, domain.name, priority.name, title, reason,
                evidence, goalId, current, proposed, easier, unit, targetEffective?.toString(), guarded, insufficient,
            )
        }
    }
}

@Entity(tableName = "coaching_goal_revision", indices = [Index(value = ["domain", "goalId", "effectiveDate"])])
internal data class CoachingGoalRevisionEntity(
    val domain: String,
    val goalId: String,
    val effectiveDate: String,
    val title: String,
    val previousTarget: Int?,
    val target: Int,
    val unit: String,
    val decision: String,
    val suggestionId: String?,
    val reason: String?,
    val evidence: String?,
    val changedAt: Long,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
)

@Dao
internal interface CoachingDao {
    @Query("SELECT * FROM coaching_settings WHERE id = 1")
    suspend fun settings(): CoachingSettingsEntity?

    @Upsert
    suspend fun save(settings: CoachingSettingsEntity)

    @Query("SELECT * FROM coaching_review ORDER BY lastDate DESC LIMIT 1")
    suspend fun latest(): CoachingReviewEntity?

    @Query("SELECT * FROM coaching_review WHERE finishedAt IS NOT NULL ORDER BY lastDate DESC LIMIT 1")
    suspend fun previous(): CoachingReviewEntity?

    @Insert
    suspend fun review(review: CoachingReviewEntity)

    @Query("DELETE FROM coaching_review WHERE id = :id")
    suspend fun deleteReview(id: String)

    @Query("UPDATE coaching_review SET finishedAt = :at WHERE id = :id AND finishedAt IS NULL")
    suspend fun finish(id: String, at: Long)

    @Insert
    suspend fun addSuggestions(suggestions: List<CoachingSuggestionEntity>)

    @Query("SELECT * FROM coaching_suggestion WHERE reviewId = :reviewId ORDER BY position")
    suspend fun suggestions(reviewId: String): List<CoachingSuggestionEntity>

    @Query("SELECT * FROM coaching_suggestion WHERE id = :id")
    suspend fun suggestion(id: String): CoachingSuggestionEntity?

    @Query("UPDATE coaching_suggestion SET decision = :decision, decidedAt = :at WHERE id = :id AND decision IS NULL")
    suspend fun choose(id: String, decision: String, at: Long)

    @Query("UPDATE coaching_suggestion SET decision = 'DISMISS', decidedAt = :at WHERE reviewId = :reviewId AND decision IS NULL")
    suspend fun dismissRemaining(reviewId: String, at: Long)

    @Query("SELECT * FROM coaching_goal_revision WHERE domain = 'WALKING' AND goalId = 'walking' AND effectiveDate <= :date ORDER BY effectiveDate DESC, id DESC LIMIT 1")
    suspend fun walkingAt(date: String): CoachingGoalRevisionEntity?

    @Query("SELECT * FROM coaching_goal_revision WHERE domain = 'WALKING' AND goalId = 'walking' ORDER BY effectiveDate DESC, id DESC LIMIT 1")
    suspend fun latestWalking(): CoachingGoalRevisionEntity?

    @Query("SELECT * FROM coaching_goal_revision ORDER BY effectiveDate DESC, id DESC")
    suspend fun revisions(): List<CoachingGoalRevisionEntity>

    @Insert
    suspend fun saveRevision(revision: CoachingGoalRevisionEntity)
}

internal data class CoachingReview(
    val snapshot: CoachingReviewEntity,
    val suggestions: List<CoachingSuggestionEntity>,
)

internal data class CoachingOverview(
    val today: LocalDate,
    val calibration: CoachingWindow?,
    val calibrationCoverage: CoachingCoverage?,
    val canChangeCalibration: Boolean,
    val review: CoachingReview?,
    val previous: CoachingReview?,
    val walking: CoachingGoalRevisionEntity?,
    val nextWalking: CoachingGoalRevisionEntity?,
    val revisions: List<CoachingGoalRevisionEntity>,
    val schedule: CoachingSettingsEntity,
    val movementGuard: Boolean,
)

internal class CoachingStore(
    private val db: RoomDatabase,
    private val dao: CoachingDao,
    private val habits: HabitDao,
    private val clock: Clock = Clock.systemUTC(),
) {
    // Observations are aggregated once per local date, with both range endpoints included.
    suspend fun load(
        start: LocalDate,
        now: LocalDateTime,
        observations: suspend (LocalDate, LocalDate) -> List<CoachingDay>,
    ): CoachingOverview = db.withTransaction {
        val today = now.toLocalDate()
        val settings = dao.settings() ?: CoachingSettingsEntity()
        val movementGuard = coachingMovementGuard(observations(maxOf(start, today.minusDays(6)), today))
        val calibrationLast = settings.calibrationLast?.let(LocalDate::parse) ?: start.plusDays(6)
        val walking = dao.walkingAt(today.toString())
        val pendingWalking = dao.latestWalking()?.takeIf { it.effectiveDate > today.toString() }
        val latest = dao.latest()
        val candidate = latest?.takeIf { it.finishedAt == null } ?: coachingWindow(
            start, now, calibrationLast, latest?.lastDate?.let(LocalDate::parse),
            settings.calibrationSkipped, settings.day, settings.time,
        )?.let { createReview(it, observations, pendingWalking != null, movementGuard) }
        val review = candidate?.let { CoachingReview(it, dao.suggestions(it.id)) }
        val previous = dao.previous()?.let { CoachingReview(it, dao.suggestions(it.id)) }
        val calibration = if (settings.calibrationSkipped || latest?.finishedAt != null || (candidate != null && !candidate.calibration)) {
            null
        } else CoachingWindow(start, calibrationLast, true)
        val coverage = calibration?.let {
            if (review?.snapshot?.calibration == true) review.snapshot.coverage
            else coachingCoverage(it, observations(start, minOf(today, calibrationLast)))
        }
        CoachingOverview(
            today, calibration, coverage, calibration != null && review?.suggestions.orEmpty().none { it.decision != null },
            review, previous, walking, pendingWalking, dao.revisions(), settings, movementGuard,
        )
    }

    private suspend fun createReview(
        window: CoachingWindow,
        observations: suspend (LocalDate, LocalDate) -> List<CoachingDay>,
        hasPendingWalking: Boolean,
        movementGuard: Boolean,
    ): CoachingReviewEntity {
        val first = if (window.calibration) window.first else minOf(window.first, window.last.minusDays(19))
        val days = observations(first, window.last)
        val walking = dao.walkingAt(window.last.toString())?.let {
            CoachingWalkingTarget(it.target, LocalDate.parse(it.effectiveDate))
        }
        val custom = if (window.calibration) emptyList() else habitsForReview(first, window.last)
        val id = "${window.first}/${window.last}"
        val record = CoachingReviewEntity(
            id, window.first.toString(), window.last.toString(), window.calibration,
            clock.millis(), CoachingEngine.version, coachingCoverage(window, days),
        )
        val proposals = CoachingEngine.suggest(window, days, walking, custom, movementGuard).map { proposal ->
            if (proposal.domain == CoachingDomain.WALKING && hasPendingWalking) proposal.copy(
                priority = if (proposal.guarded) CoachingPriority.ADJUST else CoachingPriority.KEEP,
                proposed = null, easier = null,
                reason = if (proposal.guarded) proposal.reason else "Perubahan target jalan sudah dijadwalkan.",
            ) else proposal
        }
        dao.review(record)
        dao.addSuggestions(proposals.mapIndexed { index, proposal -> CoachingSuggestionEntity.from(id, index, proposal) })
        return record
    }

    private suspend fun habitsForReview(first: LocalDate, cutoff: LocalDate): List<CoachingHabit> {
        val through = cutoff.toString()
        val totals = habits.sessions(through).filter { it.date >= first.toString() }
            .groupBy { it.habitId }
            .mapValues { (_, sessions) ->
                sessions.groupBy { LocalDate.parse(it.date) }.mapValues { (_, daily) -> daily.sumOf { it.amount.toLong() } }
            }
        return habits.templates().groupBy { it.habitId }.mapNotNull { (id, versions) ->
            val latest = versions.maxBy { it.effective }
            if (latest.effective > through) null else CoachingHabit(id, latest.version(), totals[id].orEmpty())
        }
    }

    suspend fun decide(
        suggestionId: String,
        decision: CoachingDecision,
        today: LocalDate,
        movementGuard: Boolean = false,
    ) = db.withTransaction {
        val suggestion = dao.suggestion(suggestionId) ?: return@withTransaction
        val review = dao.latest() ?: return@withTransaction
        if (suggestion.decision != null || review.finishedAt != null || review.id != suggestion.reviewId) {
            return@withTransaction
        }
        require(today >= LocalDate.parse(review.lastDate))
        val at = clock.millis()
        val target = when (decision) {
            CoachingDecision.ACCEPT -> requireNotNull(suggestion.proposedTarget)
            CoachingDecision.MAKE_EASIER -> requireNotNull(suggestion.easierTarget)
            CoachingDecision.KEEP, CoachingDecision.DISMISS -> null
        }
        if (target != null) {
            val goal = requireNotNull(suggestion.goalId)
            val effective = today.plusDays(1)
            when (CoachingDomain.valueOf(suggestion.domain)) {
                CoachingDomain.WALKING -> {
                    require(decision != CoachingDecision.ACCEPT || !movementGuard)
                    val latest = dao.latestWalking()
                    require(latest?.effectiveDate == suggestion.targetEffective && latest?.target == suggestion.currentTarget)
                    require(latest == null || latest.effectiveDate <= today.toString())
                }
                CoachingDomain.CUSTOM -> {
                    val latest = requireNotNull(habits.templates().filter { it.habitId == goal }.maxByOrNull { it.effective })
                    require(latest.effective == suggestion.targetEffective && latest.target == suggestion.currentTarget)
                    require(latest.effective <= today.toString() && !latest.archived)
                    val revised = latest.version().config.copy(target = target).also { it.validate() }
                    habits.saveTemplate(HabitTemplate.of(goal, effective, revised))
                }
                else -> error("No goal available")
            }
            dao.saveRevision(CoachingGoalRevisionEntity(
                suggestion.domain, goal, effective.toString(), suggestion.title, suggestion.currentTarget, target,
                suggestion.unit, decision.name, suggestion.id, suggestion.reason, suggestion.evidence, at,
            ))
        }
        dao.choose(suggestionId, decision.name, at)
    }

    suspend fun finish(reviewId: String) = db.withTransaction {
        val review = dao.latest()
        if (review?.id == reviewId && review.finishedAt == null) {
            val at = clock.millis()
            dao.dismissRemaining(reviewId, at)
            dao.finish(reviewId, at)
        }
    }

    suspend fun extendCalibration(start: LocalDate, today: LocalDate) = db.withTransaction {
        val settings = editableCalibration() ?: return@withTransaction
        val last = settings.calibrationLast?.let(LocalDate::parse) ?: start.plusDays(6)
        dao.save(settings.copy(calibrationLast = maxOf(today.minusDays(1), last).plusDays(7).toString()))
    }

    suspend fun skipCalibration() = db.withTransaction {
        val settings = editableCalibration() ?: return@withTransaction
        dao.save(settings.copy(calibrationSkipped = true))
    }

    private suspend fun editableCalibration(): CoachingSettingsEntity? {
        val settings = dao.settings() ?: CoachingSettingsEntity()
        if (settings.calibrationSkipped) return null
        val latest = dao.latest() ?: return settings
        if (!latest.calibration || latest.finishedAt != null || dao.suggestions(latest.id).any { it.decision != null }) {
            return null
        }
        dao.deleteReview(latest.id)
        return settings
    }

    suspend fun saveWalkingTarget(target: Int, today: LocalDate) = db.withTransaction {
        require(target in 1..7)
        val effective = today.plusDays(1).toString()
        val latest = dao.latestWalking()
        require(latest == null || latest.effectiveDate <= effective)
        if (latest?.target == target) return@withTransaction
        dao.saveRevision(CoachingGoalRevisionEntity(
            CoachingDomain.WALKING.name, "walking", effective, "Jalan kaki", latest?.target, target,
            "sesi/minggu", CoachingDecision.ACCEPT.name, null, null, null, clock.millis(),
        ))
    }

    suspend fun setReviewSchedule(day: DayOfWeek, time: LocalTime) = db.withTransaction {
        val settings = dao.settings() ?: CoachingSettingsEntity()
        dao.save(settings.copy(weekday = day.value, minuteOfDay = time.toSecondOfDay() / 60))
    }
}
