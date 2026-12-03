package com.gero.personal.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

internal data class CoachingDay(
    val date: LocalDate,
    val sleepMinutes: Int? = null,
    val walksMinutes: List<Int> = emptyList(),
    val mealsLogged: Boolean = false,
    val foodSpend: Long? = null,
    val careCompleted: Boolean? = null,
    val recovery: Boolean = false,
    val painOrIllness: Boolean = false,
    val movementComfortable: Boolean? = null,
    val busy: Boolean = false,
)

internal data class CoachingWindow(val first: LocalDate, val last: LocalDate, val calibration: Boolean) {
    fun dates(): List<LocalDate> = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.toList()
}

internal val coachingReviewDay = DayOfWeek.SUNDAY
internal val coachingReviewTime: LocalTime = LocalTime.of(19, 0)
internal const val coachingMinimumDays = 4

internal fun coachingWindow(
    start: LocalDate,
    now: LocalDateTime,
    calibrationLast: LocalDate,
    reviewedThrough: LocalDate?,
    calibrationSkipped: Boolean,
    reviewDay: DayOfWeek = coachingReviewDay,
    reviewTime: LocalTime = coachingReviewTime,
): CoachingWindow? {
    val today = now.toLocalDate()
    if (reviewedThrough == null && !calibrationSkipped) {
        return if (today > calibrationLast) CoachingWindow(start, calibrationLast, true) else null
    }
    var cutoff = today.with(TemporalAdjusters.previousOrSame(reviewDay))
    if (now < cutoff.atTime(reviewTime)) cutoff = cutoff.minusWeeks(1)
    val first = maxOf(start, cutoff.minusDays(6), reviewedThrough?.plusDays(1) ?: start)
    return if (first <= cutoff) CoachingWindow(first, cutoff, false) else null
}

internal data class CoachingCoverage(
    val sleepDays: Int,
    val typicalSleepMinutes: Int?,
    val walkDays: Int,
    val walkSessions: Int,
    val typicalWalkMinutes: Int?,
    val mealDays: Int,
    val pricedDays: Int,
    val observedFoodSpend: Long?,
    val careDays: Int,
    val careCompleteDays: Int,
)

internal fun coachingCoverage(window: CoachingWindow, days: List<CoachingDay>): CoachingCoverage {
    val included = days.filter { it.date in window.first..window.last }
    val sleep = included.mapNotNull { it.sleepMinutes?.takeIf { minutes -> minutes > 0 } }
    val walks = included.flatMap { it.walksMinutes }.filter { it > 0 }
    val spend = included.mapNotNull { it.foodSpend }
    val care = included.filter { !it.recovery }.mapNotNull { it.careCompleted }
    return CoachingCoverage(
        sleep.size, sleep.median(), included.count { it.walksMinutes.any { minutes -> minutes > 0 } },
        walks.size, walks.median(), included.count { it.mealsLogged }, spend.size,
        spend.takeIf { it.isNotEmpty() }?.sum(), care.size, care.count { it },
    )
}

internal fun coachingMovementGuard(days: List<CoachingDay>): Boolean {
    val sleep = days.mapNotNull { it.sleepMinutes?.takeIf { minutes -> minutes > 0 } }
    return days.any { it.painOrIllness || it.movementComfortable == false } ||
        (sleep.size >= coachingMinimumDays && sleep.count { it < 420 } * 2 >= sleep.size)
}

internal data class CoachingWalkingTarget(val sessions: Int, val effective: LocalDate)
internal data class CoachingHabit(val id: String, val version: HabitVersion, val totals: Map<LocalDate, Long>)

internal enum class CoachingDomain { WALKING, SLEEP, CUSTOM, CARE }
internal enum class CoachingPriority { ADJUST, READY, KEEP }
internal enum class CoachingDecision { ACCEPT, KEEP, MAKE_EASIER, DISMISS }

internal data class CoachingProposal(
    val ruleId: String,
    val domain: CoachingDomain,
    val priority: CoachingPriority,
    val title: String,
    val reason: String,
    val evidence: String,
    val goalId: String? = null,
    val current: Int? = null,
    val proposed: Int? = null,
    val easier: Int? = null,
    val unit: String = "",
    val targetEffective: LocalDate? = null,
    val guarded: Boolean = false,
    val insufficient: Boolean = false,
)

internal object CoachingEngine {
    const val version = 1

    fun suggest(
        window: CoachingWindow,
        days: List<CoachingDay>,
        walking: CoachingWalkingTarget? = null,
        habits: List<CoachingHabit> = emptyList(),
        currentMovementGuard: Boolean = false,
    ): List<CoachingProposal> {
        val coverage = coachingCoverage(window, days)
        val last = window.last.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        val second = CoachingWindow(last.minusDays(6), last, false)
        val first = CoachingWindow(last.minusDays(13), last.minusDays(7), false)
        val recent = days.filter { it.date in window.last.minusDays(6)..window.last }
        val sleep = recent.mapNotNull { it.sleepMinutes?.takeIf { minutes -> minutes > 0 } }
        val walkingGuard = currentMovementGuard || coachingMovementGuard(recent)
        val comfortable = recent.any { it.movementComfortable == true } &&
            recent.none { it.painOrIllness || it.movementComfortable == false }

        val proposals = buildList {
            if (walkingGuard || walking != null || coverage.walkDays > 0) {
                add(walkingProposal(window, coverage, days, walking, first, second, walkingGuard, comfortable, sleep.size))
            }
            if (coverage.sleepDays < coachingMinimumDays) {
                add(CoachingProposal(
                    "sleep.coverage", CoachingDomain.SLEEP, CoachingPriority.KEEP, "Tidur",
                    "Catat durasi atau jam tidur saat bisa agar tinjauan berikutnya lebih sesuai.",
                    "${coverage.sleepDays} malam tercatat", insufficient = true,
                ))
            }
            if (!window.calibration) habits.mapNotNullTo(this) { habit ->
                habitProposal(habit, days, first, second, comfortable)
            }
            if (coverage.careDays > 0) {
                add(CoachingProposal(
                    "care.maintain", CoachingDomain.CARE, CoachingPriority.KEEP, "Rutinitas inti",
                    "Pertahankan rutinitas inti yang sesuai dengan jadwalmu.",
                    "${coverage.careCompleteDays} dari ${coverage.careDays} hari tercatat selesai",
                ))
            }
        }
        return proposals.sortedWith(
            compareByDescending<CoachingProposal> { it.guarded }
                .thenBy { it.priority }
                .thenBy { it.domain }
                .thenBy { it.goalId.orEmpty() },
        ).take(3)
    }

    private fun walkingProposal(
        window: CoachingWindow,
        coverage: CoachingCoverage,
        days: List<CoachingDay>,
        target: CoachingWalkingTarget?,
        first: CoachingWindow,
        second: CoachingWindow,
        guarded: Boolean,
        comfortable: Boolean,
        sleepDays: Int,
    ): CoachingProposal {
        val current = target?.sessions
        val median = coverage.typicalWalkMinutes?.let { " · durasi tengah $it menit" }.orEmpty()
        val baseline = "${coverage.walkSessions} sesi dalam ${coverage.walkDays} hari$median"
        val snapshot = CoachingProposal(
            "walking.maintain", CoachingDomain.WALKING, CoachingPriority.KEEP, "Jalan kaki",
            "Pertahankan target yang terasa nyaman.", baseline, goalId = "walking", current = current,
            unit = "sesi/minggu", targetEffective = target?.effective,
        )
        if (guarded) return snapshot.copy(
            ruleId = "walking.guard", priority = CoachingPriority.ADJUST, guarded = true,
            reason = "Pilih jalan lebih singkat atau istirahat sesuai kondisi. Jika keluhan terasa mengkhawatirkan, hubungi tenaga kesehatan.",
            easier = current?.minus(1)?.takeIf { it > 0 },
        )
        if (target == null) {
            return if (coverage.walkDays >= coachingMinimumDays) snapshot.copy(
                ruleId = "walking.baseline", priority = CoachingPriority.READY, proposed = 3,
                reason = "Jika terasa cocok, coba tiga sesi fleksibel per minggu. Pilih durasi yang nyaman.",
            ) else snapshot.copy(
                ruleId = "walking.coverage", insufficient = true,
                reason = "Catat durasi jalan pada hari lain untuk melihat kebiasaanmu, atau atur sendiri target yang terasa nyaman.",
            )
        }
        if (window.calibration || target.effective > first.first || sleepDays < coachingMinimumDays) return snapshot.copy(
            insufficient = true,
            reason = "Pertahankan target sambil mencatat tidur dan jalan. Tinjauan perlu dua minggu pada target yang sama.",
        )

        val possible = target.sessions
        val validDays = days.filterNot { it.recovery }
        fun adherence(period: CoachingWindow): Pair<Int, Int> {
            val capacity = period.dates().count { date -> days.none { it.date == date && it.recovery } }
            val sessions = validDays.filter { it.date in period.first..period.last }
                .sumOf { day -> day.walksMinutes.count { it > 0 } }
            val eligible = minOf(possible, capacity)
            return minOf(eligible, sessions) to eligible
        }
        val a = adherence(first)
        val b = adherence(second)
        val evidence = "${a.first} dari ${a.second} sesi · lalu ${b.first} dari ${b.second} sesi"
        val observedDays = validDays.count { it.date in first.first..second.last && it.walksMinutes.any { m -> m > 0 } }
        val sufficient = observedDays >= coachingMinimumDays && a.second > 0 && b.second > 0
        if (sufficient && comfortable && a.met() && b.met() && possible < 5) return snapshot.copy(
            ruleId = "walking.frequency", priority = CoachingPriority.READY, evidence = evidence,
            reason = "Dua minggu pada target yang sama dan jalan terasa nyaman. Tambah satu sesi fleksibel jika kamu mau.",
            proposed = possible + 1, easier = (possible - 1).takeIf { it > 0 },
        )
        if (sufficient && !b.met()) return snapshot.copy(
            ruleId = "walking.ease", priority = CoachingPriority.ADJUST, evidence = evidence,
            reason = "Coba kurangi jumlah sesi atau pilih hari yang lebih cocok.",
            easier = (possible - 1).takeIf { it > 0 },
        )
        return snapshot.copy(
            evidence = evidence, insufficient = !sufficient || !comfortable,
            reason = if (!comfortable) "Isi kenyamanan bergerak saat check-in agar target berikutnya sesuai."
            else if (!sufficient) "Catat sesi berikutnya agar tinjauan punya cukup contoh."
            else snapshot.reason,
        )
    }

    private fun habitProposal(
        habit: CoachingHabit,
        days: List<CoachingDay>,
        first: CoachingWindow,
        second: CoachingWindow,
        comfortable: Boolean,
    ): CoachingProposal? {
        val config = habit.version.config
        val increment = config.progressionIncrement ?: return null
        if (config.archived || habit.version.effective > first.first || config.start > first.first) return null
        val dates = days.associateBy { it.date }
        val eligible = (first.dates() + second.dates()).filter { date ->
            config.scheduled(date) && dates[date]?.let { !it.recovery && (!it.busy || config.showOnBusy) } != false
        }
        val observed = eligible.count(habit.totals::containsKey)
        if (eligible.isEmpty()) return null
        val complete = eligible.filter { (habit.totals[it] ?: 0L) >= config.target }
        val a = complete.count { it in first.first..first.last } to eligible.count { it in first.first..first.last }
        val b = complete.count { it in second.first..second.last } to eligible.count { it in second.first..second.last }
        val cap = config.progressionCap ?: 1_000_000
        val next = minOf(config.target + increment, cap)
        val easier = (config.target - increment).coerceAtLeast(1).takeIf { it < config.target }
        val common = CoachingProposal(
            "custom.maintain", CoachingDomain.CUSTOM, CoachingPriority.KEEP, config.title,
            "Pertahankan target yang terasa nyaman.", "${complete.size} dari ${eligible.size} kesempatan tercapai",
            habit.id, config.target, unit = config.unit, targetEffective = habit.version.effective,
        )
        return when {
            observed < coachingMinimumDays -> common.copy(
                insufficient = true, reason = "Catat progres pada hari berikutnya agar tinjauan punya cukup contoh.",
            )
            comfortable && a.met() && b.met() && next > config.target -> common.copy(
                ruleId = "custom.increment", priority = CoachingPriority.READY, proposed = next, easier = easier,
                reason = "Target tercapai konsisten selama dua minggu. Perubahan mengikuti langkah dan batas yang kamu pilih.",
            )
            b.second > 0 && !b.met() -> common.copy(
                ruleId = "custom.ease", priority = CoachingPriority.ADJUST, easier = easier,
                reason = "Coba ringankan target atau sesuaikan hari lewat pengaturan kebiasaan.",
            )
            else -> common
        }
    }

    private fun Pair<Int, Int>.met(): Boolean = second > 0 && first * 5 >= second * 4
}

private fun List<Int>.median(): Int? {
    if (isEmpty()) return null
    val ordered = sorted()
    val middle = size / 2
    return if (size % 2 == 1) ordered[middle] else (ordered[middle - 1] + ordered[middle]) / 2
}
