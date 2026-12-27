package com.rdevzph.fpsmeter.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Represents an aggregated gameplay FPS session.
 * Stores summary statistics alongside compact second-by-second time-series samples
 * for interactive charting and CSV export.
 */
data class FpsSessionRecord(
    val id: String = UUID.randomUUID().toString(),
    val packageName: String,
    val appName: String,
    val startTime: Long,
    val endTime: Long,
    val durationSeconds: Long,
    val avgFps: Int,
    val maxFps: Int,
    val minFps: Int,
    val fpsVariance: Float = 0f,
    val smoothnessPercent: Float = 100f,
    val low5PercentFps: Float = 0f,
    val maxTemperature: Float = 0f,
    val avgPowerWatts: Float = 0f,
    val maxCpuTemperature: Float = 0f,
    val maxGpuTemperature: Float = 0f,
    val fpsSamples: List<Int> = emptyList(),
    val tempSamples: List<Float> = emptyList(),
    val cpuTempSamples: List<Float> = emptyList(),
    val gpuTempSamples: List<Float> = emptyList(),
    // --- New: CPU / GPU load (percent) ---
    val avgCpuLoad: Int = 0,
    val maxCpuLoad: Int = 0,
    val avgGpuLoad: Int = -1,
    val maxGpuLoad: Int = -1,
    val cpuLoadSamples: List<Int> = emptyList(),
    val gpuLoadSamples: List<Int> = emptyList(),
    // --- Slice 1: provenance + frame hitches ---
    val graphicsApi: String = "",           // VULKAN / OPENGL / UNKNOWN, as FPS Meter saw it
    val apiAssumed: Boolean = false,        // true = detector found nothing and defaulted
    val gpuSource: String = "",             // gpu_busy / kgsl_gpubusy / gpu_work_table / none
    val startElapsedNanos: Long = 0L,       // session start on the boot clock (Perfetto's default clock)
    val maxFrameMs: Int = 0,                // longest single frame seen (ms)
    val framesOver40Ms: Int = 0,            // frames that took longer than 40 ms
    val worstFrameMsSamples: List<Int> = emptyList(),  // longest frame in each recorded second (ms)
    // --- Slice 2: per-core CPU (report) and GPU clock ---
    val coreClusters: String = "",                      // e.g. "0-5|6-7"
    val coreAvgLoad: List<Int> = emptyList(),           // per core, % (-1 = no readings)
    val corePeakLoad: List<Int> = emptyList(),
    val coreBusyPercent: List<Int> = emptyList(),       // % of seconds at 90% or more
    val busiestCoreIndexSamples: List<Int> = emptyList(),   // per recorded second (-1 = no reading)
    val busiestCoreLoadSamples: List<Int> = emptyList(),
    val gpuClockMhzSamples: List<Int> = emptyList()     // per recorded second; 0 = no usable reading, -1 = not collected
) {
    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("id", id)
            put("packageName", packageName)
            put("appName", appName)
            put("startTime", startTime)
            put("endTime", endTime)
            put("durationSeconds", durationSeconds)
            put("avgFps", avgFps)
            put("maxFps", maxFps)
            put("minFps", minFps)
            put("fpsVariance", fpsVariance.toDouble())
            put("smoothnessPercent", smoothnessPercent.toDouble())
            put("low5PercentFps", low5PercentFps.toDouble())
            put("maxTemperature", maxTemperature.toDouble())
            put("avgPowerWatts", avgPowerWatts.toDouble())
            if (graphicsApi.isNotEmpty()) put("graphicsApi", graphicsApi)
            if (apiAssumed) put("apiAssumed", true)
            if (gpuSource.isNotEmpty()) put("gpuSource", gpuSource)
            if (startElapsedNanos > 0L) put("startElapsedNanos", startElapsedNanos)
            if (maxFrameMs > 0) put("maxFrameMs", maxFrameMs)
            if (framesOver40Ms > 0) put("framesOver40Ms", framesOver40Ms)
            if (worstFrameMsSamples.isNotEmpty()) {
                val arr = JSONArray()
                worstFrameMsSamples.forEach { arr.put(it) }
                put("worstFrameMsSamples", arr)
            }
            if (coreClusters.isNotEmpty()) put("coreClusters", coreClusters)
            fun putInts(name: String, list: List<Int>) {
                if (list.isEmpty()) return
                val arr = JSONArray()
                list.forEach { arr.put(it) }
                put(name, arr)
            }
            putInts("coreAvgLoad", coreAvgLoad)
            putInts("corePeakLoad", corePeakLoad)
            putInts("coreBusyPercent", coreBusyPercent)
            putInts("busiestCoreIndexSamples", busiestCoreIndexSamples)
            putInts("busiestCoreLoadSamples", busiestCoreLoadSamples)
            if (gpuClockMhzSamples.any { it >= 0 }) putInts("gpuClockMhzSamples", gpuClockMhzSamples)
            if (maxCpuTemperature > 0f) put("maxCpuTemperature", maxCpuTemperature.toDouble())
            if (maxGpuTemperature > 0f) put("maxGpuTemperature", maxGpuTemperature.toDouble())
            if (avgCpuLoad > 0) put("avgCpuLoad", avgCpuLoad)
            if (maxCpuLoad > 0) put("maxCpuLoad", maxCpuLoad)
            if (avgGpuLoad >= 0) put("avgGpuLoad", avgGpuLoad)
            if (maxGpuLoad >= 0) put("maxGpuLoad", maxGpuLoad)
            if (fpsSamples.isNotEmpty()) {
                val arr = JSONArray()
                fpsSamples.forEach { arr.put(it) }
                put("fpsSamples", arr)
            }
            if (tempSamples.isNotEmpty()) {
                val arr = JSONArray()
                tempSamples.forEach { arr.put(it.toDouble()) }
                put("tempSamples", arr)
            }
            if (cpuTempSamples.isNotEmpty()) {
                val arr = JSONArray()
                cpuTempSamples.forEach { arr.put(it.toDouble()) }
                put("cpuTempSamples", arr)
            }
            if (gpuTempSamples.isNotEmpty()) {
                val arr = JSONArray()
                gpuTempSamples.forEach { arr.put(it.toDouble()) }
                put("gpuTempSamples", arr)
            }
            if (cpuLoadSamples.isNotEmpty()) {
                val arr = JSONArray()
                cpuLoadSamples.forEach { arr.put(it) }
                put("cpuLoadSamples", arr)
            }
            if (gpuLoadSamples.isNotEmpty()) {
                val arr = JSONArray()
                gpuLoadSamples.forEach { arr.put(it) }
                put("gpuLoadSamples", arr)
            }
        }
    }

    companion object {
        fun fromJson(json: JSONObject): FpsSessionRecord? {
            return try {
                val fpsList = mutableListOf<Int>()
                json.optJSONArray("fpsSamples")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        fpsList.add(arr.optInt(i))
                    }
                }
                val tempList = mutableListOf<Float>()
                json.optJSONArray("tempSamples")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        tempList.add(arr.optDouble(i).toFloat())
                    }
                }
                val cpuList = mutableListOf<Float>()
                json.optJSONArray("cpuTempSamples")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        cpuList.add(arr.optDouble(i).toFloat())
                    }
                }
                val gpuList = mutableListOf<Float>()
                json.optJSONArray("gpuTempSamples")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        gpuList.add(arr.optDouble(i).toFloat())
                    }
                }
                val cpuLoadList = mutableListOf<Int>()
                json.optJSONArray("cpuLoadSamples")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        cpuLoadList.add(arr.optInt(i))
                    }
                }
                val gpuLoadList = mutableListOf<Int>()
                json.optJSONArray("gpuLoadSamples")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        gpuLoadList.add(arr.optInt(i))
                    }
                }

                val worstList = mutableListOf<Int>()
                json.optJSONArray("worstFrameMsSamples")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        worstList.add(arr.optInt(i))
                    }
                }

                fun ints(name: String): List<Int> {
                    val out = mutableListOf<Int>()
                    json.optJSONArray(name)?.let { arr ->
                        for (i in 0 until arr.length()) {
                            out.add(arr.optInt(i))
                        }
                    }
                    return out
                }

                val minFps = json.getInt("minFps")
                val fallbackLow5 = json.optDouble("low5PercentFps", minFps.toDouble()).toFloat()

                FpsSessionRecord(
                    id = json.optString("id", UUID.randomUUID().toString()),
                    packageName = json.getString("packageName"),
                    appName = json.optString("appName", json.getString("packageName")),
                    startTime = json.getLong("startTime"),
                    endTime = json.optLong("endTime", json.getLong("startTime")),
                    durationSeconds = json.getLong("durationSeconds"),
                    avgFps = json.getInt("avgFps"),
                    maxFps = json.getInt("maxFps"),
                    minFps = minFps,
                    fpsVariance = json.optDouble("fpsVariance", 0.0).toFloat(),
                    smoothnessPercent = json.optDouble("smoothnessPercent", 100.0).toFloat(),
                    low5PercentFps = fallbackLow5,
                    maxTemperature = json.optDouble("maxTemperature", 0.0).toFloat(),
                    avgPowerWatts = json.optDouble("avgPowerWatts", 0.0).toFloat(),
                    maxCpuTemperature = json.optDouble("maxCpuTemperature", 0.0).toFloat(),
                    maxGpuTemperature = json.optDouble("maxGpuTemperature", 0.0).toFloat(),
                    fpsSamples = fpsList,
                    tempSamples = tempList,
                    cpuTempSamples = cpuList,
                    gpuTempSamples = gpuList,
                    avgCpuLoad = json.optInt("avgCpuLoad", 0),
                    maxCpuLoad = json.optInt("maxCpuLoad", 0),
                    avgGpuLoad = if (json.has("avgGpuLoad")) json.optInt("avgGpuLoad", -1) else gpuLoadList.filter { it in 0..100 }.let { if (it.isEmpty()) -1 else it.average().toInt() },
                    maxGpuLoad = if (json.has("maxGpuLoad")) json.optInt("maxGpuLoad", -1) else gpuLoadList.filter { it in 0..100 }.maxOrNull() ?: -1,
                    cpuLoadSamples = cpuLoadList,
                    gpuLoadSamples = gpuLoadList,
                    graphicsApi = json.optString("graphicsApi", ""),
                    apiAssumed = json.optBoolean("apiAssumed", false),
                    gpuSource = json.optString("gpuSource", ""),
                    startElapsedNanos = json.optLong("startElapsedNanos", 0L),
                    maxFrameMs = json.optInt("maxFrameMs", 0),
                    framesOver40Ms = json.optInt("framesOver40Ms", 0),
                    worstFrameMsSamples = worstList,
                    coreClusters = json.optString("coreClusters", ""),
                    coreAvgLoad = ints("coreAvgLoad"),
                    corePeakLoad = ints("corePeakLoad"),
                    coreBusyPercent = ints("coreBusyPercent"),
                    busiestCoreIndexSamples = ints("busiestCoreIndexSamples"),
                    busiestCoreLoadSamples = ints("busiestCoreLoadSamples"),
                    gpuClockMhzSamples = ints("gpuClockMhzSamples")
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}
