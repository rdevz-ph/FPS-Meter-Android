package org.perfettolab.acquisitionresearch;

import android.os.Bundle;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.Parcelable;
import java.io.IOException;

/** Return-value descriptor flags reach the PFD directly, including PARCELABLE_WRITE_RETURN_VALUE. */
public final class ConsumerCaptureResult implements Parcelable, AutoCloseable {
    public final Bundle evidence;
    private ParcelFileDescriptor artifact;

    ConsumerCaptureResult(Bundle evidence,ParcelFileDescriptor artifact) {
        this.evidence=evidence;
        this.artifact=artifact;
    }

    public synchronized ParcelFileDescriptor takeArtifact() {
        ParcelFileDescriptor result=artifact;
        artifact=null;
        return result;
    }

    public synchronized void close() throws IOException {
        ParcelFileDescriptor fd=takeArtifact();
        if(fd!=null)fd.close();
    }

    public synchronized int describeContents(){return artifact==null ? 0 : CONTENTS_FILE_DESCRIPTOR;}

    public synchronized void writeToParcel(Parcel dest,int flags) {
        dest.writeBundle(evidence);
        dest.writeTypedObject(artifact,flags);
    }

    public static final Creator<ConsumerCaptureResult> CREATOR=new Creator<ConsumerCaptureResult>() {
        public ConsumerCaptureResult createFromParcel(Parcel p) {
            return new ConsumerCaptureResult(p.readBundle(ConsumerCaptureResult.class.getClassLoader()),
                p.readTypedObject(ParcelFileDescriptor.CREATOR));
        }
        public ConsumerCaptureResult[] newArray(int count){return new ConsumerCaptureResult[count];}
    };
}
