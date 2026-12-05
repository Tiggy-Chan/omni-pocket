package com.tiggy.qwenimage.data

import android.content.Context

/** Stores whether the user has completed or dismissed the initial getting-started guide. */
object OnboardingPreferences {
    private const val PREFS_NAME = "omni-onboarding"
    private const val KEY_COMPLETED_V1 = "completed_v1"

    fun hasCompleted(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_COMPLETED_V1, false)

    fun markCompleted(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_COMPLETED_V1, true)
            .apply()
    }

    fun reset(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_COMPLETED_V1, false)
            .apply()
    }
}
