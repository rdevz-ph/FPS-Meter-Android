package com.rdevzph.fpsmeter.capability

import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

/** Process-lifetime listeners; the overlay can outlive the activity and its view model. */
internal object ShizukuAccess {
    private val lock = Any()
    private val current = MutableStateFlow(AccessState(false, Availability.UNASSESSED, 0, 0))
    private val available = MutableStateFlow(false)
    private val granted = MutableStateFlow(false)
    val states = current.asStateFlow()
    val availability = available.asStateFlow()
    val permission = granted.asStateFlow()
    private val registered by lazy {
        Shizuku.addBinderReceivedListener { update(true) }
        Shizuku.addBinderDeadListener {
            synchronized(lock) { publish(false, Availability.TEMPORARY, 0, true) }
        }
        Shizuku.addRequestPermissionResultListener { _, _ -> update(true) }
    }

    fun refresh(): AccessState {
        registered
        return update(false)
    }

    private fun update(newGeneration: Boolean): AccessState = synchronized(lock) {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val permission = if (!running) Availability.TEMPORARY else runCatching {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) Availability.RECOGNIZED
            else Availability.DENIED
        }.getOrDefault(Availability.UNKNOWN)
        val old = current.value
        val version = when {
            !running -> 0
            !newGeneration && old.running && old.version > 0 -> old.version
            else -> runCatching { Shizuku.getVersion() }.getOrDefault(0)
        }
        publish(running, permission, version, newGeneration)
    }

    private fun publish(running: Boolean, permission: Availability, version: Int, force: Boolean): AccessState {
        val old = current.value
        val changed = force || old.running != running || old.permission != permission || old.version != version
        val state = AccessState(running, permission, version, old.generation + if (changed) 1 else 0)
        current.value = state
        available.value = state.running
        granted.value = state.granted
        return state
    }
}
