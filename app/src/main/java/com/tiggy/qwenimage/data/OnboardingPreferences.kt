package com.tiggy.qwenimage.data

import android.content.Context

/** Stores whether the user has completed or dismissed the initial getting-started guide. */
object OnboardingPreferences {
    private const val PREFS_NAME = "omni-onboarding"
    private const val KEY_COMPLETED_V3 = "completed_spotlight_v3"

    fun hasCompleted(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_COMPLETED_V3, false)

    fun markCompleted(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_COMPLETED_V3, true)
            .apply()
    }

    fun reset(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_COMPLETED_V3, false)
            .apply()
    }
}
