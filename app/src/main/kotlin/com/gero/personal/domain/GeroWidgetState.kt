package com.gero.personal.domain

internal data class GeroWidgetRoutine(val key: String, val required: Boolean, val status: String, val revision: Long)

internal data class GeroWidgetTarget(val date: String, val key: String, val revision: Long)

internal enum class GeroWidgetRoutineLabel { MORNING, EVENING, CARE }

internal data class GeroWidgetProgress(
    val required: Int,
    val completed: Int,
    val next: GeroWidgetRoutineLabel?,
    val target: GeroWidgetTarget?,
) {
    fun allows(candidate: GeroWidgetTarget): Boolean = candidate == target
}

internal fun projectGeroWidget(date: String, routines: List<GeroWidgetRoutine>, checkInNeeded: Boolean): GeroWidgetProgress {
    val required = routines.filter { it.required }
    val pendingRequired = required.filter { it.status == "PENDING" }
    val next = pendingRequired.firstOrNull() ?: routines.firstOrNull { it.status == "PENDING" }
    val target = pendingRequired.singleOrNull()?.takeIf { !checkInNeeded && it.label != GeroWidgetRoutineLabel.CARE }
    return GeroWidgetProgress(
        required.size,
        required.count { it.status == "DONE" },
        next?.label,
        target?.let { GeroWidgetTarget(date, it.key, it.revision) },
    )
}

private val GeroWidgetRoutine.label: GeroWidgetRoutineLabel
    get() = when (key) {
        "skin_am", "oral_am" -> GeroWidgetRoutineLabel.MORNING
        "skin_pm", "oral_pm" -> GeroWidgetRoutineLabel.EVENING
        else -> GeroWidgetRoutineLabel.CARE
    }
