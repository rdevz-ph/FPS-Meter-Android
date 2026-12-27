package org.perfettolab.acquisitionresearch;

import com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig;
import java.util.UUID;

public enum CaptureProfile {
    C_MINIMAL(0, 5000), C_SUSTAINED(1, 30000), D_SHORT(2, 5000), D_SUSTAINED(3, 30000), C_MINUTE(4,60000), D_MINUTE(5,60000);
    final int code, durationMs;
    CaptureProfile(int code, int durationMs) {
        this.code = code;
        this.durationMs = durationMs;
    }
    boolean experimental() { return this == D_SHORT || this == D_SUSTAINED || this == D_MINUTE; }
    public static CaptureProfile select(int seconds, boolean experimental, boolean debug) {
        if (experimental && !debug) throw new SecurityException("D requires a debuggable installation");
        if (seconds == 5) return experimental ? D_SHORT : C_MINIMAL;
        if (seconds == 30) return experimental ? D_SUSTAINED : C_SUSTAINED;
        if (seconds == 60 && debug) return experimental ? D_MINUTE : C_MINUTE;
        throw new IllegalArgumentException("Unsupported recording duration");
    }
    byte[] config(String id) {
        return config(id,0);
    }
    byte[] config(String id,int sources) {
        return SchedulingCaptureConfig.INSTANCE.configured(UUID.fromString(id),durationMs/1000,sources);
    }
    long serviceAgeMillis() { return durationMs == 60000 ? 35000 : 75000; }
    boolean requiresPressure() { return durationMs >= 30000; }
    public long startBytes() { return (experimental() ? 256L : 512L) << 20; }
    public long stopBytes() { return (experimental() ? 128L : 384L) << 20; }
}
