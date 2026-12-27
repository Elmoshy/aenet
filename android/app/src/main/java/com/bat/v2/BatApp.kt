package com.bat.v2

import android.app.Application
import android.os.Build
import java.io.File

class BatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Engine.install(this)
        // the VPN service lives in its own process and Android runs this there too. A second Guard and
        // SubUpdater in that process fought the first one over the tunnel and the saved servers
        if (processName() != packageName) return
        Guard.install(this)
        Prefs.resetAllowUnverifiedOnce()
        // subscription auto-update: checks what is due now and keeps checking
        // while this process lives (no background work once Android kills it)
        SubUpdater.start(this)
    }

    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) getProcessName()
        else try { File("/proc/self/cmdline").readText().trim('\u0000', ' ', '\n') } catch (e: Exception) { packageName }
}
