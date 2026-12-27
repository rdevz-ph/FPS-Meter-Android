package org.perfettolab.acquisitionresearch;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Fixed research profiles. The Binder caller cannot supply a trace config or output path. */
final class ConsumerPortRecording {
    static final int OP = 30;
    static final int COMPLETE = 127;

    private static final long STALE_SAMPLE_MS = GameplayPressure.STALE_MS;
    private static final long MONITOR_PERIOD_MS = 200;

    // Codes 2/3 stop an active attempt. Code 5 withholds EnableTracing.
    static int memoryStop(long bytes,long ageMillis,boolean beforeEnable) {
        return memoryStop(bytes,ageMillis,beforeEnable,CaptureProfile.C_MINIMAL);
    }

    static int memoryStop(long bytes,long ageMillis,boolean beforeEnable,CaptureProfile profile) {
        if(bytes<0 || ageMillis<0 || ageMillis>=STALE_SAMPLE_MS)return 3;
        if(bytes<=profile.stopBytes())return 2;
        return beforeEnable && bytes<profile.startBytes() ? 5 : 0;
    }

    private static native long[] runNative(int pid,int uid,byte[] bytes,String name,long cutoff,int durationMs,int capacity,Monitor monitor);
    private static native long[] lifecycleWithSink(int pid, int uid, byte[] bytes, String name,
                                                long cutoff, int strategy, boolean scriptedCancel, Monitor monitor, boolean retain, int duration, int capacity, int mask);
    private String active, cancelled;
    private boolean attempted;
    private final long created = SystemClock.elapsedRealtime();

    static String digest(byte[] bytes) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static String hex(byte[] bytes) {
        StringBuilder result=new StringBuilder();
        for(byte b:bytes)result.append(String.format(java.util.Locale.ROOT,"%02x",b & 255));
        return result.toString();
    }

    synchronized void cancel(String id) {
        if (!UUID.fromString(id).toString().equals(id)) return;
        if (!attempted || id.equals(active)) cancelled=id;
    }

    private synchronized boolean cancelled(String id) { return id.equals(cancelled); }

    // This RPC has no native dispatch. The privately bound service owns at most one live monitor.
    private Monitor prepared;
    private boolean preparationStarted;
    private int preparedMask;
    String prepareResources(String id,int seconds,int mask) {
        synchronized(this) {
            if(attempted || preparationStarted)throw new IllegalStateException("Recorder busy");
            preparationStarted=true;
        }
        RecordingResources alternative=new RecordingResources(id,seconds,mask);
        String choice=RecordingResources.discover();
        if(!RecordingResources.PSI.equals(choice) && !RecordingResources.VM.equals(choice))return choice;
        Monitor candidate=new Monitor(id,CaptureProfile.select(seconds,false,true));
        if(RecordingResources.VM.equals(choice))candidate.vm=alternative;
        boolean transferred=false;
        try {
            candidate.sample();
            candidate.start();
            int status=candidate.awaitPressureWindow(SystemClock.elapsedRealtime()+3000);
            if(status!=0)return choice+" refused "+status+" "+candidate.summary().split(" timeline")[0];
            synchronized(this) {
                if(attempted || cancelled(id))return "CANCELLED";
                prepared=candidate;
                preparedMask=mask;
                transferred=true;
            }
            return choice;
        } catch(InterruptedException interrupted){
            Thread.currentThread().interrupt();
            return "INTERRUPTED";
        } finally {if(!transferred)candidate.close();}
    }

    ConsumerCaptureResult run(String id,String epoch,String expectedDigest,long cutoff,CaptureProfile profile,ExperimentGQualification qualification, int sourceMask, boolean trial, boolean scripted, android.os.Messenger callback) throws Exception {
        synchronized(this) {
            if(attempted) throw new IllegalStateException("One Experiment C dispatch per UserService epoch");
            attempted=true;
            active=id;
        }
        Bundle report=new Bundle();
        report.putString("attempt",id);
        report.putString("epoch",epoch);
        report.putString("digest",expectedDigest);
        report.putString("ownership",trial?"b2-retained-v1":"exact-v1");
        report.putBoolean("scripted",scripted);
        if (trial) {
            report.putInt("strategy",1);
            report.putBoolean("preDispatch",true);
        }
        report.putInt("duration_ms",profile.durationMs);
        report.putInt("profile",profile.code);
        report.putLong("start_limit",profile.startBytes());
        report.putLong("stop_limit",profile.stopBytes());
        report.putInt("version",RecordingEvidence.VERSION);
        report.putBoolean("ambiguous",false);
        report.putInt("flags",0);
        report.putString("phase","PREFLIGHT");
        report.putString("stage","Configuration");
        Monitor monitor;
        synchronized(this){
            if(prepared!=null && (!prepared.id.equals(id) || prepared.profile!=profile || preparedMask!=sourceMask)){
                prepared.close();
                throw new IllegalStateException("Resource binding mismatch");
            }
            if(prepared==null && (preparationStarted || (trial && profile.requiresPressure())))
                throw new IllegalStateException("Resource admission missing");
            monitor=prepared!=null?prepared:new Monitor(id,profile);
        }
        report.putString("protection",monitor.vm!=null?RecordingResources.VM:
            profile.requiresPressure()?RecordingResources.PSI:RecordingResources.SHORT);
        if (trial) {
            monitor.callback=callback;
            monitor.digest=expectedDigest;
            monitor.epoch=epoch;
        }
        ParcelFileDescriptor artifact=null;
        ConsumerCaptureResult response=null;
        long start=SystemClock.elapsedRealtime();
        try {
            byte[] bytes=profile.config(id,sourceMask);
            if (!digest(bytes).equals(expectedDigest)) throw new IOException("Exact wire configuration mismatch");
            if (trial) report.putString("configuration",digest(bytes));
            report.putInt("encoded_mask",sourceMask);
            report.putString("stage","Service lifetime and dispatch window");
            if (start-created>=profile.serviceAgeMillis() || cutoff<=start || cutoff>start+4200)
                throw new IOException("Service expiry reserve or dispatch deadline unavailable");
            report.putString("stage","Execution context and traced identity");
            // Collect the full trend window concurrently with the last peer recheck.
            if (profile.requiresPressure() && prepared==null) {
                monitor.sample();
                monitor.start();
            }
            ConsumerPortQualification.verifyShell(cutoff);
            ConsumerPortQualification.Peer peer=ConsumerPortQualification.discover(cutoff);
            qualification.require(profile,peer,trial);
            monitor.expected=peer;
            report.putString("peer",peer.toString());
            report.putString("stage","Capture resource eligibility");
            if (!profile.requiresPressure()) monitor.sample();
            int eligibility;
            if(profile.requiresPressure()){
                eligibility=monitor.awaitPressureWindow(cutoff-1000);
            } else eligibility=monitor.beforeEnableCode();
            report.putLong("start_available_bytes",monitor.available);
            if(eligibility==1)throw new IOException("Cancelled before EnableTracing");
            if(eligibility==3)throw new IOException("Start resource observation unavailable, stale or invalid");
            if(eligibility==GameplayPressure.WAIT_FOR_WINDOW)
                throw new IOException("No eligible rolling pressure and memory-trend window before the dispatch deadline");
            if(eligibility==GameplayPressure.FULL_STALL)
                throw new IOException("Sustained full memory pressure before EnableTracing");
            if(eligibility==GameplayPressure.FAST_MEMORY_DECLINE)
                throw new IOException("MemAvailable fell rapidly near the protected floor before EnableTracing");
            if(eligibility==GameplayPressure.PROJECTED_RESERVE_LOSS)
                throw new IOException("Memory trend threatens termination reserve before EnableTracing");
            if(eligibility==GameplayPressure.SUSTAINED_PRESSURE_NEAR_FLOOR)
                throw new IOException("Sustained severe pressure with limited memory reserve before EnableTracing");
            if(eligibility==RecordingResources.RECLAIM)throw new IOException("Direct reclaim, allocation stall or OOM activity");
            if(eligibility==2)throw new IOException("Available memory reached recorder floor "+profile.stopBytes()+" bytes");
            if(eligibility==5)
                throw new IOException("Start MemAvailable below "+profile.startBytes()+" bytes during eligibility (minimum "+
                    monitor.minimumObserved()+" bytes)");
            if(eligibility!=0)throw new IOException("Unknown admission result");
            if (SystemClock.elapsedRealtime()>=cutoff-1000) throw new IOException("Dispatch window exhausted");
            report.putString("stage","Start monitor");
            if(!profile.requiresPressure())monitor.start();
            // An exception crossing this boundary cannot be taken as proof of no EnableTracing.
            report.putString("phase","NATIVE_IN_PROGRESS");
            report.putString("stage","Native ConsumerPort execution");
            report.putBoolean("ambiguous",true);
            report.putLong("ready_at", SystemClock.elapsedRealtime());
            if (trial) {
                report.putBoolean("preDispatch",false);
                long[] rows=lifecycleWithSink(peer.pid,peer.uid,bytes,id,cutoff,1,scripted,monitor,true,
                    profile.durationMs,com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.INSTANCE.capacity(
                        profile.durationMs/1000,sourceMask!=0),sourceMask);
                if (rows==null || rows.length!=61) throw new IOException("B2 receipt unavailable");
                if (rows[54]>=0) artifact=ParcelFileDescriptor.adoptFd(Math.toIntExact(rows[54]));
                report.putLongArray("phases",java.util.Arrays.copyOf(rows,40));
                report.putLongArray("startupGeometry",java.util.Arrays.copyOfRange(rows,55,61));
                report.putLongArray("observer",java.util.Arrays.copyOfRange(rows,40,54));
                report.putInt("flags",Math.toIntExact(rows[0]));
                report.putBoolean("ambiguous",(rows[0]&1)!=0);
                report.putString("phase","NATIVE_RETURNED");
                report.putInt("errno",Math.toIntExact(rows[2]));
                report.putInt("stop",Math.toIntExact(rows[3]));
                report.putLong("capture_ms",rows[4]);
                report.putLong("bytes",rows[5]);
            } else {
                long[] result=runNative(peer.pid,peer.uid,bytes,id,cutoff,profile.durationMs,com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.INSTANCE.capacity(profile.durationMs / 1000,sourceMask != 0),monitor);
                if (result[3]>=0) artifact=ParcelFileDescriptor.adoptFd((int)result[3]);
                report.putInt("flags",(int)result[0]);
                report.putBoolean("ambiguous",(result[0]&1)!=0);
                report.putString("phase","NATIVE_RETURNED");
                report.putInt("errno",(int)result[1]);
                report.putInt("stop",(int)result[2]);
                report.putLong("bytes",result[4]);
                report.putLong("session",result[5]);
                report.putLong("capture_ms",result[6]);
            }
            report.putString("stage","Post-native traced verification");
            ConsumerPortQualification.Peer after=ConsumerPortQualification.inspectPid(peer.pid,SystemClock.elapsedRealtime()+350);
            report.putBoolean("peerStable",peer.uid==after.uid && peer.start==after.start);
            if(monitor.vm!=null && report.getInt("stop")==0){
                int finalStatus=monitor.stopCode();
                report.putInt("guard_end",finalStatus);
                if(finalStatus!=0)throw new IOException("Guard unavailable at handoff");
            }
            if (artifact!=null && report.getInt("flags")== (trial?235:COMPLETE) && report.getBoolean("peerStable")) {
                report.putString("stage","Sealed artifact returned");
                response=new ConsumerCaptureResult(report,artifact);
                artifact=null;
            }
        } catch(Exception e) {
            report.putString("failure",e.toString());
        } finally {
            monitor.close();
            report.putString("memory",monitor.summary());
            report.putLong("min_available",monitor.minimumObserved());
            report.putLong("elapsed",SystemClock.elapsedRealtime()-start);
            synchronized(this) {active=null;}
            if (artifact!=null) try{artifact.close();}catch(IOException ignored){}
        }
        return response==null?new ConsumerCaptureResult(report,null):response;
    }

    Bundle lifecycle(String id, String epoch, long cutoff, int strategy, boolean scriptedCancel) throws Exception {
        if (strategy<0 || strategy>2 || !UUID.fromString(id).toString().equals(id))
            throw new IllegalArgumentException("Invalid lifecycle selection");
        synchronized(this) {
            if(attempted) throw new IllegalStateException("One dispatch per UserService");
            attempted=true;
            active=id;
        }
        Bundle report=new Bundle();
        report.putString("attempt",id);
        report.putString("epoch",epoch);
        report.putInt("strategy",strategy);
        report.putBoolean("scripted",scriptedCancel);
        report.putBoolean("preDispatch",true);
        CaptureProfile profile=CaptureProfile.C_MINIMAL;
        Monitor monitor=new Monitor(id,profile);
        String stage="Lifecycle preflight";
        try {
            long now=SystemClock.elapsedRealtime();
            if (now-created>=profile.serviceAgeMillis() || cutoff<=now || cutoff>now+4200)
                throw new IOException("Invalid lifecycle dispatch window");
            ConsumerPortQualification.verifyShell(cutoff);
            ConsumerPortQualification.Peer peer=ConsumerPortQualification.discover(cutoff);
            monitor.expected=peer;
            monitor.sample();
            byte[] config=profile.config(id,0);
            report.putString("configuration",digest(config));
            monitor.start();
            report.putBoolean("preDispatch",false);
            stage="Native lifecycle";
            long[] result=lifecycleWithSink(peer.pid,peer.uid,config,id,cutoff,strategy,scriptedCancel,monitor,false,5000,8388608,0);
            if (result==null) throw new IOException("Lifecycle evidence unavailable");
            if (result.length!=(strategy==1?54:40))
                throw new IOException("Unexpected lifecycle evidence length " + result.length);
            report.putLongArray("phases",java.util.Arrays.copyOf(result,40));
            if(strategy==1) report.putLongArray("observer",java.util.Arrays.copyOfRange(result,40,54));
            stage="Post-native peer identity";
            ConsumerPortQualification.Peer after=ConsumerPortQualification.inspectPid(peer.pid,SystemClock.elapsedRealtime()+350);
            report.putBoolean("peerStable",after.uid==peer.uid && after.start==peer.start);
        } catch(Exception failure) {
            String detail=failure.getMessage();
            report.putString("failure",stage + ". " +
                (detail==null || detail.isEmpty()?failure.getClass().getSimpleName():detail));
        } finally {
            monitor.close();
            report.putLong("minAvailable",monitor.minimumObserved());
            synchronized(this) {active=null;}
        }
        return report;
    }

    final class Monitor {
        private final String id;
        private android.os.Messenger callback;
        private String digest, epoch;
        // Called synchronously by JNI only after named starts and checked active statistics.
        void onActive() {
            if (callback==null) return;
            android.os.Message message=android.os.Message.obtain();
            Bundle data=message.getData();
            data.putString("attempt",id);
            data.putString("epoch",epoch);
            data.putString("digest",digest);
            data.putLong("time",SystemClock.elapsedRealtime());
            try { callback.send(message); } catch (android.os.RemoteException ignored) {
                // The owner's durable fence handles an interrupted connection.
            }
        }
        private final ScheduledExecutorService ticker=Executors.newSingleThreadScheduledExecutor(r->{
            Thread t=new Thread(r,"experiment-c-memory");
            t.setDaemon(true);
            return t;
        });
        private volatile long available, last;
        private int samples;
        private ConsumerPortQualification.Peer expected;
        private final long createdAt=SystemClock.elapsedRealtime();
        private final StringBuilder timeline=new StringBuilder();
        private long lowest=Long.MAX_VALUE;
        private int trip;
        private boolean closed;
        private final CaptureProfile profile;
        private int failedSamples;
        private String sampleIssue="none";
        private long maxLatency;
        private final GameplayPressure pressure;
        private RecordingResources vm;
        Monitor(String id,CaptureProfile profile){
            this.id=id;this.profile=profile;
            pressure=profile.requiresPressure()?new GameplayPressure(profile.stopBytes(),profile.requiresPressure()):null;
        }

        synchronized long minimumObserved(){return samples==0?-1:lowest;}

        synchronized String summary() {
            return "sample_issue="+sampleIssue+" samples="+samples+" min_bytes="+(samples==0?"unavailable":lowest)+" monitor_stop="+trip+" failed_samples="+failedSamples+" max_latency_ms="+maxLatency+
                (vm!=null?" "+vm.summary():pressure==null?"":" "+pressure.summary())+
                (vm!=null?" timeline (ms:bytes) ":profile.requiresPressure()?" timeline (ms:bytes:full_psi_total_us) ":" timeline (ms:bytes) ")+timeline;
        }
        void sample() {
            long observed=SystemClock.elapsedRealtime();
            RecordingResources.Sample sample=vm==null?null:SyntheticResourceObservation.vmSample();
            String s=sample==null?SyntheticResourceObservation.sample(pressure!=null):"";
            long bytes=-1, full=-1;
            int pressureAt=s.indexOf(SyntheticResourceObservation.FULL_PRESSURE);
            if(sample!=null)bytes=sample.bytes;
            else if(s.startsWith("available_bytes=")) try{
                bytes=Long.parseLong(s.substring(16,pressureAt<0?s.length():pressureAt));
                if(pressureAt>=0)full=Long.parseLong(s.substring(pressureAt+SyntheticResourceObservation.FULL_PRESSURE.length()));
            }catch(NumberFormatException ignored){}
            synchronized(this) {
                if(closed)return;
                long latency=SystemClock.elapsedRealtime()-observed;
                maxLatency=Math.max(maxLatency,latency);
                int status=memoryStop(bytes,latency,false,profile);
                if(vm!=null && latency<STALE_SAMPLE_MS)status=vm.observe(observed,sample);
                else if(status!=3 && pressure!=null){
                    int pressureStatus=pressure.observe(observed,full,bytes);
                    if(status==0 || pressureStatus==3)status=pressureStatus;
                }
                if(status==3) {
                    if(failedSamples==0) sampleIssue=sample!=null && sample.error!=null?sample.error:bytes<0?SyntheticResourceObservation.sustainedStatus(s):
                        latency>=STALE_SAMPLE_MS?"STALE":"COUNTER_OR_WINDOW";
                    failedSamples++;if(trip==0)trip=3;notifyAll();return;}
                available=bytes;
                last=observed;
                samples++;
                lowest=Math.min(lowest,bytes);
                if(samples<=(profile.durationMs==30000?180:48)){
                    timeline.append(observed-createdAt).append(":").append(bytes);
                    if(pressure!=null && vm==null)timeline.append(":").append(full);
                    timeline.append(" ");
                }
                if(status!=0 && trip==0)trip=status;
                notifyAll();
            }
        }

        int awaitPressureWindow(long deadline)throws InterruptedException {
            for(;;){
                int code=memoryCode(true);
                if(code!=GameplayPressure.WAIT_FOR_WINDOW)return code;
                synchronized(this){
                    long now=SystemClock.elapsedRealtime();
                    if(trip!=0)return trip;
                    if(closed || last==0 || now-last>=STALE_SAMPLE_MS)return 3;
                    if(now>=deadline)return GameplayPressure.WAIT_FOR_WINDOW;
                    if(!(vm!=null?vm.ready():pressure.ready()))wait(Math.min(MONITOR_PERIOD_MS,deadline-now));
                }
            }
        }

        void start(){ticker.scheduleAtFixedRate(this::sample,MONITOR_PERIOD_MS,MONITOR_PERIOD_MS,TimeUnit.MILLISECONDS);}
        void close(){synchronized(this){closed=true;}ticker.shutdownNow();}
        boolean peerCurrent(long cutoff) {
            try {
                ConsumerPortQualification.Peer current=ConsumerPortQualification.inspectPid(expected.pid,cutoff);
                return current.uid==expected.uid && current.start==expected.start;
            } catch(IOException | RuntimeException denied){return false;}
        }
        // JNI polls this independently of UI and Binder observation deadlines.
        int beforeEnableCode(){
            int status=memoryCode(true);
            return status==GameplayPressure.WAIT_FOR_WINDOW?3:status;
        }
        int stopCode(){return memoryCode(false);}
        private int memoryCode(boolean beforeEnable) {
            if(cancelled(id))return 1;
            synchronized(this){
                if(trip!=0)return trip;
                int status=memoryStop(last==0?-1:available,SystemClock.elapsedRealtime()-last,beforeEnable,profile);
                if(status==2 || status==3)trip=status;
                if(status==0 && beforeEnable && pressure!=null){
                    if(lowest<(vm!=null?vm.admission:profile.startBytes()))return 5;
                    if(!(vm!=null?vm.ready():pressure.ready()))return GameplayPressure.WAIT_FOR_WINDOW;
                }
                return status;
            }
        }
    }
}
