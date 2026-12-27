package org.perfettolab.acquisitionresearch;

import android.os.Build;
import android.os.SystemClock;
import com.rdevzph.fpsmeter.capability.RecorderOwnership;
import java.io.IOException;
import java.util.UUID;

/** Evidence is scoped to this shell service and traced peer. */
final class ExperimentGQualification {
    static final String[] METHODS={"EnableTracing","DisableTracing","FreeBuffers","QueryServiceState",
        "ObserveEvents","QueryCapabilities","GetTraceStats"};
    private static final int REQUIRED_METHODS=15;
    private static final int OBSERVE_EVENTS=16;
    enum Strategy { EXACT_SESSION_CANDIDATE, CONNECTION_REVIEW, READ_ONLY }

    private static final String[] VISIBILITY={"unobserved","flag omitted","flag false","flag true"};
    private static native long[] probe(int pid,int uid,String name);

    private static native long[] review(int pid, int uid);

    synchronized String inspectCapabilities() {
        qualified=null;
        long deadline=SystemClock.elapsedRealtime()+2600;
        try {
            ConsumerPortQualification.verifyShell(deadline);
            ConsumerPortQualification.Peer peer=ConsumerPortQualification.discover(deadline);
            if(SystemClock.elapsedRealtime()>=deadline-1000) throw new IOException("Peer observation budget exhausted");
            long[] data=review(peer.pid,peer.uid);
            if(data==null || data.length!=25) throw new IOException("Incomplete native observation");
            String evidence=describeReview(data);
            boolean stable=same(peer,ConsumerPortQualification.inspectPid(peer.pid,deadline))
                    && SystemClock.elapsedRealtime()<deadline;
            return evidence+"\nTraced PID/UID/start stable: "+stable;
        } catch(Exception e) { return "Observation incomplete: "+e.getMessage(); }
    }

    private static String field(long value) { return value<0?"absent":Long.toString(value); }
    private static String rpc(long value, long method) {
        if(method==0) return "not advertised";
        if(value==-4) return "matched negative (success omitted, reason unverified)";
        if(value==-2) return "matched negative (reason unverified)";
        if(value==-3) return "matched request error";
        if(value==android.system.OsConstants.EPROTO) return "malformed or unmatched";
        if(value==android.system.OsConstants.ECONNRESET) return "disconnected";
        return status(value);
    }

    static String describeReview(long[] d) {
        StringBuilder text=new StringBuilder("ConsumerPort review v1 (read-only)")
            .append("\nConnect ").append(status(d[0])).append(", peer ").append(status(d[1]))
            .append(", bind ").append(status(d[2])).append(", service ID ").append(field(d[3]));
        for(int i=0;i<METHODS.length;i++)
            text.append("\n").append(METHODS[i]).append(" ID ")
                .append(d[i+4]<0?"unknown":d[i+4]==0?"not advertised":Long.toString(d[i+4]));
        text.append("\nQueryCapabilities #2 ").append(rpc(d[11],d[9]));
        if(d[11]==0) {
            text.append("\nQuery flag ").append(field(d[12])).append(", output path ").append(field(d[13]))
                .append(", clone ").append(field(d[14])).append(", event IDs");
            if(d[15]<0) text.append(" absent");
            else for(int i=0;i<63;i++) if((d[15]&(1L<<i))!=0) text.append(" ").append(i);
        }
        text.append("\nIdle GetTraceStats #3 ").append(rpc(d[16],d[10]));
        if(d[16]==0) text.append(", buffer rows ").append(d[17]);
        text.append("\nQueryServiceState #4 ").append(rpc(d[18],d[7]));
        if(d[18]==0) text.append(", parts ").append(d[22]).append("\nTotal ").append(field(d[19]))
            .append(", started ").append(field(d[20])).append(", exact flag ").append(field(d[21]));
        return text.append("\nPeer recheck ").append(status(d[23])).append(", close ").append(status(d[24])).toString();
    }

    private ConsumerPortQualification.Peer qualified;
    private long qualifiedAt;
    private boolean legacy;
    static final String B2 = "Restricted visibility. B2 qualification eligible";

    static boolean supportsTrial(long[] row) {
        return select(row)==Strategy.CONNECTION_REVIEW && row[9]==1 && row[5]>=0 &&
                (row[5]&127)==127 && row[10]==-1;
    }

    synchronized String observe(String epoch) {
        qualified=null;
        String model=Build.MODEL;
        String prefix="Read-only acquisition capabilities | "+model+" | service epoch "+epoch;
        long deadline=SystemClock.elapsedRealtime()+2600;
        try{
            ConsumerPortQualification.verifyShell(deadline);
            ConsumerPortQualification.Peer peer=ConsumerPortQualification.discover(deadline);
            prefix+="\nResolved "+peer;
            if(SystemClock.elapsedRealtime()>=deadline-1000)throw new IOException("G observation budget exhausted");
            long[] result=probe(peer.pid,peer.uid,UUID.randomUUID().toString());
            if(result==null || result.length!=11)throw new IOException("G native evidence unavailable");
            prefix+="\n"+describe(result);
            ConsumerPortQualification.Peer after=ConsumerPortQualification.inspectPid(peer.pid,deadline);
            if(!same(peer,after) || SystemClock.elapsedRealtime()>=deadline)
                throw new IOException("Traced identity changed or G observation expired");
            prefix+="\nPost-probe traced identity stable";
            Strategy strategy=select(result);
            if(supportsTrial(result)) {
                qualified=peer;
                legacy=true;
                qualifiedAt=SystemClock.elapsedRealtime();
                return B2;
            }
            if(strategy==Strategy.CONNECTION_REVIEW)
                return prefix+"\nConnected ConsumerPort. Exact-session visibility is unavailable. "+
                    ((result[5]&OBSERVE_EVENTS)!=0?"ObserveEvents is advertised. ":"ObserveEvents was not advertised. ")+
                    "Connection-owned recording evidence and recovery are unqualified. No recording requested.";
            if(strategy!=Strategy.EXACT_SESSION_CANDIDATE)
                return prefix+"\nRead-only only. Required methods or authoritative exact-session visibility not established.";
            qualified=peer;
            legacy=false;
            qualifiedAt=SystemClock.elapsedRealtime();
            return "Exact-session visibility confirmed";
        }catch(Exception e){return prefix+"\nRoute unavailable: "+e.getMessage()+"\nNo recording requested.";}
    }

    static String describe(long[] result) {
        StringBuilder report=new StringBuilder("Socket setup/connect: ").append(status(result[0]))
            .append("\nPeer verification: ").append(status(result[1]));
        if(result[2]>=0)report.append(" | observed PID ").append(result[2]).append(", UID ").append(result[3]);
        report.append("\nConsumerPort bind: ").append(status(result[4]));
        for(int i=0;i<METHODS.length;i++)
            report.append("\n").append(METHODS[i]).append(": ")
                .append(result[5]<0?"unobserved":(result[5]&(1<<i))!=0?"advertised":"absent");
        report.append("\nQueryServiceState reply: ").append(status(result[8]));
        if(result[8]==android.system.OsConstants.EMSGSIZE)
            report.append(" (IPC frame exceeds 128 KiB including prefix)");
        if(result[8]==android.system.OsConstants.EOVERFLOW)
            report.append(" (reply exceeded eight frames)");
        if(result[9]>=0 && result[9]<VISIBILITY.length)
            report.append("\nExact-session visibility: ").append(VISIBILITY[(int)result[9]]);
        if(result[8]==0 && result[9]==3)
            report.append(" | random probe name ").append(result[10]==0?"absent":"present (unexpected)");
        return report.append("\nLocal socket close: ").append(status(result[6]))
            .append(" | native elapsed: ").append(result[7]).append(" ms").toString();
    }

    private static String status(long error){return ConsumerPortQualification.status((int)error);}

    static Strategy select(long[] result){
        if(result==null || result.length!=11 || result[0]!=0 || result[1]!=0 || result[2]<=0 ||
            result[3]<0 || result[4]!=0 ||
            result[6]!=0 || result[7]<0 || result[8]!=0)return Strategy.READ_ONLY;
        RecorderOwnership.Visibility visibility = RecorderOwnership.Visibility.UNKNOWN;
        if (result[9] == 1) visibility = RecorderOwnership.Visibility.OMITTED;
        if (result[9] == 2) visibility = RecorderOwnership.Visibility.UNAVAILABLE;
        if (result[9] == 3) visibility = RecorderOwnership.Visibility.AUTHORITATIVE;
        switch (RecorderOwnership.resolve(true,
                result[5] >= 0 && (result[5] & REQUIRED_METHODS) == REQUIRED_METHODS, visibility, result[10])) {
            case EXACT_SESSION: return Strategy.EXACT_SESSION_CANDIDATE;
            case CONNECTION_REVIEW: return Strategy.CONNECTION_REVIEW;
            default: return Strategy.READ_ONLY;
        }
    }

    static boolean qualifies(long[] result){return select(result)==Strategy.EXACT_SESSION_CANDIDATE;}

    static boolean hasRequiredMethods(int methods){
        return methods>=0 && (methods&REQUIRED_METHODS)==REQUIRED_METHODS;
    }

    synchronized void require(CaptureProfile profile,ConsumerPortQualification.Peer peer,boolean trial)throws IOException {
        if(legacy!=trial || qualified==null || !same(qualified,peer) ||
                SystemClock.elapsedRealtime()-qualifiedAt>=60000)
            throw new IOException("Fresh same-service recording capability required");
    }

    private static boolean same(ConsumerPortQualification.Peer a,ConsumerPortQualification.Peer b){
        return a.pid==b.pid && a.uid==b.uid && a.start==b.start;
    }
}
