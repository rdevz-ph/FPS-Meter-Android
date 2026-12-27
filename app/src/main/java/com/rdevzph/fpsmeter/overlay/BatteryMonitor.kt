package com.rdevzph.fpsmeter.overlay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Monitors battery telemetry including temperature, charge level percentage,
 * voltage, and live power output in Watts (or current in mA fallback).
 */
class BatteryMonitor(private val context: Context) {

    private var batteryTemp: Float = 0f
    private var batteryLevel: Int = -1
    private var batteryVoltageMv: Int = -1
    private var isRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            intent?.let { updateFromIntent(it) }
        }
    }

    fun start() {
        if (!isRegistered) {
            val sticky = context.registerReceiver(
                batteryReceiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            sticky?.let { updateFromIntent(it) }
            isRegistered = true
        }

        if (batteryLevel < 0) {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val cap = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (cap in 0..100) {
                batteryLevel = cap
            }
        }
    }

    fun stop() {
        if (isRegistered) {
            try {
                context.unregisterReceiver(batteryReceiver)
            } catch (e: Exception) {
                // Ignore if already unregistered
            }
            isRegistered = false
        }
    }

    fun getTemperature(): Float = batteryTemp

    fun getLevel(): Int = batteryLevel

    fun getVoltageMv(): Int = batteryVoltageMv

    fun getRawCurrentNow(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        return bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
    }

    fun getRawCurrentAverage(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        return bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE) ?: Int.MIN_VALUE
    }

    /**
     * Returns the current absolute power output in Watts.
     */
    fun getPowerWatts(): Float {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return 0f
        var rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        if (rawCurrent == Int.MIN_VALUE) {
            rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        }
        if (rawCurrent == Int.MIN_VALUE) return 0f

        val currentMa = com.rdevzph.fpsmeter.util.TelemetryUnits.milliamps(rawCurrent) ?: return 0f

        if (batteryVoltageMv <= 0) {
            try {
                val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val volt = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
                if (volt > 0) batteryVoltageMv = volt
            } catch (_: Exception) {}
        }

        val voltageVolts = batteryVoltageMv.coerceAtLeast(0) / 1000.0

        return if (voltageVolts > 0.0 && abs(currentMa) > 0.0) {
            ((abs(currentMa) / 1000.0) * voltageVolts).toFloat()
        } else {
            0f
        }
    }

    /**
     * Calculates real-time power consumption or charging rate in Watts.
     * If the calculated power is zero or voltage is missing, falls back to displaying current in mA.
     */
    fun getPowerText(singleLine: Boolean, showCurrent: Boolean = true): String? {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return null
        var rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        if (rawCurrent == Int.MIN_VALUE) {
            rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        }
        if (rawCurrent == Int.MIN_VALUE) {
            return null
        }

        val signedCurrentMa = com.rdevzph.fpsmeter.util.TelemetryUnits.milliamps(rawCurrent) ?: return null
        val voltageVolts = batteryVoltageMv.coerceAtLeast(0) / 1000.0

        // Calculate power in Watts: P = I (Amps) * V (Volts)
        val watts = if (voltageVolts > 0.0 && abs(signedCurrentMa) > 0.0) {
            (abs(signedCurrentMa) / 1000.0) * voltageVolts
        } else {
            0.0
        }

        val space = if (singleLine) "" else " "
        val sign = if (signedCurrentMa < 0) "-" else if (signedCurrentMa > 0) "+" else ""
        val maInt = abs(signedCurrentMa).roundToInt()
        val maFormatted = if (sign.isNotEmpty()) "$sign$maInt${space}mA" else "$maInt${space}mA"

        // If calculated watts is >= 0.05W (displays as at least 0.1W), format as Watts and mA (e.g. -0.7W (-70mA)).
        // Otherwise, if watt output is zero or voltage is missing, fallback to mA only (e.g. -70mA).
        return if (watts >= 0.05) {
            if (showCurrent) {
                String.format(Locale.US, "%s%.1f%sW (%s)", sign, watts, space, maFormatted)
            } else {
                String.format(Locale.US, "%s%.1f%sW", sign, watts, space)
            }
        } else if (maInt >= 1) {
            if (showCurrent) {
                maFormatted
            } else {
                String.format(Locale.US, "0.0%sW", space)
            }
        } else {
            null
        }
    }

    private fun updateFromIntent(intent: Intent) {
        val temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        batteryTemp = temp / 10f

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) {
            batteryLevel = (level * 100) / scale
        }

        val volt = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        if (volt > 0) {
            batteryVoltageMv = volt
        }

    }
}

