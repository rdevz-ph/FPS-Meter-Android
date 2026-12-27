package org.perfettolab.acquisitionresearch;
import org.perfettolab.acquisitionresearch.ConsumerCaptureResult;
import android.os.Bundle;
import android.os.Messenger;
interface IRecorder {
    String inspectCapabilities(String epoch) = 3;
    String epoch() = 1;
    String qualify(String epoch) = 2;
    ConsumerCaptureResult record(String epoch, String attempt, String digest, int seconds, long deadline, boolean experimental, int sourceMask) = 6;
    void cancel(String epoch, String attempt) = 4;
    Bundle lifecycle(String epoch, String attempt, long deadline, int strategy, boolean scriptedCancel) = 7;
    ConsumerCaptureResult qualifyRetention(String epoch, String attempt, String digest, long deadline, boolean scripted, int seconds, int mask, in Messenger callback) = 9;
    String sustainedCapability(String epoch) = 10;
    String prepareResources(String epoch, String attempt, int seconds, int mask) = 11;
    void destroy() = 16777114;
}
