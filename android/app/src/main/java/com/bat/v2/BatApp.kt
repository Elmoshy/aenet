package com.bat.v2

import android.app.Application

class BatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Engine.install(this)
        Guard.install(this)
        Prefs.resetAllowUnverifiedOnce()
        // subscription auto-update: checks what is due now and keeps checking
        // while this process lives (no background work once Android kills it)
        SubUpdater.start(this)
    }
}
