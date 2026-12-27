package perfettolab

import java.math.BigInteger

internal fun Any?.integer(): BigInteger = this as? BigInteger ?: throw IllegalArgumentException("Expected integer")
internal fun Map<String,Any?>.integer(key: String): BigInteger = required(key).integer()
internal fun Map<String,Any?>.optionalInteger(key: String): BigInteger? = required(key)?.integer()

data class WindowRow(val raw: Map<String,Any?>) {
    val entityId = raw.optionalInteger("entity_id"); val relatedId = raw.optionalInteger("related_id")
    val name = raw.required("name") as String?; val ts = raw.optionalInteger("ts_ns"); val end = raw.optionalInteger("end_ns")
    val n1 = raw.optionalInteger("n1"); val n2 = raw.optionalInteger("n2")
    val value = raw.required("value") as String?; val unit = raw.required("unit") as String?; val detail = raw.required("detail") as String?
    val textTruncated = raw.integer("text_truncated")
}
data class WindowCoverage(val raw: Map<String,Any?>) {
    val availability = raw.required("availability").str(); val truncated = raw.required("truncated") as Boolean
    val captureCoverage = raw.required("capture_coverage").str()
}
data class WindowCandidate(val raw: Map<String,Any?>) {
    val id = raw.integer("candidate_id"); val gap = WindowRow(raw.required("gap").obj()); val window = WindowRow(raw.required("window").obj())
    val overlaps = raw.required("overlaps").obj()
    val evidence = raw.required("evidence").obj().mapValues { (_,v) -> v.arr().map { WindowRow(it.obj()) } }
    val coverage = raw.required("coverage").obj().mapValues { (_,v) -> WindowCoverage(v.obj()) }
    val deltas = raw.required("counter_deltas").arr().map { it.obj() }
    val schedulingDelay = raw.required("scheduling_delay").obj()
}
data class WindowParameters(val raw: Map<String,Any?>) {
    val minGap = raw.integer("min_gap_ns"); val pre = raw.integer("pre_ns"); val post = raw.integer("post_ns")
    val maxCandidates = raw.integer("max_candidates"); val cap = raw.integer("cap_per_section")
    init {
        require(raw.keys == setOf("min_gap_ns","pre_ns","post_ns","max_candidates","cap_per_section"))
        require(minGap in BigInteger.ONE..BigInteger("60000000000") && pre in BigInteger.ZERO..BigInteger("5000000000") && post in BigInteger.ZERO..BigInteger("5000000000"))
        require(maxCandidates in BigInteger.ONE..BigInteger.TEN && cap in BigInteger.ONE..BigInteger.valueOf(100))
    }
}
data class WindowEvidence(val raw: Map<String,Any?>) {
    val packageName = raw.required("application_package").str(); val parameters = WindowParameters(raw.required("parameters").obj())
    val bounds = WindowRow(raw.required("trace_bounds").obj()); val candidates = raw.required("candidates").arr().map { WindowCandidate(it.obj()) }
    val targetCount = raw.integer("target_process_count_observed"); val qualifyingCount = raw.integer("qualifying_candidate_count")
    val candidateLimitReached = raw.required("candidate_limit_reached") as Boolean
    init { require(raw["schema_version"] == "phase03d1-1") }
    companion object { fun decode(bytes: ByteArray) = WindowEvidence(Json.parse(bytes).obj()) }
}
