package com.rdevzph.fpsmeter

import android.app.Application
import com.rdevzph.fpsmeter.capability.CapabilityStore
import com.rdevzph.fpsmeter.crash.CrashHandler

class FpsApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // A diagnostic worker failure is handled by the supervisor, without replacing the UI task.
        val process = CrashHandler.getProcessName(this)
        if (process == packageName) CapabilityStore.install(this)
        if (process?.endsWith(":diagnostics_worker") != true) {
            CrashHandler.install(this)
        }
    }
}
