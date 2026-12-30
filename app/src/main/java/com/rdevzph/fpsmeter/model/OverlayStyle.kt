/*
 * FPS Meter Android
 * Copyright (c) 2026 Romel Brosas (https://github.com/rdevz-ph/FPS-Meter-Android)
 * SPDX-License-Identifier: MIT
 */

package com.rdevzph.fpsmeter.model

enum class OverlayStyle(val label: String, val description: String) {
    DEFAULT(
        label = "Default",
        description = "Modern compact badge or multi-line card."
    ),
    MSI_AFTERBURNER(
        label = "RTSS",
        description = "Hardware telemetry layout inspired by MSI Afterburner (RTSS) with dedicated rows and signature styling."
    ),
    CHART(
        label = "Chart",
        description = "Live rolling FPS history chart with a separate draggable circular CPU/GPU load overlay."
    );

    companion object {
        fun fromString(value: String?): OverlayStyle {
            return entries.find { it.name.equals(value, ignoreCase = true) } ?: DEFAULT
        }
    }
}
