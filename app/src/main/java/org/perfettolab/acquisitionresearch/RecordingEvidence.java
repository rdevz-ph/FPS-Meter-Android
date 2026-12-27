package org.perfettolab.acquisitionresearch;

import java.io.IOException;

/** Validates the result envelope before the journal consumes any launch claim. */
final class RecordingEvidence {
    static final int VERSION=2;
    static final int ENABLE_ATTEMPTED=1;

    static void check(String id,String epoch,String digest,String actualId,String actualEpoch,
                      String actualDigest,int version,Object ambiguous,Object flags,String phase)
            throws IOException {
        if(!id.equals(actualId))throw new IOException("Recording evidence attempt ID missing or mismatched");
        if(!epoch.equals(actualEpoch))throw new IOException("Recording evidence service epoch missing or mismatched");
        if(!digest.equals(actualDigest))throw new IOException("Recording evidence wire digest missing or mismatched");
        if(version!=VERSION)throw new IOException("Recording evidence contract version missing or unsupported");
        if(!(ambiguous instanceof Boolean))throw new IOException("Recording evidence EnableTracing disposition missing or invalid");
        if(!(flags instanceof Integer) || (int)flags<0 || (int)flags>127)
            throw new IOException("Recording evidence flags missing or invalid");
        int bits=(int)flags;
        boolean sent=(bits&ENABLE_ATTEMPTED)!=0;
        if("NATIVE_IN_PROGRESS".equals(phase)){
            if(!((Boolean)ambiguous) || bits!=0)throw new IOException("Inconsistent native interruption evidence");
        }else if("NATIVE_RETURNED".equals(phase)){
            if((Boolean)ambiguous!=sent || (!sent && (bits&~32)!=0))throw new IOException("Inconsistent native EnableTracing evidence");
        }else if("PREFLIGHT".equals(phase)){
            if((Boolean)ambiguous || bits!=0)throw new IOException("Inconsistent preflight evidence");
        }else throw new IOException("Recording evidence phase missing or invalid");
    }
}
