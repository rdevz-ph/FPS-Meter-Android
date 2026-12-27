package org.perfettolab.acquisitionresearch;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rolling resource observation shared by both reviewed gameplay policies. */
final class GameplayPressure {
    static final int FULL_STALL=6;
    static final int WAIT_FOR_WINDOW=7; // Preflight only; never sent to native.
    static final int FAST_MEMORY_DECLINE=8;
    static final int PROJECTED_RESERVE_LOSS=9;
    static final int SUSTAINED_PRESSURE_NEAR_FLOOR=10;
    static final long STALE_MS=550;
    private static final int CAPACITY=12;
    private static final long WINDOW_MS=1000;
    private static final long DECLINE_BYTES=16L<<20;
    private static final long APPROACH_BYTES=32L<<20;
    private static final long TERMINATION_RESERVE_BYTES=16L<<20;
    private static final long STOP_HORIZON_MS=2000;
    private static final long PRESSURED_STOP_HORIZON_MS=3000;
    private static final Pattern FULL=Pattern.compile(
        "full[ \\t]+avg10=[0-9]+\\.[0-9]{2}[ \\t]+avg60=[0-9]+\\.[0-9]{2}[ \\t]+avg300=[0-9]+\\.[0-9]{2}[ \\t]+total=([0-9]{1,19})");
    private final long[] times=new long[CAPACITY], totals=new long[CAPACITY],
        available=new long[CAPACITY];
    private final long floor;
    private final boolean riskPolicy;
    private long firstAt=-1, firstFull=-1, maximumWindowPpm, severeSince=-1;
    private int samples, next, count;
    private long windowMillis, windowStallMicros, windowDecline;

    GameplayPressure(long floor){this(floor,false);}
    GameplayPressure(long floor,boolean riskPolicy){this.floor=floor;this.riskPolicy=riskPolicy;}

    int observe(long at,long full,long bytes) {
        if(at<0 || full<0 || bytes<0)return 3;
        long drop=0;
        if(count!=0) {
            int last=index(1);
            long gap=at-times[last];
            // PSI updates can be batched. Allow one freshness interval of accounting lag.
            if(gap<=0 || gap>=STALE_MS || full<totals[last] ||
                full-totals[last]>(gap+STALE_MS)*1000)return 3;
            drop=available[last]-bytes;
        } else {firstAt=at;firstFull=full;}
        times[next]=at;
        totals[next]=full;
        available[next]=bytes;
        next=(next+1)%CAPACITY;
        count=Math.min(count+1,CAPACITY);
        samples++;
        boolean hadWindow=windowMillis!=0;
        updateWindow(at,full,bytes);
        if(bytes<=floor)return 2;
        if(hadWindow && windowMillis==0)return 3;
        if(bytes<=floor+APPROACH_BYTES && (drop>=DECLINE_BYTES ||
            (windowMillis!=0 && windowDecline>=2*DECLINE_BYTES)))return FAST_MEMORY_DECLINE;
        if(riskPolicy)return checkRisk(at,bytes);
        if(windowMillis!=0 && (atLeastPercent(10) ||
            (atLeastPercent(5) && windowDecline>=DECLINE_BYTES)))return FULL_STALL;
        return 0;
    }

    private String decision="";
    private int checkRisk(long at,long bytes){
        if(windowMillis==0)return 0;
        long headroom=bytes-floor;
        long horizon=atLeastPercent(10)?PRESSURED_STOP_HORIZON_MS:STOP_HORIZON_MS;
        // Screen against an extrapolated decline, not an estimate of recorder allocation.
        long spendable=Math.max(0,headroom-TERMINATION_RESERVE_BYTES);
        if(windowDecline>=DECLINE_BYTES && windowDecline>=(spendable/horizon)*windowMillis) {
            if(decision.isEmpty()) decision="stop9 available_bytes="+bytes+" floor_bytes="+floor+
                " reserve_bytes="+TERMINATION_RESERVE_BYTES+" horizon_ms="+horizon+
                " decline_bytes="+windowDecline+" window_ms="+windowMillis+" full_stall_us="+windowStallMicros;
            return PROJECTED_RESERVE_LOSS;
        }
        if(headroom<=2*APPROACH_BYTES && atLeastPercent(20)){
            if(severeSince<0)severeSince=at;
            if(at-severeSince>=WINDOW_MS)return SUSTAINED_PRESSURE_NEAR_FLOOR;
        }else severeSince=-1;
        return 0;
    }

    private int index(int back){return (next+CAPACITY-back)%CAPACITY;}

    private void updateWindow(long at,long full,long bytes){
        windowMillis=0;
        for(int back=5;back<=count;back++){
            int earlier=index(back);
            long span=at-times[earlier];
            if(span<WINDOW_MS)continue;
            // The reference point must be close enough to the one-second boundary.
            if(span>=WINDOW_MS+STALE_MS)return;
            windowMillis=span;
            windowStallMicros=full-totals[earlier];
            windowDecline=available[earlier]-bytes;
            maximumWindowPpm=Math.max(maximumWindowPpm,windowStallMicros*1000/span);
            return;
        }
    }

    private boolean atLeastPercent(int percent){return windowStallMicros>=percent*10L*windowMillis;}

    boolean ready(){
        if(windowMillis==0)return false;
        return riskPolicy?severeSince<0:!atLeastPercent(5) && windowDecline<DECLINE_BYTES;
    }

    String summary(){
        return decision+" "+(samples==0?"full PSI unavailable":"full PSI total_us "+firstFull+"->"+totals[index(1)]+
            " across "+samples+" samples over "+(times[index(1)]-firstAt)+" ms"+
            " | maximum rolling full PSI ppm="+maximumWindowPpm+
            " | last window ms/stall_us/available_drop_bytes="+windowMillis+"/"+
            (windowMillis==0?"unavailable":windowStallMicros+"/"+windowDecline));
    }

    static long parseFullTotal(Reader source)throws IOException {
        StringBuilder bounded=new StringBuilder();
        char[] buffer=new char[256];
        for(int n;(n=source.read(buffer))!=-1;){
            if(bounded.length()+n>1024)throw new IOException("PSI input exceeds bound");
            bounded.append(buffer,0,n);
        }
        Long total=null;
        try(BufferedReader lines=new BufferedReader(new StringReader(bounded.toString()))){
            for(String line;(line=lines.readLine())!=null;){
                if(!line.startsWith("full"))continue;
                Matcher matcher=FULL.matcher(line);
                if(total!=null || !matcher.matches())throw new IOException("Malformed or duplicate full PSI");
                try{total=Long.parseLong(matcher.group(1));}
                catch(NumberFormatException e){throw new IOException("Full PSI counter out of range",e);}
            }
        }
        if(total==null)throw new IOException("Full memory PSI unavailable");
        return total;
    }
}
