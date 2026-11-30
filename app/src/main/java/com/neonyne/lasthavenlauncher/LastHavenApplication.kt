package com.neonyne.lasthavenlauncher

import android.app.Application

class LastHavenApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val preferences =
            getSharedPreferences(UpdateFileCleanup.PREFERENCES_NAME, MODE_PRIVATE)
        val clearLogsOnRestart =
            preferences.getBoolean(
                SettingsPreferencePolicy.KEY_CLEAR_DIAGNOSTICS_ON_RESTART,
                SettingsPreferencePolicy.DEFAULT_CLEAR_DIAGNOSTICS_ON_RESTART,
            )
        if (clearLogsOnRestart) Diagnostics.clear(this)
        Diagnostics.info(this, "Application", "Process started")
    }
}
