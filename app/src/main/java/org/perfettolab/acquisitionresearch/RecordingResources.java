package org.perfettolab.acquisitionresearch;

import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** One shell epoch, one immutable input strategy. No health cache. */
final class RecordingResources {
    static final String PSI="PSI_V1", VM="VM_QUIET_V1", SHORT="SHORT_V1";
    static final int RECLAIM=13;
    private static final Pattern KEY=Pattern.compile("(allocstall|pgscan_direct)(_(dma|dma32|normal|high|movable|device))?");
    private static final Pattern COUNT=Pattern.compile("[0-9]{1,19}");
    final long floor, admission;
    final int seconds,mask;
    final String id;
    private Map<String,Long> last;
    private final long[] times=new long[12], values=new long[12];
    private int next,count;
    private long prior,span,drop;
    private boolean ready;
    private String issue="none";

    RecordingResources(String id,int seconds,int mask) {
        if ((seconds!=30 && seconds!=60) || (mask!=0 && (mask<1 || mask>15 || (mask&1)==0)))
            throw new IllegalArgumentException("Invalid sustained profile");
        this.id=id;this.seconds=seconds;this.mask=mask;
        int capacity=com.rdevzph.fpsmeter.capability.SchedulingCaptureConfig.INSTANCE.capacity(seconds,mask!=0);
        // Hold the C admission level during execution plus the entire sink, trace buffers
        // and the termination reserve. Preserve the original 128 MiB start/stop spread.
        floor=CaptureProfile.C_MINIMAL.startBytes()+capacity+1048576L+(mask==0?0:262144)+(16L<<20);
        admission=floor+CaptureProfile.C_MINIMAL.startBytes()-CaptureProfile.C_MINIMAL.stopBytes();
    }

    // These are additional dimensions in saved AR-00 samples. Their units and overlap
    // with the kernel zone counters are unqualified. Never use them as zones or totals.
    private static final Set<String> SUPPLEMENTAL=new HashSet<>(Arrays.asList(
        "allocstall_bg","allocstall_fg","allocstall_nosplit","allocstall_nomerge"));

    private static final class Schema {
        final Map<String,Long> selected=new TreeMap<>();
        final Set<String> extras=new TreeSet<>();
        String issue;
        void reject(String code){if(issue==null)issue=code;}

        String variant(String family){
            boolean aggregate=selected.containsKey(family);
            List<String> zones=new ArrayList<>();
            for(String key:selected.keySet()){
                if(key.startsWith(family+"_") && !key.equals("pgscan_direct_throttle"))
                    zones.add(key.substring(family.length()+1));
            }
            if(aggregate)return zones.isEmpty()?"aggregate":"overlap";
            if(zones.isEmpty())return "missing";
            return zones.contains("normal")?"zones "+zones:"incomplete zones "+zones;
        }

        void validate(String family){
            String layout=variant(family);
            if(layout.equals("missing"))reject("VM_MISSING_"+family);
            if(layout.equals("overlap"))reject("VM_OVERLAP_"+family);
            if(layout.startsWith("incomplete"))reject("VM_INCOMPLETE_"+family);
        }

        void accept(String line){
            String trimmed=line.trim();
            if(!trimmed.startsWith("allocstall") && !trimmed.startsWith("pgscan_direct") &&
               !trimmed.startsWith("oom_kill"))return;
            String[] pair=trimmed.split("\\s+");
            String name=pair[0];
            boolean extra=SUPPLEMENTAL.contains(name);
            if(!extra && !KEY.matcher(name).matches() && !name.equals("pgscan_direct_throttle") &&
               !name.equals("oom_kill")){
                reject("VM_UNKNOWN_VARIANT_"+(name.startsWith("allocstall")?"allocstall":
                    name.startsWith("pgscan_direct")?"pgscan_direct":"oom_kill"));
                return;
            }
            if(pair.length!=2){reject("VM_FIELDS_"+name);return;}
            if(!COUNT.matcher(pair[1]).matches()){reject("VM_VALUE_"+name);return;}
            if(selected.containsKey(name) || extras.contains(name)){reject("VM_DUPLICATE_"+name);return;}
            try{
                long value=Long.parseLong(pair[1]);
                if(extra)extras.add(name);
                else selected.put(name,value);
            }catch(NumberFormatException invalid){reject("VM_RANGE_"+name);}
        }

        String summary(){
            return "allocstall "+variant("allocstall")+", pgscan_direct "+variant("pgscan_direct")+
                ", throttle "+(selected.containsKey("pgscan_direct_throttle")?"present":"absent")+
                ", oom_kill "+(selected.containsKey("oom_kill")?"present":"absent")+
                ", supplemental excluded "+extras;
        }
    }

    private static Schema scan(Reader input) throws IOException {
        char[] buf=new char[1024];
        StringBuilder text=new StringBuilder();
        Schema schema=new Schema();
        for(int n;(n=input.read(buf))!=-1;){
            if(n==0 || text.length()+n>32768){schema.reject("VM_BOUND");return schema;}
            text.append(buf,0,n);
        }
        if(text.length()==0){schema.reject("VM_EMPTY");return schema;}
        if(text.charAt(text.length()-1)!='\n')schema.reject("VM_TRUNCATED");
        for(String line:text.toString().split("\n"))schema.accept(line);
        schema.validate("allocstall");
        schema.validate("pgscan_direct");
        return schema;
    }

    static Map<String,Long> parse(Reader input) throws IOException {
        Schema schema=scan(input);
        if(schema.issue!=null)throw new IOException(schema.issue);
        return schema.selected;
    }

    static final class Sample {
        final long bytes;
        final Map<String,Long> counters;
        final String error;
        final String details;
        Sample(long bytes,Map<String,Long> counters){this(bytes,counters,null,"");}
        Sample(String error){this(-1,null,error,"");}
        Sample(long bytes,Map<String,Long> counters,String error,String details){
            this.bytes=bytes;this.counters=counters;this.error=error;this.details=details;
        }
    }

    interface Source { Reader open() throws IOException; }

    static Sample acquire(long available,Source source){
        boolean opened=false;
        try(Reader input=source.open()){
            opened=true;
            Schema schema=scan(input);
            String detail="VMStat readable. "+(schema.issue!=null && (schema.issue.equals("VM_BOUND") ||
                schema.issue.equals("VM_EMPTY"))?"Counter availability unknown":schema.summary());
            return schema.issue==null?new Sample(available,schema.selected,null,detail):
                new Sample(-1,null,schema.issue,detail);
        }catch(SecurityException denied){return new Sample("VM_PERMISSION");}
        catch(IOException bad){
            if(bad.getCause() instanceof android.system.ErrnoException){
                int errno=((android.system.ErrnoException)bad.getCause()).errno;
                if(errno==android.system.OsConstants.EACCES || errno==android.system.OsConstants.EPERM)
                    return new Sample("VM_PERMISSION");
                if(errno==android.system.OsConstants.ENOENT)return new Sample("VM_NOT_FOUND");
            }
            return new Sample(opened?"VM_READ_OR_CLOSE_IO":"VM_OPEN_IO");
        }
    }

    static Sample read(){
        long available;
        try(Reader r=new FileReader("/proc/meminfo")){available=SyntheticResourceObservation.parseAvailable(r);}
        catch(IOException|SecurityException bad){return new Sample("MEMINFO_INVALID");}
        return acquire(available,()->new FileReader("/proc/vmstat"));
    }

    static String inspect(String status,java.util.function.Supplier<Sample> input){
        if(!"PSI_READ".equals(status))
            return "SAMPLE_OK".equals(status) ? PSI+"\nPSI sample valid. VMStat not needed." :
                status+"\nWithheld before VMStat selection.";
        Sample vm=input.get();
        String detail=vm.details.isEmpty()?"VMStat read unconfirmed. Counter availability unknown.":vm.details;
        return select(status,()->vm)+"\nPSI unreadable. "+detail+
            (vm.error==null?"\nNormalization and sample validation passed. Live window still required.":
             "\nNormalization unconfirmed. Sample rejected. Withheld "+vm.error);
    }

    static String inspect(){
        return inspect(SyntheticResourceObservation.sustainedStatus(SyntheticResourceObservation.sample(true)),
            SyntheticResourceObservation::vmSample);
    }

    static String select(String status,java.util.function.Supplier<Sample> sample){
        if("SAMPLE_OK".equals(status))return PSI;
        if(!"PSI_READ".equals(status))return status;
        Sample vm=sample.get();
        return vm.error==null?VM:"PSI_READ_"+vm.error;
    }
    static String discover(){
        return select(SyntheticResourceObservation.sustainedStatus(SyntheticResourceObservation.sample(true)),
            SyntheticResourceObservation::vmSample);
    }

    private int reject(int code,String reason){issue=reason;ready=false;return code;}
    int observe(long at,Sample s) {
        if(s.error!=null)return reject(3,s.error);
        if(at<0 || s.bytes<0 || (last!=null && (at<=prior || at-prior>=GameplayPressure.STALE_MS)))
            return reject(3,"VM_STALE");
        if(s.bytes<=floor)return reject(2,"VM_RESERVE");
        if(last!=null){
            if(!last.keySet().equals(s.counters.keySet()))return reject(3,"VM_SCHEMA_CHANGED");
            // A discontinuity in any selected field invalidates the entire interval.
            String increased=null;
            for(String key:last.keySet()){
                int delta=Long.compare(s.counters.get(key),last.get(key));
                if(delta<0)return reject(3,"VM_RESET");
                if(delta>0 && increased==null)increased=key;
            }
            if(increased!=null)return reject(RECLAIM,"VM_ACTIVITY_"+increased);
            if(values[(next+11)%12]-s.bytes>=(16L<<20))return reject(8,"VM_FAST_DROP");
        }
        prior=at;last=s.counters;
        times[next]=at;values[next]=s.bytes;next=(next+1)%12;count=Math.min(count+1,12);
        for(int back=5;back<=count;back++){
            int i=(next+12-back)%12;
            span=at-times[i];
            if(span<1000)continue;
            if(span>=1000+GameplayPressure.STALE_MS)return reject(3,"VM_WINDOW");
            drop=values[i]-s.bytes;
            if(drop>=(16L<<20) || (drop>0 && drop>=((s.bytes-floor)/3000)*span))
                return reject(9,"VM_TREND");
            ready=true;
            return 0;
        }
        return ready || count==12?reject(3,"VM_WINDOW_LOST"):0;
    }
    boolean ready(){return ready;}
    String summary(){return "VM_QUIET_V1 PSI_READ admission="+admission+" floor="+floor+
        " issue="+issue+" window_ms="+span+" decline_bytes="+drop;}
}
