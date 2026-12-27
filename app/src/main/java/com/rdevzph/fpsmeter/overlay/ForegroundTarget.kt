package com.rdevzph.fpsmeter.overlay

/** Only current window focus or a unique resumed activity can identify playback. */
internal object ForegroundTarget {
    private val component = Regex("""([a-zA-Z0-9._]+)/[a-zA-Z0-9._]+""")
    fun resolve(window: String, resumed: () -> String): String? {
        val lines = window.lines()
        val focus = lines.filter { "mCurrentFocus=" in it }
        if (focus.isNotEmpty()) {
            val packages = focus.map { component.find(it)?.groupValues?.get(1) }.distinct()
            if (packages.size != 1) return null
            packages.single()?.let { return it }
            if (focus.none { "com.rdevzph.fpsmeter" in it && "overlay" in it.lowercase() }) return null
        }
        val activities = resumed().lines()
        for (key in listOf("topResumedActivity", "mResumedActivity", "ResumedActivity")) {
            val matches = activities.filter { key in it }
            if (matches.isNotEmpty()) return matches.map { component.find(it)?.groupValues?.get(1) }.distinct().singleOrNull()
        }
        return null
    }

    fun eligible(pkg: String?, home: String?): String? = pkg?.takeUnless {
        it.isBlank() || it == home || it == "com.rdevzph.fpsmeter" || it == "android" ||
            it.contains("launcher",true) || it.contains("quickstep",true) ||
            it.contains("systemui",true) || it.contains("inputmethod",true)
    }
}
