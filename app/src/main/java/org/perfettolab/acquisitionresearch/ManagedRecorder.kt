package org.perfettolab.acquisitionresearch

import android.content.*
import android.os.*
import android.system.Os
import com.rdevzph.fpsmeter.capability.*
import org.perfettolab.foundation.*
import rikka.shizuku.Shizuku
import java.io.File
import java.util.UUID
import java.util.concurrent.*

/** A zero count means the death recipient has already run. Require it only after shutdown. */
internal class RecorderExit {
    private val death = CountDownLatch(1)
    fun observed() = death.count == 0L
    fun signal() = death.countDown()
    fun continuous(live: Boolean) = live && !observed()
    fun awaitExit() = death.await(6,TimeUnit.SECONDS)
}

internal object RecorderProof {
    fun released(phase: String?, flags: Int, ambiguous: Boolean): Boolean = when (phase) {
        "PREFLIGHT" -> flags == 0 && !ambiguous
        "NATIVE_RETURNED" -> if (ambiguous) flags and 63 == 63 else flags == 32
        else -> false
    }

    fun complete(flags: Int, stop: Int, session: Long, stable: Boolean, seconds: Int, elapsed: Long, bytes: Long) =
        flags == 127 && stop == 0 && session > 0 && stable && seconds in setOf(5,30,60) &&
            elapsed >= seconds * 1000L && bytes in 1L until SchedulingCaptureConfig.capacity(seconds).toLong()

    fun retainable(flags: Int, stop: Int, session: Long, stable: Boolean, seconds: Int, elapsed: Long, bytes: Long, errno: Int, expanded: Boolean = false) =
        flags == 127 && errno == 0 && stop in setOf(0,2,3,4,6,8,9,10) && session > 0 && stable &&
            seconds in setOf(5,30,60) && elapsed > 0 && bytes in 1L until SchedulingCaptureConfig.capacity(seconds,expanded).toLong()

    fun endReason(stop: Int, elapsed: Long, requested: Long, bytes: Long, capacity: Long): String = when {
        stop != 0 -> reason(stop)
        elapsed >= requested -> "Requested interval elapsed, coverage unverified"
        capacity - bytes in 0L..65536L -> "Early end near file capacity (likely next packet did not fit)"
        else -> "Early service end, cause unconfirmed"
    }

    fun reason(stop: Int) = when (stop) {
        0 -> "Early service end or output limit"
        1 -> "Cancelled by user"
        2 -> "Available memory at emergency floor"
        3 -> "Memory observation stale or unavailable"
        4 -> "Recorder deadline exceeded"
        6 -> "Full memory pressure stall"
        8 -> "Rapid memory decline near floor"
        9 -> "Projected memory reserve loss. Try a shorter capture or wait for memory to stabilize."
        10 -> "Sustained pressure near the emergency floor"
        13 -> "Direct reclaim, allocation stall or OOM counter increased"
        else -> "Unrecognized stop"
    }

    fun validateSink(seconds: Int, capacity: Long, written: Long, expanded: Boolean = false) {
        val expected = SchedulingCaptureConfig.capacity(seconds,expanded).toLong()
        check(capacity == expected) { "Recorder descriptor capacity $capacity, expected $expected bytes" }
        check(written in 1L until capacity) { "Invalid or full recorder output ($written of $capacity bytes)" }
    }
}

internal class ManagedRecorder(private val context: Context) {
    var outcome = ""
        private set
    var partial = false
        private set
    @Volatile var cancelled = false
    @Volatile private var stop: (() -> Unit)? = null
    // Never back up a live latch. A later OS boot proves the old shell, socket and traced session cannot survive.
    private fun currentBoot() = android.provider.Settings.Global.getInt(context.contentResolver,
        android.provider.Settings.Global.BOOT_COUNT,-1).also { check(it >= 0) { "No boot identity" } }

    private fun syncDirectory() {
        val fd = Os.open(directory.path, android.system.OsConstants.O_RDONLY, 0)
        try {
            check(android.system.OsConstants.S_ISDIR(Os.fstat(fd).st_mode))
            Os.fsync(fd)
        } finally { Os.close(fd) }
    }
    private val directory = File(context.noBackupFilesDir, "managed")
    private val fence = RecorderFence(directory, ::currentBoot, ::syncDirectory)
    fun file(identity: CaptureIdentity) = File(directory,identity.attempt + ".pftrace")
    private val receiptFile = File(directory,"receipt.json")

    fun retained(): Pair<CaptureIdentity,String> = readSaved(directory).also {
        describe(perfettolab.Json.parse(receiptFile.readBytes()) as Map<*,*>)
    }

    private fun describe(fields: Map<*,*>) {
        partial = fields["incomplete"] == true
        val stop = fields["stop"].toString().toIntOrNull() ?: 0
        val label = if (partial) "INCOMPLETE (stop $stop): " + (fields["termination"] ?: RecorderProof.reason(stop)) else "Finalized, coverage unverified"
        val mask = fields["source_mask_v1"]?.toString()?.toInt() ?: 0
        val timing = if ("bind_ms" in fields) " Bind ${fields["bind_ms"]}, peer ${fields["qualify_ms"]}, admission ${fields["admit_ms"]} ms." else ""
        val ownership = if (fields["ownership"] == RetainedB2.STRATEGY)
            "B2 qualified release, journal retired on boot ${fields["boot"]}. " else ""
        outcome = ownership + (fields["protection"]?.let { "$it. " } ?: "") + "${SchedulingCaptureConfig.describe(mask,fields["wire_revision"]?.toString()?.toInt() ?: 1)}. $label. Capture ${fields["capture_ms"]}/${fields["duration_ms"]} ms." +
            (if ("prepare_ms" in fields) " Prep ${fields["prepare_ms"]}, init ${fields["init_ms"]}, release and copy ${fields["release_ms"]} ms. Min available ${fields["min_available"]} bytes." else "") + timing +
            (if (partial) " " + fields["memory"].toString().substringBefore(" timeline") else "")
    }

    companion object {

      internal fun replaceable(directory: File, allowed: Boolean): CaptureIdentity? {
        if (!File(directory,"receipt.json").exists()) return null
        check(allowed) { "Last trace protected. Back it up first, then allow replacement for one recording." }
        return readSaved(directory).first
      }

      internal fun readSaved(directory: File): Pair<CaptureIdentity,String> {
        val receiptFile = File(directory,"receipt.json")
        check(receiptFile.length() in 1L..16384L) { "No retained recording receipt" }
        val proof = perfettolab.Json.parse(receiptFile.readBytes()) as? Map<*,*> ?: error("Malformed recording receipt")
        val id = CaptureIdentity(proof["attempt"].toString(),proof["bytes"].toString().toLong(),proof["sha256"].toString())
        EvidencePublication.verifyRecorder(proof,id)
        val target = proof["target"] as? String ?: error("Earlier recording has no bound target")
        perfettolab.ExtractionAssembler.render("{{PACKAGE_LITERAL}}",target)
        check(File(directory,id.attempt + ".pftrace").length() == id.bytes) { "Retained recording missing or size changed" }
        return id to target
      }
    }

    fun cancel() {
        cancelled = true
        stop?.let { request -> Thread { runCatching(request) }.start() }
    }

    // Shares the atomic acquisition latch with overlay starts. Never opens the retained trace.
    fun inspectCapabilities(): String {
        check(context.memoryQualificationEnabled()) { "Debug build required" }
        val access = ShizukuAccess.refresh()
        check(access.granted) { "Shizuku permission unavailable" }
        fun boot() = android.provider.Settings.Global.getInt(context.contentResolver,
            android.provider.Settings.Global.BOOT_COUNT, -1)
        val initial = boot()
        check(initial >= 0) { "Boot identity unavailable" }
        check(directory.isDirectory || directory.mkdir()) { "Recorder journal unavailable" }

        val args = Shizuku.UserServiceArgs(ComponentName(context, RecorderService::class.java))
            .daemon(false).processNameSuffix("fpsreview")
        val ready = ArrayBlockingQueue<IBinder>(1)
        val exit = RecorderExit()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) { ready.offer(binder) }
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        val marker = fence.claim(initial,"review-${UUID.randomUUID()}","read-only")
        var bound = false
        var linked = false
        val evidence: String
        try {

            Shizuku.bindUserService(args,connection)
            bound = true
            val binder = ready.poll(10,TimeUnit.SECONDS) ?: error("Read-only service bind timeout")
            binder.linkToDeath({ exit.signal() },0)
            linked = true
            val service = IRecorder.Stub.asInterface(binder)
            val epoch = service.epoch()
            check(boot() == initial && ShizukuAccess.refresh() == access) { "Route changed before probe" }
            evidence = service.inspectCapabilities(epoch)
        } finally {
            if (bound) runCatching { Shizuku.unbindUserService(args,connection,true) }
            check(!linked || exit.awaitExit()) { "Probe service exit unconfirmed. Journal retained." }
            check(marker.retire(true)) { "Read-only journal release failed" }
        }
        check(boot() == initial && ShizukuAccess.refresh() == access) { "Stale probe. Boot or Shizuku changed." }
        return "$evidence\nBoot $initial stable, journal clear, Binder exited. No recording requested."
    }

    // This fixture uses the real claim and intentionally loses the in-memory invocation state.
    fun interruptBeforeBindingForQualification() {
        check(context.memoryQualificationEnabled()) { "Debug build required" }
        val boot = currentBoot()
        check(directory.isDirectory || directory.mkdir()) { "Recorder journal unavailable" }
        val id = UUID.randomUUID().toString()
        fence.claim(boot,"review-$id","application process death qualification before binding")
        runCatching {
            QualificationResults(context.noBackupFilesDir).save(QualificationResults.Test.PROCESS_DEATH,
                "Test claim confirmed on boot $boot for $id before service binding. App exit requested.")
        }
        android.util.Log.i("PerfettoLabRecovery","Test journal saved on boot $boot for $id. Closing FPS Meter before binding.")
        android.os.Process.killProcess(android.os.Process.myPid())
        error("Application process did not exit")
    }

    fun runLifecycle(strategy: LifecycleStrategy, scriptedCancel: Boolean, abortBeforeInvocation: Boolean = false): String {
        check(context.memoryQualificationEnabled()) { "Debug build required" }
        val access = ShizukuAccess.refresh()
        check(access.granted) { "Shizuku permission unavailable" }
        fun boot() = android.provider.Settings.Global.getInt(context.contentResolver,
            android.provider.Settings.Global.BOOT_COUNT, -1)
        val initial = boot()
        check(initial >= 0) { "Boot identity unavailable" }
        check(directory.isDirectory || directory.mkdir()) { "Recorder journal unavailable" }
        val attempt = UUID.randomUUID().toString()
        val digest = ConsumerPortRecording.digest(CaptureProfile.C_MINIMAL.config(attempt))
        val binding = if (abortBeforeInvocation) "$digest/$scriptedCancel/abort-before-invocation" else "$digest/$scriptedCancel"
        val marker = fence.claim(initial,"lifecycle-${strategy.wire}-$attempt",binding)


        val args = Shizuku.UserServiceArgs(ComponentName(context, RecorderService::class.java))
            .daemon(false).processNameSuffix("fpslifecycle")
        val ready = ArrayBlockingQueue<IBinder>(1)
        val exit = RecorderExit()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) { ready.offer(binder) }
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        var requested = false
        var linked = false
        var invoked = false
        var receipt: LifecycleQualification.ReceiptReview? = null
        var failureDetail: String? = null
        var exited = false
        var cleared = false
        var routeStable = false
        val continuity = linkedMapOf("claim created" to true)
        var stage = "Before binding"
        try {
            check(!cancelled) { "Cancelled before binding" }
            stage = "Shizuku recorder binding"
            requested = true
            Shizuku.bindUserService(args,connection)
            val binder = ready.poll(10,TimeUnit.SECONDS) ?: error("Lifecycle recorder bind timeout")
            continuity["service connected"] = true
            stage = "Binder death registration"
            binder.linkToDeath({ exit.signal() },0)
            linked = true
            continuity["death link"] = true
            val service = IRecorder.Stub.asInterface(binder)
            stage = "Service epoch request"
            val epoch = service.epoch()
            continuity["service epoch obtained"] = epoch.isNotBlank()
            check(epoch.isNotBlank()) { "Service epoch missing before recorder invocation" }
            stop = { service.cancel(epoch,attempt) }
            stage = "Recorder continuity"
            check(!cancelled) { "Cancelled before recorder invocation" }
            val sameAccess = ShizukuAccess.refresh()==access
            continuity["Shizuku unchanged"] = sameAccess
            check(sameAccess) { "Shizuku authorization or connection changed before recorder invocation" }
            marker.requireDispatchReady({ binder.isBinderAlive }, exit::observed) { check, passed ->
                continuity[check] = passed
            }
            if (abortBeforeInvocation) {
                stage = "Pre-dispatch test shutdown"
                // Close only this dedicated review UserService. This branch cannot call lifecycle.
                try {
                    service.destroy()
                } catch (_: DeadObjectException) {
                    // The process can exit before the destroy reply. Require the death callback.
                }
                val observed = exit.awaitExit()
                continuity["test service exit observed"] = observed
                check(observed) { "Test service exit unconfirmed before recorder invocation" }
                marker.requireDispatchReady({ binder.isBinderAlive }, exit::observed) { check, passed ->
                    continuity["after test shutdown $check"] = passed
                }
                error("Test interlock withheld lifecycle invocation after service shutdown")
            }
            check(!cancelled) { "Cancelled before recorder invocation" }
            val cutoff = SystemClock.elapsedRealtime()+4000
            stage = "Lifecycle invocation"
            invoked = true
            val result = service.lifecycle(epoch,attempt,cutoff,strategy.wire,scriptedCancel)
            stage = "Lifecycle reply inspection"
            val aliveAfterReply = binder.isBinderAlive
            val deathAtReply = exit.observed()
            continuity["reply Binder alive"] = aliveAfterReply
            continuity["reply Binder death absent"] = !deathAtReply
            val fields = listOf("attempt","epoch","strategy","scripted","preDispatch","configuration",
                "failure","phases","observer","peerStable")
                .filter { result.containsKey(it) }.associateWith { result.get(it) }
            val request = LifecycleQualification.Request(attempt,epoch,strategy,scriptedCancel,digest)
            receipt = request.review(fields,aliveAfterReply,deathAtReply)
        } catch (failure: Exception) {
            failureDetail = "$stage. ${failure.message ?: failure.javaClass.simpleName}"
        } finally {
            stop = null
            val orderly = !requested || exit.continuous(linked)
            val unbound = !requested || runCatching { Shizuku.unbindUserService(args,connection,true) }.isSuccess
            exited = if (linked) exit.awaitExit() else !requested
            continuity["binder exited"] = exited
            if (requested) continuity["unbind"] = unbound
            try {
                if (invoked) {
                    continuity["Binder death absent before unbind"] = orderly
                    val sameBoot = boot() == initial
                    continuity["cleanup boot"] = sameBoot
                    val sameAccess = ShizukuAccess.refresh() == access
                    continuity["cleanup Shizuku unchanged"] = sameAccess
                    val sameClaim = marker.matches()
                    continuity["cleanup journal claim"] = sameClaim
                    routeStable = orderly && unbound && sameBoot && sameAccess && sameClaim
                }
                val safe = LifecycleQualification.mayRetire(invoked,unbound,exited) {
                    val record = receipt?.accepted
                    record != null && LifecycleQualification.canClear(strategy,record.phases,
                        record.preDispatch,record.peerStable,routeStable,exited)
                }
                cleared = marker.retire(safe)
                if (!cleared && !invoked) {
                    val cleanupFailure = when {
                        !exited -> "Recorder service exit unconfirmed"
                        !unbound -> "Recorder service unbind failed"
                        else -> "Journal retirement refused"
                    }
                    failureDetail = listOfNotNull(failureDetail,cleanupFailure).joinToString("\n")
                }
            } catch (failure: Exception) {
                val cleanupFailure = failure.message ?: "Recorder journal cleanup failed"
                failureDetail = listOfNotNull(failureDetail,cleanupFailure).joinToString("\n")
            }
        }
        val record = receipt?.accepted
        val phases = record?.phases
        return buildString {
            if (abortBeforeInvocation) append("Pre-dispatch abort test")
            else append(strategy.label).append(if (scriptedCancel) " / scripted cancellation" else " / natural terminal")
            append("\nAttempt $attempt / Boot $initial / Binder exited $exited")
            append(if (invoked) "\nLifecycle invocation attempted" else "\nLifecycle invocation withheld before dispatch")
            append("\nContinuity ").append(continuity.entries.joinToString(", ") { (check, passed) ->
                "$check ${if (passed) "pass" else "fail"}"
            })
            record?.configuration?.let { append("\nConfiguration ").append(it) }
            if (phases?.size==40) append("\n").append(LifecycleQualification.describe(phases))
            if (record != null && strategy != LifecycleStrategy.CONTROL) {
                val combined = LifecycleQualification.corroboratedLegacy(strategy, scriptedCancel, phases,
                    record.peerStable, routeStable, exited)
                append("\nStatistics and counters corroborated for review: $combined. No release authorization.")
                if (strategy == LifecycleStrategy.CONNECTION)
                {
                    val other = record.observer
                    append("\n").append(LifecycleQualification.describeObserver(combined, other))
                    append("\nReview evidence: ").append(LifecycleQualification.reviewEndpoints(
                        strategy, scriptedCancel, phases, other, record.peerStable,
                        routeStable, exited))
                }
            }
            record?.failure?.let { append("\n").append(it) }
            receipt?.takeIf { it.accepted == null }?.let {
                append("\n").append(it.rejectionDetail())
                append("\nReview evidence INCONCLUSIVE")
            }
            failureDetail?.let { append("\n").append(it) }
            append("\nJournal ").append(if (cleared) "clear" else "retained. A verified later boot is required")
            append(". No recording published.")
        }
    }

    fun acquire(seconds: Int, target: String, policy: MemoryConfiguration, selection: CaptureSelection, replaceLast: Boolean, route: CaptureRoute = CaptureRoute.EXACT, status: (String) -> Unit): CaptureIdentity? {
        var trial = route != CaptureRoute.EXACT && route != CaptureRoute.AUTO
        val interrupt = route == CaptureRoute.B2_INTERRUPT
        var manual = false
        val inCall = java.util.concurrent.atomic.AtomicBoolean(false)
        val scripted = route == CaptureRoute.B2_CANCEL
        if (trial) require(context.memoryQualificationEnabled() && seconds == 5 &&
            policy == MemoryConfiguration.C && selection == CaptureSelection.LIGHT) {
            "B2 retention qualification requires debug, C, Light and 5 seconds"
        }
        val previous = if (scripted || interrupt) null else replaceable(directory,replaceLast)
        val started = SystemClock.elapsedRealtime()
        var bindingAt = started
        val experimental = policy == MemoryConfiguration.D
        check(!experimental || context.memoryQualificationEnabled()) { "Configuration D requires a debug APK" }
        val profile = CaptureProfile.select(seconds,experimental,context.memoryQualificationEnabled())
        val expanded = selection == CaptureSelection.DIAGNOSTIC
        val capacity = SchedulingCaptureConfig.capacity(seconds,expanded)
        check(capacity <= ProcessingSafety.traceLimit(true,context.memoryQualificationEnabled())) {
            "Requested diagnostic capacity exceeds this build's processing envelope"
        }
        status("Checking Shizuku and advertised sources")
        val inventory = PerfettoDiscovery.inspect()
        check(inventory.shellUid == 2000 && inventory.route == ExecutionRoute.SHIZUKU &&
            inventory.sources.containsAll(setOf("linux.ftrace","linux.process_stats"))) { inventory.explanation }
        check((directory.isDirectory || directory.mkdir()) && directory.usableSpace >= (32L shl 20) + capacity) {
            "Recording requires the file capacity plus 32 MiB free. Processing checks snapshot space separately."
        }
        val id = UUID.randomUUID().toString()
        val mask = selection.resolve(inventory.sources)
        val digest = perfettolab.Json.sha256(SchedulingCaptureConfig.configured(UUID.fromString(id),seconds,mask))
        val args = Shizuku.UserServiceArgs(ComponentName(context, RecorderService::class.java))
            .daemon(false).processNameSuffix("fpscapture")
        val ready = ArrayBlockingQueue<IBinder>(1)
        val exit = RecorderExit()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) { ready.offer(binder) }
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        val temp = File(directory,"incoming.tmp")
        val initial = currentBoot()
        val binding = "$digest/$target/$policy/$route"
        var marker = fence.claim(initial,id,binding)
        var rejection = ""
        var observations = "No receipt returned. Artifact unverified."
        var checkpoint = "strategy selection"
        var selected = route.name
        var cleanup = ""
        var protection = if (profile.requiresPressure()) RecordingResources.PSI else RecordingResources.SHORT
        var preparing = false
        fun rememberTrial(message: String) {
            if (!trial) return
            val test = if (scripted || manual) QualificationResults.Test.CANCELLED else QualificationResults.Test.RETAINED
            runCatching {
                QualificationResults(context.noBackupFilesDir).save(test,
                    "$route $selected $id, boot $initial, configuration $digest\n" +
                    "$seconds s, mask $mask, capacity $capacity, protection $protection, checkpoint $checkpoint\n$message\n$cleanup\n$observations")
            }.onFailure { outcome += " Qualification history write failed." }
        }
        var returnedAlive = false
        var complete = false
        var safe = true
        var dispatched = false
        var bound = false
        val connectedAt: Long
        val qualifiedAt: Long
        lateinit var evidence: Bundle
        var captured: CaptureIdentity? = null
        try {
            check(!cancelled) { "Recording cancelled" }
            bindingAt = SystemClock.elapsedRealtime()
            status("Binding recorder shell service")
            Shizuku.bindUserService(args,connection)
            bound = true
            val binder = ready.poll(10,TimeUnit.SECONDS) ?: error("Shell service connection timed out")
            binder.linkToDeath({ exit.signal() },0)
            val service = IRecorder.Stub.asInterface(binder)
            val epoch = service.epoch()
            connectedAt = SystemClock.elapsedRealtime()
            status("Checking recorder peer and session visibility for $route")
            val proof = service.qualify(epoch)
            qualifiedAt = SystemClock.elapsedRealtime()
            if (route == CaptureRoute.AUTO) {
                trial = proof == ExperimentGQualification.B2
                if (trial) check(context.memoryQualificationEnabled() && policy == MemoryConfiguration.C &&
                    seconds in setOf(5,30,60)) { "Restricted service. B2 trial requires debug C." }
            }
            val required = if (trial) ExperimentGQualification.B2 else "Exact-session visibility confirmed"
            check(proof == required) { "Selected $route unavailable. $proof" }
            val access = ShizukuAccess.refresh()
            check(access.granted && access.generation == inventory.generation) { "Shizuku access changed" }
            selected = if (trial) RetainedB2.STRATEGY else "exact-v1"
            if (profile.requiresPressure() && policy == MemoryConfiguration.C && context.memoryQualificationEnabled()) {
                preparing = true
                checkpoint = "sustained input check"
                status("Checking sustained resource window before invocation")
                stop = { service.cancel(epoch,id) }
                val sample = service.prepareResources(epoch,id,seconds,mask)
                check(sample == RecordingResources.PSI || sample == RecordingResources.VM) {
                    "B2_SUSTAINED_INPUT / $selected ${sample?.take(450)}. Recording invocation withheld."
                }
                protection = sample
                check(access == ShizukuAccess.refresh()) { "Shizuku changed during sustained input check" }
                if (trial && seconds==60) {
                    checkpoint = "minute qualification"
                    val prior=previous?.let { perfettolab.Json.parse(receiptFile.readBytes()) as? Map<*,*> }
                    check(prior!=null && RetainedB2.minuteEligible(prior,initial,target,mask,protection,capacity)) {
                        "B2_MINUTE requires a verified same-boot 30 s recording with matching target, sources, protection and output headroom"
                    }
                }
                check(directory.usableSpace >= (32L shl 20) + capacity) { "Storage changed before invocation" }
            }
            marker = marker.bindStrategy(id,"$binding/$selected/$protection")
            val callback = if (trial) Messenger(Handler(Looper.getMainLooper()) { message ->
                val data = message.data
                if (inCall.get() && !cancelled && message.sendingUid == 2000 &&
                    data.getString("attempt")==id && data.getString("epoch")==epoch &&
                    data.getString("digest")==digest && SystemClock.elapsedRealtime()-data.getLong("time") in 0L..500L &&
                    exit.continuous(binder.isBinderAlive)) {
                    if (interrupt) {
                        runCatching {
                            check(marker.matches() && ShizukuAccess.refresh() == access)
                            QualificationResults(context.noBackupFilesDir).save(QualificationResults.Test.ACTIVE_EXIT,
                                "Active B2 exit requested. Boot $initial, attempt $id, configuration $digest. " +
                                "Named and aggregate starts, owner 1/1, matching positive statistics. Original claim retained.")
                            if (inCall.get() && !cancelled && exit.continuous(binder.isBinderAlive) &&
                                SystemClock.elapsedRealtime()-data.getLong("time") in 0L..500L)
                                android.os.Process.killProcess(android.os.Process.myPid())
                        }
                    } else status("B2 active. Named starts and owner statistics confirmed. $seconds s, $id")
                }
                true
            }) else null
            stop = { service.cancel(epoch,id) }
            check(!cancelled) { "Recording cancelled" }
            status("$selected $protection requesting $seconds s ${SchedulingCaptureConfig.describe(mask)} via Shizuku. Waiting for session and release evidence.")
            marker.requireDispatchReady({ binder.isBinderAlive }, exit::observed)
            safe = false
            checkpoint = "Binder recording invocation"
            dispatched = true
            inCall.set(true)
            val response = try {
                if (trial) service.qualifyRetention(epoch,id,digest,SystemClock.elapsedRealtime()+4000,
                    scripted,seconds,mask,callback)
                else service.record(epoch,id,digest,seconds,SystemClock.elapsedRealtime()+4000,experimental,mask)
            } finally { inCall.set(false) }
            response.use { reply ->
                val b = reply.evidence
                evidence = b
                returnedAlive = exit.continuous(binder.isBinderAlive)
                val size = b.getLong("bytes")
                if (trial) observations = RetainedB2.inspect(b.keySet().associateWith { b.get(it) },
                    reply.describeContents()!=0,mask)
                if (protection==RecordingResources.VM && b.getInt("stop",-1)==0)
                    check(b.getInt("guard_end",-1)==0) { "B2_RESOURCE_END unavailable or interrupted" }
                check(b.getString("protection")==protection) { "B2_RESOURCE_BINDING wrong protection receipt" }
                if (trial) {
                    checkpoint = "receipt validation"
                    val fields = b.keySet().associateWith { b.get(it) }
                    val request = LifecycleQualification.Request(id,epoch,LifecycleStrategy.CONNECTION,scripted,digest)
                    check(!interrupt) { "Active exit unconfirmed. Fault test cannot retire or publish." }
                    manual = !scripted && cancelled && b.getInt("stop",-1)==1
                    RetainedB2.verifyResponse(fields,request,
                        binder.isBinderAlive,exit.observed(),seconds,mask,manual)
                    checkpoint = "receipt accepted, descriptor verification"
                    check(reply.describeContents() == if (scripted || manual) 0 else Parcelable.CONTENTS_FILE_DESCRIPTOR) {
                        "Unexpected B2 descriptor disposition"
                    }
                    if (scripted || manual) return@use
                    b.putString("boot",initial.toString())
                } else {
                    check(b.getString("ownership") == "exact-v1" && b.get("scripted") == false)
                    RecordingEvidence.check(id,epoch,digest,b.getString("attempt"),b.getString("epoch"),b.getString("digest"),
                        b.getInt("version"),b.get("ambiguous"),b.get("flags"),b.getString("phase"))
                    val flags = b.getInt("flags")
                    safe = RecorderProof.released(b.getString("phase"),flags,b.getBoolean("ambiguous")) &&
                        (b.getString("phase") == "PREFLIGHT" || b.getBoolean("peerStable"))
                    check(b.getInt("encoded_mask",-1) == mask || b.getString("phase") == "PREFLIGHT") {
                        "Recorder wire profile did not match selection"
                    }
                    check(!cancelled) { "Recording cancelled before handoff" }
                    check(protection != RecordingResources.VM || (b.getInt("stop",-1)==0 &&
                        b.getLong("capture_ms")>=seconds*1000L)) { "Guarded capture stopped. Previous trace preserved. "+b.getString("memory")?.substringBefore(" timeline") }
                    check(b.getLong("start_limit")==profile.startBytes() && b.getLong("stop_limit")==profile.stopBytes() &&
                        b.getInt("profile",-1)==profile.code) { "Recorder did not confirm selected memory policy" }
                    check(safe && !cancelled && b.getInt("duration_ms") == seconds*1000 &&
                        RecorderProof.retainable(flags,b.getInt("stop",-1),b.getLong("session"),b.getBoolean("peerStable"),
                            seconds,b.getLong("capture_ms"),size,b.getInt("errno",-1),expanded)) {
                        val why = b.getString("failure") ?: when {
                            b.getInt("stop") != 0 -> RecorderProof.reason(b.getInt("stop"))
                            !b.getBoolean("peerStable") -> "Recorder peer not verified"
                            size >= capacity -> "Recorder output full"
                            b.getLong("capture_ms") < seconds*1000L -> "Capture ended early, possible file limit"
                            else -> "Missing session or completion proof"
                        }
                        "${b.getString("stage")}: $why. Flags $flags, stop ${b.getInt("stop")}, errno ${b.getInt("errno")}, ${b.getLong("capture_ms")} ms, $size/$capacity bytes. ${b.getString("memory")?.substringBefore(" timeline")}"
                    }
                }
                val hash = checkNotNull(reply.takeArtifact()) { "Sealed trace descriptor missing" }.use { descriptor ->
                    // WP1 memfd is pre-sized. Only the sealed writer position is trace data.
                    RecorderProof.validateSink(seconds,descriptor.statSize,size,expanded)
                    check(directory.usableSpace >= size+(32L shl 20)) { "Insufficient space for sealed trace transfer" }
                    checkpoint = "descriptor verified, artifact copy"
                    status("Copying $size sealed bytes from $capacity-byte sink")
                    temp.outputStream().use { out ->
                        TraceInput.copyDigest(size,out) { offset,buffer,count ->
                            check(!cancelled) { "Recording cancelled" }
                            Os.pread(descriptor.fileDescriptor,buffer,0,count,offset)
                        }.also { out.fd.sync() }
                    }
                }
                captured = CaptureIdentity(id,size,hash)
                complete = true
            }
            // Only a completed use block establishes local descriptor cleanup.
            if (trial) safe = true
        } catch (failure: Exception) {
            rejection = failure.message?.takeIf { it.startsWith("B2_") || it.startsWith("Unexpected B2") }
                ?: "$checkpoint failed (${failure.javaClass.simpleName})"
            throw failure
        } finally {
            stop = null
            val orderly = !dispatched || exit.continuous(returnedAlive)
            val unbound = !bound || runCatching { Shizuku.unbindUserService(args,connection,true) }.isSuccess
            // Even a refused trial must close a bound UserService before retiring its claim.
            val exited = if (dispatched || ((trial || preparing) && bound)) exit.awaitExit() else true
            val access = ShizukuAccess.refresh()
            val accessVerified = (!dispatched && !trial && !preparing) || (access.granted && access.generation == inventory.generation)
            val claimVerified = (!trial && !preparing) || runCatching { marker.matches() }.getOrDefault(false)
            cleanup = "Invoked $dispatched, reply live $returnedAlive, orderly $orderly, unbind $unbound, exit $exited, access $accessVerified, boot and claim $claimVerified."
            if (!safe || !orderly || !unbound || !exited || !accessVerified || !claimVerified) {
                temp.delete()
                val detail = if (trial) " $route $selected, boot $initial, $cleanup $rejection. See saved qualification results." else ""
                rememberTrial("Release unconfirmed, journal retained.$detail")
                error("Recorder release unconfirmed for $id. Processing withheld.$detail")
            }
            if (!complete) {
                temp.delete()
                val retired = runCatching { marker.retire(true) }.getOrDefault(false)
                if (!dispatched || !retired) rememberTrial("$rejection. Journal retirement confirmed $retired. No publication.")
                check(retired) { "Recorder journal release failed" }
            }
        }
        if (scripted || manual) {
            val kind = if (manual) "manual" else "scripted"
            outcome = "B2 $kind cancellation confirmed, boot $initial, attempt $id. Flags 239, stop ${if (manual) 1 else 11}. Both endpoints agreed, Binder exited, journal retired. No trace published."
            rememberTrial(outcome)
            return null
        }
        val identity = checkNotNull(captured)
        checkpoint = "journal retirement"
        try {
            check(marker.retire(true) {
                checkpoint = "journal retired, staged integrity check"
                try {
                    check(!cancelled) { "Recording cancelled" }
                    status("Saving verified recording and release receipt")
                    if (trial) RetainedB2.verifyStaged(temp,identity) { cancelled }
                    checkpoint = "journal retired, receipt and publication"
                    commit(evidence,identity,seconds,capacity,started,bindingAt,connectedAt,qualifiedAt,
                        target,policy,selection,mask,previous,replaceLast,temp)
                } finally {
                    temp.delete()
                    File(directory,"receipt.tmp").delete()
                }
            }) { "Recorder journal changed. Publication withheld." }
        } catch (failure: Exception) {
            rememberTrial("$checkpoint failed (${failure.javaClass.simpleName}). Publication unconfirmed.")
            throw failure
        }
        checkpoint = "journal retired, publication complete"
        rememberTrial("$outcome Binder exited. ${identity.bytes} bytes, SHA-256 ${identity.sha256}")
        return identity
    }

    private fun commit(evidence: Bundle, identity: CaptureIdentity, seconds: Int, capacity: Int,
                       started: Long, bindingAt: Long, connectedAt: Long, qualifiedAt: Long,
                       target: String, policy: MemoryConfiguration, selection: CaptureSelection,
                       mask: Int, previous: CaptureIdentity?, replaceLast: Boolean, temp: File) {
        val nativeStart = evidence.getLong("ready_at")
        val elapsed = evidence.getLong("capture_ms")
        val stopCode = evidence.getInt("stop")
        val receipt = linkedMapOf<String,Any>("sha256" to identity.sha256, "requestedSeconds" to seconds.toString(),
            "wire_revision" to "2",
            "termination" to RecorderProof.endReason(stopCode,elapsed,seconds*1000L,identity.bytes,capacity.toLong()),
            "incomplete" to (stopCode != 0 || elapsed < seconds*1000L),
            "bind_ms" to (connectedAt-bindingAt).toString(),
            "qualify_ms" to (qualifiedAt-connectedAt).toString(), "admit_ms" to (nativeStart-qualifiedAt).toString(),
            "prepare_ms" to (bindingAt-started).toString(), "init_ms" to (nativeStart-bindingAt).toString(),
            "release_ms" to (SystemClock.elapsedRealtime()-nativeStart-elapsed).coerceAtLeast(0L).toString(),
            "target" to target, "configuration" to policy.name, "capacity" to capacity.toString(),
            "binderExit" to true, "route" to "shizuku-shell-2000")
        receipt["protection"] = requireNotNull(evidence.getString("protection"))
        receipt["ownership"] = requireNotNull(evidence.getString("ownership"))
        if (receipt["ownership"] == RetainedB2.STRATEGY) {
            receipt["owner_rows"] = requireNotNull(evidence.getLongArray("phases")).joinToString(",")
            receipt["observer_rows"] = requireNotNull(evidence.getLongArray("observer")).joinToString(",")
            receipt["peerStable"] = evidence.getBoolean("peerStable")
            receipt["journal_retired"] = true
            receipt["boot"] = requireNotNull(evidence.getString("boot"))
        } else receipt["session"] = evidence.getLong("session").toString()
        for (key in listOf("attempt","epoch","digest","peer","flags","stop","errno","min_available","bytes","duration_ms","capture_ms","memory","start_limit","stop_limit","start_available_bytes"))
            receipt[key] = requireNotNull(evidence.get(key)) { "Recorder receipt missing $key" }.toString()
        receipt.putAll(selection.receipt(mask))
        val encoded = perfettolab.Json.canonical(receipt)
        check(encoded.size in 1..16384) { "Capture receipt exceeds metadata limit" }
        EvidencePublication.verifyRecorder(receipt,identity)
        val pending = File(directory,"receipt.tmp")
        pending.outputStream().use { it.write(encoded); it.fd.sync() }
        // Commit the selector last so an interrupted write leaves the previous trace usable.
        check(previous == replaceable(directory,replaceLast)) {
            "Saved recording changed. Replacement refused."
        }
        check(!cancelled) { "Cancelled before capture commit" }
        Os.rename(temp.path,file(identity).path)
        try {
            syncDirectory()
            Os.rename(pending.path,receiptFile.path)
        } catch (e: Exception) {
            file(identity).delete()
            throw e
        }
        syncDirectory()
        if (replaceLast && previous != null && previous != identity && !file(previous).delete()) {
            describe(receipt)
            outcome += " Prior recording file cleanup failed for ${previous.attempt}."
            return
        }
        describe(receipt)
    }
}
