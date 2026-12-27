package org.perfettolab.acquisitionresearch;

import android.os.SystemClock;
import android.system.Os;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Read-only, fixed ConsumerPort route qualification. */
final class ConsumerPortQualification {
    private static final String SHELL = "u:r:shell:s0";
    private static final String TRACED = "u:r:traced:s0";
    private static final String[] METHODS = ExperimentGQualification.METHODS;
    private static native int[] bind(int pid, int uid);

    static String inspect(String epoch) {
        long started = SystemClock.elapsedRealtime();
        long deadline = started + 2600;
        StringBuilder report = new StringBuilder("Experiment C ConsumerPort qualification (read-only)")
            .append("\nRoute: Shizuku UserService, PID ").append(android.os.Process.myPid())
            .append(", UID ").append(android.os.Process.myUid()).append(", epoch ").append(epoch);
        boolean qualified = false;
        try {
            String self = context(read(Paths.get("/proc/self/attr/current"), deadline));
            report.append("\nUserService security context: ").append(self);
            if (android.os.Process.myUid() != 2000 || !SHELL.equals(self))
                throw new IOException("Expected shell execution context unavailable");
            Peer expected = discover(deadline);
            report.append("\nExpected traced peer: ").append(expected);
            // Reserve the native socket's full one-second absolute budget.
            if (SystemClock.elapsedRealtime() >= deadline - 1000)
                throw new IOException("Insufficient time before bind");
            int[] result = bind(expected.pid, expected.uid);
            report.append("\nSocket setup/connect: ").append(status(result[0]))
                .append("\nObserved SO_PEERCRED: ");
            if (result[2] < 0) report.append("unavailable");
            else report.append("PID ").append(result[2]).append(", UID ").append(Integer.toUnsignedString(result[3]));
            report.append(" | peer check ").append(status(result[1]))
                .append("\nConsumerPort bind: ").append(status(result[4]))
                .append("\nLocal socket close: ").append(status(result[6]))
                .append("\nNative elapsed: ").append(result[7]).append(" ms");
            for (int i = 0; i < METHODS.length; i++)
                report.append("\n").append(METHODS[i]).append(": ")
                    .append(result[5] < 0 ? "unknown" : (result[5] & (1 << i)) != 0 ? "advertised" : "absent");
            Peer after = inspectPid(expected.pid, deadline);
            boolean stable = expected.pid == after.pid && expected.uid == after.uid
                && expected.start == after.start;
            report.append("\nPost-bind traced identity: ").append(after)
                .append(stable ? " (stable)" : " (changed)");
            qualified = stable && SystemClock.elapsedRealtime() < deadline
                && result[0] == 0 && result[1] == 0 && result[4] == 0 && result[6] == 0 && ExperimentGQualification.hasRequiredMethods(result[5]);
        } catch (IOException | RuntimeException e) {
            report.append("\nQualification stopped: ").append(e.getMessage());
        }
        return report.append("\nDisposition: ").append(qualified ? "BIND QUALIFIED" : "BIND NOT QUALIFIED")
            .append("\nTotal service elapsed: ").append(SystemClock.elapsedRealtime() - started)
            .append(" ms\nRecording disabled. This operation only binds and closes a socket.").toString();
    }

    static String status(int errno) {
        if (errno < 0) return "not attempted";
        if (errno == 0) return "ok";
        return "errno " + errno + " (" + Os.strerror(errno) + ")";
    }

    static Peer discover(long deadline) throws IOException {
        Process query=new ProcessBuilder("/system/bin/pidof","traced").start();
        try {
            long remaining=deadline-SystemClock.elapsedRealtime();
            if(remaining<=0 || !query.waitFor(Math.min(remaining,750),java.util.concurrent.TimeUnit.MILLISECONDS))
                throw new IOException("traced lookup timeout");
            byte[] out=new byte[32];
            int count;
            try(InputStream input=query.getInputStream()){count=input.read(out);}
            if(query.exitValue()!=0 || count<1 || count>=out.length)throw new IOException("traced lookup unavailable");
            String value=new String(out,0,count,StandardCharsets.US_ASCII).trim();
            if(!value.matches("[1-9][0-9]{0,8}"))throw new IOException("Requires exactly one traced peer");
            return inspectPid(Integer.parseInt(value),deadline);
        } catch(InterruptedException interrupted){
            Thread.currentThread().interrupt();
            throw new IOException(interrupted);
        } finally {query.destroy();}
    }

    static Peer inspectPid(int pid, long deadline) throws IOException {
        Path dir = Paths.get("/proc", Integer.toString(pid));
        long before = startTicks(read(dir.resolve("stat"), deadline), pid);
        int uid = effectiveUid(read(dir.resolve("status"), deadline));
        String label = context(read(dir.resolve("attr/current"), deadline));
        if (!TRACED.equals(label)) throw new IOException("Expected traced SELinux context unavailable for PID " + pid);
        if (before != startTicks(read(dir.resolve("stat"), deadline), pid))
            throw new IOException("traced process changed during identity observation");
        return new Peer(pid, uid, before);
    }

    static void verifyShell(long deadline) throws IOException {
        if (android.os.Process.myUid() != 2000 ||
            !SHELL.equals(context(read(Paths.get("/proc/self/attr/current"), deadline))))
            throw new IOException("Expected shell execution context unavailable");
    }

    static long startTicks(String stat, int pid) throws IOException {
        String prefix = pid + " (traced) ";
        if (!stat.startsWith(prefix)) throw new IOException("Unexpected traced stat identity");
        String[] fields = stat.substring(prefix.length()).trim().split(" +");
        if (fields.length <= 19 || !fields[19].matches("[1-9][0-9]{0,17}"))
            throw new IOException("Invalid traced start ticks");
        return Long.parseLong(fields[19]);
    }

    static int effectiveUid(String status) throws IOException {
        int uid = -1;
        for (String line : status.split("\n")) {
            if (!line.startsWith("Uid:")) continue;
            String[] fields = line.substring(4).trim().split("\\s+");
            if (uid != -1 || fields.length != 4 || !fields[1].matches("[0-9]{1,9}"))
                throw new IOException("Invalid traced effective UID");
            uid = Integer.parseInt(fields[1]);
        }
        if (uid < 0) throw new IOException("Missing traced effective UID");
        return uid;
    }

    static String context(String text) throws IOException {
        if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);
        if (text.endsWith("\0")) text = text.substring(0, text.length() - 1);
        if (!text.matches("u:r:[a-z_]+:s0")) throw new IOException("Malformed SELinux context");
        return text;
    }

    private static String read(Path path, long deadline) throws IOException {
        try (InputStream stream = Files.newInputStream(path)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] bytes = new byte[512];
            for (;;) {
                checkTime(deadline);
                int count = stream.read(bytes);
                if (count < 0) return new String(output.toByteArray(), StandardCharsets.US_ASCII);
                if (output.size() + count > 8192) throw new IOException("Proc observation exceeds size bound");
                output.write(bytes, 0, count);
            }
        }
    }

    private static void checkTime(long deadline) throws IOException {
        if (SystemClock.elapsedRealtime() >= deadline) throw new IOException("Proc observation deadline elapsed");
    }

    static final class Peer {
        final int pid, uid;
        final long start;
        Peer(int pid, int uid, long start) { this.pid = pid; this.uid = uid; this.start = start; }
        public String toString() { return "PID " + pid + ", effective UID " + uid + ", start_ticks " + start + ", " + TRACED; }
    }
}
