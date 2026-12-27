package com.rdevzph.fpsmeter.overlay

import android.content.Context
import android.graphics.Color
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.perfettolab.foundation.*

/** Only renders and submits requests. The foreground service owns capture and processing. */
internal class PerfettoMenu(context: Context, private val active: () -> String?,
    private val verify: (String,(Boolean)->Unit)->Unit) : LinearLayout(context) {
    private val prefs = context.getSharedPreferences("perfetto_overlay",Context.MODE_PRIVATE)
    private val debug = context.memoryQualificationEnabled()
    private val durations = if (debug) listOf(5,30,60) else listOf(5,30)
    private var seconds = prefs.getInt("duration",5).takeIf { it in durations } ?: 5
    private var memory = MemoryConfiguration.decode(prefs.getString("memory",if(debug) "C" else "A"),debug) ?: MemoryConfiguration.A
    private var analyze = prefs.getBoolean("analyze",false)
    private var checking = false
    private var issue = ""
    private val title = label()
    private val duration = button {
        seconds = durations[(durations.indexOf(seconds)+1)%durations.size]
        prefs.edit().putInt("duration",seconds).apply()
    }
    private val policy = button {
        memory = MemoryConfiguration.entries[(memory.ordinal+1)%MemoryConfiguration.entries.size]
        prefs.edit().putString("memory",memory.name).apply()
    }
    private var detailed = prefs.getBoolean("detailed",false)
    private val sources = button {
        detailed = !detailed
        prefs.edit().putBoolean("detailed",detailed).apply()
    }
    private val mode = button {
        analyze = !analyze
        prefs.edit().putBoolean("analyze",analyze).apply()
    }
    private var replaceLast = false
    private val replacement = button { replaceLast = !replaceLast }
    private val start = button {
        if (ManagedCaptureService.progress.value.running) ManagedCaptureService.cancelActive()
        else active()?.let { pkg ->
            checking = true
            issue = ""
            verify(pkg) { matched ->
                checking = false
                if (isAttachedToWindow) {
                    if (!matched) issue = "Focus changed. Verify target and retry."
                    else launch(pkg,if (analyze) ManagedAction.RECORD_AND_ANALYZE else ManagedAction.RECORD)
                    render()
                }
            }
        }
    }
    private val later = button { launch("",ManagedAction.ANALYZE_RETAINED) }
    private val detail = label()

    init {
        orientation = VERTICAL
        policy.visibility = if (debug) VISIBLE else GONE
    }
    private fun label() = TextView(context).also {
        it.setTextColor(Color.WHITE)
        it.textSize = 13f
        it.setPadding(8,12,8,12)
        addView(it,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
    }
    private fun button(action: ()->Unit) = Button(context).also {
        it.isAllCaps = false
        it.textSize = 13f
        it.setOnClickListener { action(); render() }
        addView(it,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
    }
    private fun launch(pkg: String,action: ManagedAction) {
        issue = ""
        val replace = replaceLast
        replaceLast = false
        runCatching { ManagedCaptureService.launch(context,pkg,seconds,memory,true,action,CaptureSelection.fromOverlay(detailed),replace) }
            .onFailure { issue = it.message ?: "Operation unavailable" }
    }
    private fun render() {
        val state = ManagedCaptureService.progress.value
        val pkg = active()
        val idle = !checking && !state.running
        title.text = "Perfetto  /  " + (if (state.running) state.target else pkg ?: "No focused app")
        duration.text = "Duration   $seconds s" + if (seconds==60) " (experimental)" else ""
        policy.text = "Memory   $memory" + if (memory == MemoryConfiguration.D) " (experimental)" else ""
        sources.text = if (detailed) "Diagnostic trial (5 s process stats)" else "Light scheduling"
        mode.text = if (analyze) "Mode   Record and analyze" else "Mode   Record only"
        start.text = when { state.running -> "Cancel Perfetto"; checking -> "Checking focus"; else -> "Start Perfetto" }
        start.isEnabled = !checking && (state.running || pkg != null)
        if (state.running) replaceLast = false
        replacement.text = if (replaceLast) "Replace once, including partial" else "Protect last trace (tap to allow replacement)"
        later.text = "Analyze last saved trace"
        listOf(duration,policy,sources,mode,later,replacement).forEach { it.isEnabled = idle }
        val elapsed = if (state.running) "${(android.os.SystemClock.elapsedRealtime()-state.since)/1000}s in stage - " else ""
        detail.text = issue.ifEmpty { elapsed + state.message }
    }
    private val tick = object : Runnable {
        override fun run() { render(); postDelayed(this,1000) }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); tick.run() }
    override fun onDetachedFromWindow() { replaceLast = false; removeCallbacks(tick); super.onDetachedFromWindow() }
}
