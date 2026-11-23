package com.dietoptimizer.android.data.local

import android.content.Context

data class CalculatorPrefsData(
    val genderName: String = "MALE",
    val ageText: String = "23",
    val heightText: String = "178",
    val weightText: String = "75",
    val activityName: String = "MODERATE",
    val goalName: String = "MAINTAIN"
)

class CalculatorPrefs(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): CalculatorPrefsData = CalculatorPrefsData(
        genderName = prefs.getString(KEY_GENDER, "MALE") ?: "MALE",
        ageText = prefs.getString(KEY_AGE, "23") ?: "23",
        heightText = prefs.getString(KEY_HEIGHT, "178") ?: "178",
        weightText = prefs.getString(KEY_WEIGHT, "75") ?: "75",
        activityName = prefs.getString(KEY_ACTIVITY, "MODERATE") ?: "MODERATE",
        goalName = prefs.getString(KEY_GOAL, "MAINTAIN") ?: "MAINTAIN"
    )

    fun save(data: CalculatorPrefsData) {
        prefs.edit()
            .putString(KEY_GENDER, data.genderName)
            .putString(KEY_AGE, data.ageText)
            .putString(KEY_HEIGHT, data.heightText)
            .putString(KEY_WEIGHT, data.weightText)
            .putString(KEY_ACTIVITY, data.activityName)
            .putString(KEY_GOAL, data.goalName)
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "kbzhu_calculator_prefs"
        private const val KEY_GENDER = "calc_gender"
        private const val KEY_AGE = "calc_age"
        private const val KEY_HEIGHT = "calc_height"
        private const val KEY_WEIGHT = "calc_weight"
        private const val KEY_ACTIVITY = "calc_activity"
        private const val KEY_GOAL = "calc_goal"
    }
}
