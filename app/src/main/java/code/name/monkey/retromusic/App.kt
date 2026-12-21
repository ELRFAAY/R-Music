/*
 * Copyright (c) 2020 Hemanth Savarla.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 */
package code.name.monkey.retromusic

import android.app.Application
import androidx.preference.PreferenceManager
import cat.ereza.customactivityoncrash.config.CaocConfig
import code.name.monkey.appthemehelper.ThemeStore
import code.name.monkey.appthemehelper.util.VersionUtils
import code.name.monkey.retromusic.activities.ErrorActivity
import code.name.monkey.retromusic.activities.MainActivity
import code.name.monkey.retromusic.appshortcuts.DynamicShortcutManager
import code.name.monkey.retromusic.helper.WallpaperAccentManager
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class App : Application() {

    private val wallpaperAccentManager = WallpaperAccentManager(this)

    override fun onCreate() {
        super.onCreate()
        instance = this
        logPreviousExits()
        code.name.monkey.retromusic.service.AppWatchdog.start(this)
        code.name.monkey.retromusic.vocal.VocalSeparator.init(this)
        code.name.monkey.retromusic.util.IncognitoMode.refreshNotification(this)

        startKoin {
            androidContext(this@App)
            modules(appModules)
        }
        // default theme; the version was bumped from 3 to 4 so existing installs also get the
        // R Music logo green once (the accent can still be changed in settings afterwards)
        if (!ThemeStore.isConfigured(this, 4)) {
            ThemeStore.editTheme(this)
                .accentColorRes(R.color.logo_green)
                .coloredNavigationBar(true)
                .commit()
        }
        wallpaperAccentManager.init()
        code.name.monkey.retromusic.helper.AutoBackupScheduler.update(this)

        if (VersionUtils.hasNougatMR())
            DynamicShortcutManager(this).initDynamicShortcuts()

        // setting Error activity
        CaocConfig.Builder.create().errorActivity(ErrorActivity::class.java)
            .restartActivity(MainActivity::class.java).apply()
        // Keep the last crash on disk so the app can offer it for sharing at the next start.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                java.io.File(filesDir, "last_crash.txt").writeText(
                    java.util.Date().toString() + " thread=" + t.name + "\n" + android.util.Log.getStackTraceString(e)
                )
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }

        // Set Default values for now playing preferences
        // This will reduce startup time for now playing settings fragment as Preference listener of AbsSlidingMusicPanelActivity won't be called
        PreferenceManager.setDefaultValues(this, R.xml.pref_now_playing_screen, false)
    }

    override fun onTerminate() {
        super.onTerminate()
        wallpaperAccentManager.release()
    }

    companion object {
        private var instance: App? = null

        fun getContext(): App {
            return instance!!
        }

        fun isProVersion(): Boolean {
            return true
        }
    }

    /**
     * Android remembers why the previous runs of this app ended (low memory, crash, native crash, ANR,
     * killed by the battery manager...). Write the new ones to the in-app log (Settings > R settings),
     * so a freeze can be diagnosed without a computer.
     */
    private fun logPreviousExits() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return
        Thread {
            try {
                val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
                val prefs = getSharedPreferences("exit_log", MODE_PRIVATE)
                val last = prefs.getLong("last", 0L)
                val exits = am.getHistoricalProcessExitReasons(packageName, 0, 8)
                    .filter { it.timestamp > last }
                    .sortedBy { it.timestamp }
                val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US)
                for (e in exits) {
                    val reason = when (e.reason) {
                        android.app.ApplicationExitInfo.REASON_CRASH -> "CRASH (Java)"
                        android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH (native)"
                        android.app.ApplicationExitInfo.REASON_ANR -> "ANR (app not responding)"
                        android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "KILLED: low memory"
                        android.app.ApplicationExitInfo.REASON_SIGNALED -> "KILLED by signal ${e.status}"
                        android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by the user"
                        android.app.ApplicationExitInfo.REASON_USER_STOPPED -> "force-stopped by the user"
                        android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "KILLED: too many resources"
                        android.app.ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency died"
                        android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "init failure"
                        android.app.ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission change"
                        android.app.ApplicationExitInfo.REASON_EXIT_SELF -> "exit by the app itself"
                        else -> "other (${e.reason})"
                    }
                    code.name.monkey.retromusic.service.ServiceLog.add(
                        this,
                        "PREVIOUS RUN ENDED ${fmt.format(java.util.Date(e.timestamp))}: $reason" +
                            " | ${e.description ?: ""} | rss=${e.rss / 1024} MB importance=${e.importance}"
                    )
                }
                if (exits.isNotEmpty()) prefs.edit().putLong("last", exits.last().timestamp).apply()
            } catch (_: Throwable) {
            }
        }.start()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        code.name.monkey.retromusic.service.AppWatchdog.onMemory(this, "LOW MEMORY warning from the system")
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW && level != TRIM_MEMORY_UI_HIDDEN && level != TRIM_MEMORY_BACKGROUND)
            code.name.monkey.retromusic.service.AppWatchdog.onMemory(this, "memory trim level $level")
    }
}
