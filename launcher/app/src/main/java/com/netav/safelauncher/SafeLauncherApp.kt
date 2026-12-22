package com.netav.safelauncher

import android.app.Application
import com.netav.safelauncher.util.CrashLogger

class SafeLauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        CrashLogger.info(this, "App started (NetaV Safe Launcher v1.0.0)")
    }
}
