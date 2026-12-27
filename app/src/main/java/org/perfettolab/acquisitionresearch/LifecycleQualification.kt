package org.perfettolab.acquisitionresearch

internal enum class LifecycleStrategy(val wire: Int, val label: String) {
    CONTROL(0, "Exact-session control"),
    CONNECTION(1, "Connection-owned statistics + read-only observer (B2)"),
    GLOBAL_ZERO(2, "Restricted global-zero")
}

internal object LifecycleQualification {
    private const val SENT = 1L
    private const val ENDED = 2L
    private const val CANCEL_ACK = 4L
    private const val EXACT_RELEASE = 16L
    private const val CLOSED = 32L
    private val CONTROL_RELEASE = SENT or ENDED or 8L or EXACT_RELEASE or CLOSED or 64L

    fun mayRetire(invoked: Boolean, unbound: Boolean, binderExited: Boolean,
                  hasReleaseEvidence: () -> Boolean): Boolean {
        // Before invocation, this caller could not have created a recording session.
        // The fence still checks the original claim and boot at retirement.
        return unbound && binderExited && (!invoked || hasReleaseEvidence())
    }

    fun canClear(strategy: LifecycleStrategy, result: LongArray?, preDispatch: Boolean,
                 peerStable: Boolean, routeStable: Boolean, binderExited: Boolean): Boolean {
        if (!binderExited || !routeStable) return false
        if (preDispatch) return result == null
        if (!peerStable || result?.size != 40 || result[0] < 0) return false
        val flags = result[0]
        if (flags and SENT == 0L) {
            // Native sets SENT before attempting the first enable write. Missing flags alone
            // cannot establish pre-dispatch. Require a closed socket and coherent early error.
            return flags == CLOSED && result[1] in 1L..5L && result[2] > 0L &&
                result[4] == -1L && result[5] == -1L && result[6] == 0L &&
                result[7] == 0L && result[8] == 0L &&
                (1..3).all { phase ->
                    val i = 12 + 7 * phase
                    (i..i+5).all { result[it] == -1L } && result[i+6] == 0L
                }
        }
        if (strategy != LifecycleStrategy.CONTROL || flags > 255 || result[1] != 11L ||
            flags and CONTROL_RELEASE != CONTROL_RELEASE) return false
        return result[2] == 0L && (result[3] == 0L || flags and CANCEL_ACK != 0L)
    }

    /** Binder identity is checked independently of native lifecycle observations. */
    data class Request(val attempt: String, val epoch: String, val strategy: LifecycleStrategy,
                       val scripted: Boolean, val configuration: String) {
        fun review(fields: Map<String, Any?>, binderAlive: Boolean, deathObserved: Boolean): ReceiptReview {
            val before = fields["preDispatch"] as? Boolean
            val digest = fields["configuration"] as? String
            val failure = (fields["failure"] as? String)?.take(400)
            val phases = fields["phases"] as? LongArray
            val observer = fields["observer"] as? LongArray
            val peerStable = fields["peerStable"] as? Boolean
            val problems = buildList {
                if (!binderAlive) add("reply Binder unavailable")
                if (deathObserved) add("reply Binder death observed")
                if (fields["attempt"] != attempt) add("attempt missing or mismatched")
                if (epoch.isBlank() || fields["epoch"] != epoch) add("service epoch missing or mismatched")
                if (fields["strategy"] != strategy.wire) add("strategy missing or mismatched")
                if (fields["scripted"] != scripted) add("scripted flag missing or mismatched")
                when (before) {
                    null -> add("preDispatch missing or invalid")
                    true -> {
                        if (failure.isNullOrBlank()) add("pre-dispatch failure detail missing or invalid")
                        if ("phases" in fields) add("owner phases present in pre-dispatch receipt")
                        if ("observer" in fields) add("observer present in pre-dispatch receipt")
                        if ("configuration" in fields && digest != configuration) add("configuration digest mismatched")
                    }
                    false -> {
                        if (digest != configuration) add("configuration digest missing or mismatched")
                        if ("failure" in fields) add("service reported a failure after entering native lifecycle")
                        if (phases?.size != 40) add("owner phases missing, malformed or wrong length")
                        if (strategy == LifecycleStrategy.CONNECTION) {
                            if (observer?.size != 14) add("B2 observer missing, malformed or wrong length")
                        } else if ("observer" in fields) add("unexpected B2 observer field")
                        if (peerStable == null) add("post-native peer continuity missing or invalid")
                    }
                }
            }
            val accepted = if (problems.isEmpty() && before != null)
                AcceptedReceipt(before,peerStable == true,digest,phases,observer,failure)
            else null
            return ReceiptReview(accepted,problems,before,"phases" in fields,phases,
                "observer" in fields,observer,failure)
        }
    }

    data class AcceptedReceipt(val preDispatch: Boolean, val peerStable: Boolean, val configuration: String?,
                               val phases: LongArray?, val observer: LongArray?, val failure: String?)

    /** Returned data can be displayed even when the release path receives no accepted receipt. */
    data class ReceiptReview(val accepted: AcceptedReceipt?, val problems: List<String>, val preDispatch: Boolean?,
                             val ownerPresent: Boolean, val returnedOwner: LongArray?, val observerPresent: Boolean,
                             val returnedObserver: LongArray?, val serviceFailure: String?) {
        fun rejectionDetail() = buildString {
            require(accepted == null)
            append("Lifecycle receipt rejected for release and qualification. ")
            append(problems.joinToString(", ")).append('.')
            append("\nService preDispatch ").append(preDispatch ?: "missing or invalid")
            append(" / owner field ").append(fieldState(ownerPresent,returnedOwner))
            append(" / observer field ").append(fieldState(observerPresent,returnedObserver))
            serviceFailure?.let { append("\nService failure ").append(it) }
            returnedOwner?.takeIf { it.size == 40 }?.let {
                append("\nUnverified owner evidence\n").append(describe(it))
            }
            returnedObserver?.takeIf { it.size == 14 }?.let {
                append("\nUnverified observer evidence\n").append(describeObserver(false,it))
            }
        }

        private fun fieldState(present: Boolean, value: LongArray?) = when {
            !present -> "absent in reply"
            value == null -> "invalid type or null"
            else -> "${value.size} values"
        }
    }

    /** Qualification evidence only. This cannot authorize dispatch, journal removal or publication. */
    fun corroboratedLegacy(strategy: LifecycleStrategy, scripted: Boolean, result: LongArray?,
                           peerStable: Boolean, routeStable: Boolean, binderExited: Boolean): Boolean {
        if (strategy == LifecycleStrategy.CONTROL || !peerStable || !routeStable || !binderExited ||
            result?.size != 40) return false
        return matchingLegacyRows(scripted,result)
    }

    fun matchingLegacyRows(scripted: Boolean, result: LongArray, seconds: Int = 5,
                           mask: Int = 0, manual: Boolean = false): Boolean {
        if (seconds !in setOf(5,30,60) || (mask != 0 && (mask !in 1..15 || mask and 1 == 0))) return false
        if (scripted && (manual || mask != 0 || seconds != 5)) return false
        val buffers = if (mask == 0) 1L else 2L
        val capacity = com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.capacity(seconds,mask != 0)
        val sources = 3L or ((mask and 14).toLong() shl 1)
        val stop = if (manual) 1L else if (scripted) 11L else 0L
        if (result.size != 40) return false
        val expectedFlags = if (stop != 0L) 239L else 235L
        if (result[0] != expectedFlags || result[1] != 11L || result[2] != 0L ||
            result[3] != stop || result[4] <= 0L ||
            result[5] <= 0L || result[6] != sources || result[7] != 1L || result[8] != 1L ||
            result[9] != buffers || result[10] != 1048576L || result[11] != (if (buffers == 2L) 262144L else 0L) ||
            result[5] >= capacity || (stop == 0L && result[4] < seconds*1000L)) return false
        // A complete, serialized stopped-but-present phase distinguishes total from started.
        for (phase in 0..3) {
            val at = 12 + phase * 7
            val attached = phase == 1 || phase == 2
            if (result[at] != 0L || result[at + 1] != (if (attached) 1L else 0L) ||
                result[at + 2] != (if (phase == 1) 1L else 0L) || result[at + 3] != -1L) return false
            if (attached) {
                if (result[at + 4] != 0L || result[at + 5] != 1L || result[at + 6] != buffers) return false
            } else if (result[at + 4] != -4L || result[at + 5] != -1L || result[at + 6] != 0L) return false
        }
        return true
    }

    // A transport-level negative remains untyped. Never use this predicate in canClear.
    fun observerAgrees(combined: Boolean, row: LongArray?): Boolean = combined &&
        row != null && row.contentEquals(longArrayOf(0,96, 0,1,0,-1,-4,0, 0,0,0,-1,-4,0))

    /** Evidence for review only. Never persisted as a device grant or consulted by canClear. */
    enum class EndpointReview { INCONCLUSIVE, NATURAL_CONTRAST, CANCEL_CONTRAST }

    fun reviewEndpoints(strategy: LifecycleStrategy, scripted: Boolean, owner: LongArray?,
                        observer: LongArray?, peerStable: Boolean, routeStable: Boolean,
                        binderExited: Boolean): EndpointReview {
        if (strategy != LifecycleStrategy.CONNECTION ||
            !observerAgrees(corroboratedLegacy(strategy, scripted, owner, peerStable, routeStable, binderExited),
                observer)) return EndpointReview.INCONCLUSIVE
        return if (scripted) EndpointReview.CANCEL_CONTRAST else EndpointReview.NATURAL_CONTRAST
    }

    fun describeObserver(combined: Boolean, row: LongArray?): String {
        if (row?.size != 14) return "B2 observer unavailable. No release authorization."
        fun phase(i: Int) = "state ${status(row[i])}, total ${field(row[i+1])}, started ${field(row[i+2])}, " +
            "exact ${field(row[i+3])}, stats ${status(row[i+4])}, rows ${row[i+5]}"
        return "B2 read-only observer error ${row[0]}, flags ${row[1]}\n" +
            "Before free: ${phase(2)}\nAfter free: ${phase(8)}\n" +
            "Endpoint contrast matched: ${observerAgrees(combined,row)}. Review only."
    }

    fun describe(result: LongArray): String {
        require(result.size == 40)
        val phases = listOf("Idle", "Active", "Stopped", "After FreeBuffers")
        val lines = phases.mapIndexed { index, label ->
            val at = 12 + index * 7
            "$label / state RPC ${status(result[at])}, total ${field(result[at + 1])}, " +
                "started ${field(result[at + 2])}, exact ${field(result[at + 3])}, " +
                "stats ${status(result[at + 4])}, geometry match ${field(result[at + 5])}, rows ${result[at + 6]}"
        }
        return "Native stage ${result[1]}, flags ${result[0]}, error ${result[2]}, stop ${result[3]}\n" +
            "Elapsed ${result[4]} ms, sealed bytes ${result[5]} discarded. " +
            "Named starts mask ${result[6]}, aggregate start ${result[7]}\n" +
            "Expected ${result[9]} buffers, first sizes ${result[10]}/${result[11]} bytes\n" +
            lines.joinToString("\n") + "\nSelected evidence pattern matched ${result[8] == 1L}"
    }

    private fun field(value: Long) = if (value >= 0) value.toString() else "absent"
    private fun status(value: Long) = when (value) {
        0L -> "ok"
        -1L -> "not attempted"
        -2L -> "matched negative"
        -3L -> "matched request error"
        -4L -> "matched negative (success omitted)"
        else -> "errno $value"
    }
}


/** Explicit debug recording mode. Historical review receipts never grant clearance. */
internal enum class CaptureRoute { AUTO, EXACT, B2_KEEP, B2_CANCEL, B2_INTERRUPT }

internal object RetainedB2 {
    const val STRATEGY = "b2-retained-v1"

    fun verifyRows(owner: LongArray, observer: LongArray, scripted: Boolean, seconds: Int, mask: Int, manual: Boolean = false) {
        val combined = LifecycleQualification.matchingLegacyRows(scripted,owner,seconds,mask,manual)
        require(combined) { "B2_OWNER " + when {
            owner.size!=40 -> "shape"
            owner[2]!=0L || owner[1]!=11L -> "native stage ${owner[1]} errno ${owner[2]}"
            owner[3]==12L -> "startup incomplete"
            owner[3]!=(if (manual) 1L else if (scripted) 11L else 0L) -> "stop ${owner[3]}"
            owner[6]!=(3L or ((mask and 14).toLong() shl 1)) || owner[7]!=1L -> "producer activation"
            owner[0]!=(if (manual || scripted) 239L else 235L) -> "release flags"
            owner[4]<=0 || (!manual && !scripted && owner[4]<seconds*1000L) -> "duration"
            owner[5]<=0 || owner[5]>=com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.capacity(seconds,mask!=0) -> "sealed bytes"
            owner[9]!=(if (mask==0) 1L else 2L) || owner[10]!=1048576L ||
                owner[11]!=(if (mask==0) 0L else 262144L) -> "configured geometry"
            else -> {
                val phases=listOf("idle","active","stopped","released")
                val keys=listOf("state","total","started","visibility","stats","geometry","count")
                val count=if (mask==0) 1L else 2L
                val expected=longArrayOf(0,0,0,-1,-4,-1,0, 0,1,1,-1,0,1,count,
                    0,1,0,-1,0,1,count, 0,0,0,-1,-4,-1,0)
                val i=expected.indices.firstOrNull { expected[it]!=owner[12+it] }
                if (i==null) "native pattern or request" else phases[i/7]+" "+keys[i%7]
            }
        } }
        require(LifecycleQualification.observerAgrees(combined,observer)) { "B2_OBSERVER contrast mismatch" }
    }

    fun verifyResponse(fields: Map<String,Any?>, request: LifecycleQualification.Request,
                       live: Boolean, death: Boolean, seconds: Int = 5, mask: Int = 0,
                       manual: Boolean = false) {
        require(request.strategy == LifecycleStrategy.CONNECTION) { "B2_STRATEGY" }
        val review = request.review(fields,live,death)
        val accepted = review.accepted ?: error("B2_ENVELOPE " + review.problems.joinToString())
        require(!accepted.preDispatch) { "B2_SERVICE_PREFLIGHT " + serviceIssue(fields) }
        fun expect(key: String, value: Any) {
            require(fields[key] == value) { "B2_FIELD_$key missing or mismatched" }
        }
        expect("peerStable",true)
        expect("ownership",STRATEGY)
        expect("digest",request.configuration)
        expect("version",RecordingEvidence.VERSION)
        expect("phase","NATIVE_RETURNED")
        expect("ambiguous",true) // JNI set SENT before attempting the enable write.
        val profile = CaptureProfile.select(seconds,false,true)
        expect("profile",profile.code)
        expect("encoded_mask",mask)
        expect("start_limit",profile.startBytes())
        expect("stop_limit",profile.stopBytes())
        expect("duration_ms",profile.durationMs)
        require((fields["start_available_bytes"] as? Long ?: -1) >= profile.startBytes()) { "B2_START_AVAILABLE" }
        require(!(fields["peer"] as? String).isNullOrBlank()) { "B2_PEER" }
        require("session" !in fields) { "B2_UNEXPECTED_SESSION" }
        val owner = requireNotNull(accepted.phases) { "B2_OWNER_ABSENT" }
        verifyRows(owner,requireNotNull(accepted.observer) { "B2_OBSERVER_ABSENT" },request.scripted,seconds,mask,manual)
        expect("flags",owner[0].toInt())
        expect("errno",0)
        expect("stop",owner[3].toInt())
        expect("capture_ms",owner[4])
        expect("bytes",owner[5])
    }

    private fun serviceIssue(fields: Map<String,Any?>): String {
        val issue = (fields["failure"] as? String)?.substringAfter(": ") ?: return "none"
        return when {
            issue.startsWith("Cancelled before") -> "CANCELLED"
            issue.startsWith("Start resource observation") -> "SAMPLE_INVALID"
            issue.startsWith("No eligible rolling") -> "WINDOW_UNAVAILABLE"
            issue.startsWith("Sustained full") -> "FULL_STALL"
            issue.startsWith("MemAvailable fell") -> "FAST_DECLINE"
            issue.startsWith("Memory trend") -> "RESERVE"
            issue.startsWith("Sustained severe") -> "PRESSURE"
            issue.startsWith("Available memory") -> "FLOOR"
            issue.startsWith("Start MemAvailable") -> "ADMISSION"
            issue.startsWith("Fresh same-service") -> "PEER_CHANGED"
            issue.startsWith("Exact wire") -> "CONFIG"
            issue.startsWith("B2 receipt") -> "JNI_SHAPE"
            issue.startsWith("Dispatch window") || issue.startsWith("Service expiry") -> "DEADLINE"
            else -> "SERVICE_EXCEPTION"
        }
    }

    fun inspect(fields: Map<String,Any?>, descriptor: Boolean, mask: Int) = buildString {
        append("Returned, unverified. Descriptor $descriptor. Expected starts ${3 or ((mask and 14) shl 1)}, buffers ")
        append(if (mask==0) "1048576" else "1048576/262144")
        append("\nStage ${fields["stage"]}, phase ${fields["phase"]}, preDispatch ${fields["preDispatch"]}, issue ${serviceIssue(fields)}")
        append("\n${(fields["memory"] as? String)?.substringBefore(" timeline")?.take(512)}")
        val extra=fields["startupGeometry"] as? LongArray
        if (extra?.size==6) append("\nStartup mask/aggregate and active/stopped sizes ${extra.toList()} (zero slots may be unobserved)")
        val owner=fields["phases"] as? LongArray
        if (owner?.size==40) {
            val flags=owner[0].toInt()
            append("\nEnable attempted ${flags and 1 != 0}, terminal ${flags and 2 != 0}, disable ack ${flags and 4 != 0}, free ack ${flags and 8 != 0}, sealed ${flags and 128 != 0}\n")
            append(LifecycleQualification.describe(owner).replace(" discarded."," reported."))
        } else append(if ("phases" in fields) "\nOwner malformed" else "\nOwner absent")
        val observer=fields["observer"] as? LongArray
        if (observer?.size==14) append("\n"+LifecycleQualification.describeObserver(true,observer).substringBefore("Endpoint contrast"))
        else append(if ("observer" in fields) "\nObserver malformed" else "\nObserver absent")
    }

    fun verifyStaged(file: java.io.File, identity: org.perfettolab.foundation.CaptureIdentity,
                     cancelled: () -> Boolean) {
        require(file.length() == identity.bytes && identity.bytes in 1L until 120000000L) { "B2_ARTIFACT_SIZE" }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            var count = 0L
            fun consume(buffer: ByteArray, limit: Int): Int {
                check(!cancelled()) { "Cancelled during staged trace verification" }
                val n = input.read(buffer,0,limit)
                require(n > 0) { "B2_ARTIFACT_SHORT_READ" }
                digest.update(buffer,0,n)
                count += n
                return n
            }
            fun advance(buffer: ByteArray, end: Long) {
                require(end in count..identity.bytes) { "B2_ARTIFACT_OFFSET" }
                while (count < end) consume(buffer,minOf(buffer.size.toLong(),end-count).toInt())
            }
            org.perfettolab.foundation.TraceMetadataProbe(identity.bytes,"") { offset,buffer,limit ->
                // Include skipped packet payloads in the digest.
                advance(buffer,offset)
                consume(buffer,limit)
            }.verifyPacketFraming()
            if (count < identity.bytes) advance(ByteArray(65536),identity.bytes)
            require(input.read() == -1) { "B2_ARTIFACT_TRAILING" }
            identity.verify(count,digest.digest().joinToString("") { "%02x".format(it) })
        }
    }

    // Prior accepted evidence only narrows the trial envelope. It never substitutes for a live guard.
    fun minuteEligible(prior: Map<*,*>, boot: Int, target: String, mask: Int, protection: String, capacity: Int): Boolean {
        val size = prior["bytes"].toString().toLongOrNull() ?: return false
        return prior["requestedSeconds"]=="30" && prior["ownership"]==STRATEGY &&
            prior["protection"]==protection && prior["configuration"]=="C" &&
            prior["boot"]==boot.toString() && prior["target"]==target &&
            prior["source_mask_v1"]==mask.toString() && prior["journal_retired"]==true &&
            prior["incomplete"]==false && size in 1L until capacity/2L &&
            size*2+(16L shl 20)<=capacity
    }

    fun verifySaved(fields: Map<*,*>, bytes: Long) {
        val seconds = (fields["requestedSeconds"] as String).toInt()
        val mask = (fields["source_mask_v1"] as String).toInt()
        if (seconds==60) require(fields["protection"] in setOf(RecordingResources.VM,RecordingResources.PSI)) {
            "B2 minute resource receipt absent"
        }
        require(fields["ownership"] == STRATEGY && fields["flags"] == "235" &&
            seconds in setOf(5,30,60) && fields["wire_revision"] == "2" &&
            fields["configuration"] == "C" && fields["requested_profile"] == (if (mask == 0) "LIGHT" else "DIAGNOSTIC") &&
            fields["capacity"] == com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.capacity(seconds,mask!=0).toString() && fields["incomplete"] == false &&
            fields["stop"] == "0" && fields["errno"] == "0" && "session" !in fields &&
            fields["journal_retired"] == true && fields["peerStable"] == true &&
            (fields["boot"] as String).toInt() >= 0 && (fields["epoch"] as String).isNotBlank() &&
            (fields["peer"] as String).isNotBlank())
        fun rows(key: String) = (fields[key] as String).split(',').map { it.toLong() }.toLongArray()
        val owner = rows("owner_rows")
        verifyRows(owner,rows("observer_rows"),false,seconds,mask)
        require(owner[5] == bytes && fields["capture_ms"] == owner[4].toString())
    }
}
