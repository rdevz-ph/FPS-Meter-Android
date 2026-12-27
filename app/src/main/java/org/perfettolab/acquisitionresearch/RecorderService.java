package org.perfettolab.acquisitionresearch;

import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import java.util.UUID;

/** Single-use Shizuku service. Keep the WP1 namespace for JNI symbol resolution. */
public final class RecorderService extends IRecorder.Stub {
    private final String epoch = UUID.randomUUID().toString();
    private final int caller;
    private final boolean debug;
    private final ConsumerPortRecording recorder = new ConsumerPortRecording();
    private final ExperimentGQualification qualification = new ExperimentGQualification();

    public RecorderService(Context context) throws Exception {
        android.content.pm.ApplicationInfo app = context.getPackageManager().getApplicationInfo("com.rdevzph.fpsmeter", 0);
        caller = app.uid;
        debug = (app.flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        if (caller < 10000 || Process.myUid() != 2000) throw new SecurityException("Shell required");
        try {
            org.perfettolab.foundation.DiagnosticRuntime.requireCompatible();
            System.loadLibrary("owner");
        } catch (LinkageError error) {
            throw new IllegalStateException("Recorder unavailable in the shell process", error);
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> System.exit(0), 120000);
    }

    private void verify(String expected) {
        if (Binder.getCallingUid() != caller || !epoch.equals(expected))
            throw new SecurityException("Wrong caller or obsolete binding");
    }

    public String inspectCapabilities(String expected) {
        verify(expected);
        if (!debug) throw new SecurityException("Qualification build required");
        return qualification.inspectCapabilities()+"\nSustained sample "+RecordingResources.inspect();
    }
    public String sustainedCapability(String expected) {
        verify(expected);
        if (!debug) throw new SecurityException("Qualification build required");
        return RecordingResources.discover();
    }
    public String prepareResources(String expected,String attempt,int seconds,int mask) {
        verify(expected);
        if(!debug)throw new SecurityException("Qualification build required");
        return recorder.prepareResources(attempt,seconds,mask);
    }
    public String epoch() { verify(epoch); return epoch; }
    public String qualify(String expected) { verify(expected); return qualification.observe(epoch); }
    public void cancel(String expected, String id) { verify(expected); recorder.cancel(id); }
    public ConsumerCaptureResult record(String expected, String id, String digest, int seconds, long deadline, boolean experimental, int sourceMask) {
        verify(expected);
        if (seconds != 5 && seconds != 30 && !(debug && seconds == 60)) throw new IllegalArgumentException("Unsupported capture duration");
        try {
            return recorder.run(id, epoch, digest, deadline,
                CaptureProfile.select(seconds,experimental,debug), qualification, sourceMask, false, false, null);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    public ConsumerCaptureResult qualifyRetention(String expected,String id,String digest,long deadline,boolean scripted,int seconds,int mask,android.os.Messenger callback) {
        verify(expected);
        if (!debug) throw new SecurityException("Qualification build required");
        try {
            if ((seconds!=5 && seconds!=30 && seconds!=60) || (scripted && (seconds!=5 || mask!=0)))
                throw new IllegalArgumentException("Unqualified B2 profile");
            return recorder.run(id,epoch,digest,deadline,CaptureProfile.select(seconds,false,debug),
                qualification,mask,true,scripted,callback);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    public android.os.Bundle lifecycle(String expected, String id, long cutoff, int strategy, boolean scriptedCancel) {
        verify(expected);
        if (!debug) throw new SecurityException("Lifecycle qualification requires a debuggable build");
        try {
            return recorder.lifecycle(id,epoch,cutoff,strategy,scriptedCancel);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    public void destroy() {
        if (Binder.getCallingUid() != 2000) verify(epoch);
        System.exit(0);
    }
}
