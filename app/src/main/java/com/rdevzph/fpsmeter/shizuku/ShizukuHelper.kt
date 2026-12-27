package com.rdevzph.fpsmeter.shizuku

import android.util.Log
import com.rdevzph.fpsmeter.capability.ShizukuAccess
import rikka.shizuku.Shizuku

/** User-facing permission requests use the same process-wide access observations as discovery. */
class ShizukuHelper {
    val shizukuAvailable = ShizukuAccess.availability
    val shizukuPermissionGranted = ShizukuAccess.permission

    fun updateAvailability() { ShizukuAccess.refresh() }

    fun requestPermission() {
        try {
            if (ShizukuAccess.refresh().running) Shizuku.requestPermission(1001)
        } catch (e: Exception) {
            Log.e("ShizukuHelper", "Error requesting Shizuku permission", e)
        }
    }
}
