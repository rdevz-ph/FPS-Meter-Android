package org.perfettolab.acquisitionresearch;
import java.io.*;
import java.util.concurrent.*;
/** Informational bounded memory observations for the fixed synthetic child only. */
final class SyntheticResourceObservation {
    // One reader per service process. A stalled read occupies the lane until it really returns.
    private static final ExecutorService READER=new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,
        new SynchronousQueue<>(),r->{
            Thread thread=new Thread(r,"synthetic-memory-reader");
            thread.setDaemon(true);
            return thread;
        });
    private static final int MAX_SAMPLES=16;
    private final java.util.function.Supplier<String> read;
    private final ScheduledExecutorService ticker=Executors.newSingleThreadScheduledExecutor(r->{
        Thread thread=new Thread(r,"synthetic-memory-sampler");
        thread.setDaemon(true);
        return thread;
    });
    private final StringBuilder observations=new StringBuilder();
    private boolean stopped;
    private int count;
    SyntheticResourceObservation(){this(SyntheticResourceObservation::sample);}
    SyntheticResourceObservation(java.util.function.Supplier<String> read){this.read=read;}

    void start(){
        long start=System.nanoTime();
        ticker.scheduleAtFixedRate(()->{
            synchronized(this){if(stopped || count>=MAX_SAMPLES)return;}
            long sampleStart=System.nanoTime();
            String value=read.get();
            synchronized(this){
                if(stopped)return;
                if(count++>0)observations.append(", ");
                observations.append("+").append(TimeUnit.NANOSECONDS.toMillis(sampleStart-start))
                    .append("ms:").append(value).append("/")
                    .append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-sampleStart)).append("ms");
                if(count==MAX_SAMPLES)ticker.shutdown();
            }
        },0,200,TimeUnit.MILLISECONDS);
    }
    synchronized String stop(){
        stopped=true;
        ticker.shutdownNow();
        return count==0?"no completed samples":observations.toString();
    }
    static long parseAvailable(Reader source)throws IOException {
        StringBuilder bounded=new StringBuilder();
        char[] buffer=new char[1024];
        for(int n;(n=source.read(buffer))!=-1;){
            if(bounded.length()+n>16384)throw new IOException("memory input bound");
            bounded.append(buffer,0,n);
        }
        BufferedReader reader=new BufferedReader(new StringReader(bounded.toString()));
        String line;int total=0;Long found=null;
        while((line=reader.readLine())!=null){
            total+=line.length()+1;if(total>16384)throw new IOException("memory input bound");
            if(line.startsWith("MemAvailable:")){
                if(found!=null)throw new IOException("duplicate memory field");
                String[] parts=line.trim().split("\\s+");
                if(parts.length!=3 || !parts[1].matches("[0-9]{1,15}") || !parts[2].equals("kB"))throw new IOException("memory format");
                long kib=Long.parseLong(parts[1]);
                if(kib>Long.MAX_VALUE/1024)throw new IOException("memory overflow");
                found=kib*1024;
            }
        }
        if(found==null)throw new IOException("memory unavailable");
        return found;
    }
    static final String FULL_PRESSURE=" full_pressure_us=";

    static String sample(){return sample(false);}
    // This single bounded read only detects missing inputs. The live rolling guard still runs.
    static String sustainedStatus(String value) {
        if(value.matches("available_bytes=[0-9]{1,19} full_pressure_us=[0-9]{1,19}")) {
            int at=value.indexOf(FULL_PRESSURE);
            try {
                Long.parseLong(value.substring(16,at));
                Long.parseLong(value.substring(at+FULL_PRESSURE.length()));
                return "SAMPLE_OK";
            } catch(NumberFormatException invalid) {return "COUNTER_RANGE";}
        }
        switch(value) {
            case "MEMINFO_READ": case "PSI_READ": case "MEMINFO_FORMAT": case "PSI_FORMAT":
            case "reader_busy": case "timeout": case "interrupted": case "unavailable": return value;
            default: return "INVALID_SAMPLE";
        }
    }
    static RecordingResources.Sample vmSample(){
        Future<RecordingResources.Sample> pending;
        try {pending=READER.submit(RecordingResources::read);}
        catch(RejectedExecutionException busy){return new RecordingResources.Sample("VM_BUSY");}
        try {return pending.get(200,TimeUnit.MILLISECONDS);}
        catch(InterruptedException interrupted){
            pending.cancel(true);Thread.currentThread().interrupt();return new RecordingResources.Sample("VM_INTERRUPTED");
        }catch(TimeoutException timeout){
            pending.cancel(true);return new RecordingResources.Sample("VM_TIMEOUT");
        }catch(ExecutionException failure){
            return new RecordingResources.Sample("VM_READER_FAILURE");
        }
    }
    static String sample(boolean includePressure){
        Future<String> f;
        try{
            f=READER.submit(()->{
                long available;
                try(Reader r=new FileReader("/proc/meminfo")){available=parseAvailable(r);}
                catch(FileNotFoundException | SecurityException denied){return "MEMINFO_READ";}
                catch(IOException malformed){return "MEMINFO_FORMAT";}
                String result="available_bytes="+available;
                if(includePressure){
                    try(Reader r=new FileReader("/proc/pressure/memory")){
                        result+=FULL_PRESSURE+GameplayPressure.parseFullTotal(r);
                    }catch(FileNotFoundException | SecurityException denied){return "PSI_READ";}
                    catch(IOException malformed){return "PSI_FORMAT";}
                }
                return result;
            });
        }catch(RejectedExecutionException busy){return "reader_busy";}
        try{return f.get(200,TimeUnit.MILLISECONDS);}
        catch(InterruptedException e){f.cancel(true);Thread.currentThread().interrupt();return "interrupted";}
        catch(TimeoutException e){f.cancel(true);return "timeout";}
        catch(ExecutionException e){return "unavailable";}
    }
}
