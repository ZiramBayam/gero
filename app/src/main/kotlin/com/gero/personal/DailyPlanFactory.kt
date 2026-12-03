package com.gero.personal

import android.content.Context
import com.gero.personal.data.DailyPlanStore
import com.gero.personal.data.GeroStorage
import com.gero.personal.data.InitialRoutine

internal fun geroDailyStore(context: Context): DailyPlanStore {
    fun routine(key: String, title: Int, guide: Int, required: Boolean = true) =
        InitialRoutine(key, context.getString(title), context.getString(guide), required)
    return DailyPlanStore(
        GeroStorage.database(context),
        listOf(
            routine("oral_am", R.string.oral_am_title, R.string.oral_am_guide),
            routine("skin_am", R.string.skin_am_title, R.string.skin_am_guide),
            routine("body_daily", R.string.body_daily_title, R.string.body_daily_guide, required = false),
            routine("skin_pm", R.string.skin_pm_title, R.string.skin_pm_guide),
            routine("oral_pm", R.string.oral_pm_title, R.string.oral_pm_guide),
            routine("wind_down", R.string.wind_down_title, R.string.wind_down_guide, required = false),
        ),
    )
}
