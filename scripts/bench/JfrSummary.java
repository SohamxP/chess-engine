import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordingFile;

/**
 * Compact JFR summary for Milestone 1 baseline profiling.
 * Reports top CPU execution samples (leaf & inclusive), top allocation classes,
 * top allocation stack roots, and GC pause statistics.
 */
public final class JfrSummary {
    public static void main(String[] args) throws Exception {
        Path jfrPath = Path.of(args[0]);
        long execSamples = 0;
        long allocSamples = 0;
        long allocWeight = 0;
        int gcCount = 0;
        long gcPauseNs = 0;
        long gcMaxPauseNs = 0;

        Map<String, Long> leafCpu = new HashMap<>();
        Map<String, Long> inclusiveCpu = new HashMap<>();
        Map<String, Long> allocClassBytes = new HashMap<>();
        Map<String, Long> allocSiteBytes = new HashMap<>();

        try (RecordingFile rf = new RecordingFile(jfrPath)) {
            while (rf.hasMoreEvents()) {
                RecordedEvent e = rf.readEvent();
                String name = e.getEventType().getName();
                switch (name) {
                    case "jdk.ExecutionSample" -> {
                        RecordedStackTrace st = e.getStackTrace();
                        if (st == null || st.getFrames().isEmpty()) break;
                        execSamples++;
                        String leaf = formatFrame(st.getFrames().getFirst());
                        leafCpu.merge(leaf, 1L, Long::sum);
                        var seen = new java.util.HashSet<String>();
                        for (RecordedFrame frame : st.getFrames()) {
                            String method = formatFrame(frame);
                            if (method.startsWith("com.chessengine.") && seen.add(method)) {
                                inclusiveCpu.merge(method, 1L, Long::sum);
                            }
                        }
                    }
                    case "jdk.ObjectAllocationSample" -> {
                        long w = e.getLong("weight");
                        allocSamples++;
                        allocWeight += w;
                        var cls = e.getClass("objectClass");
                        String clsName = cls != null ? cls.getName() : "unknown";
                        allocClassBytes.merge(clsName, w, Long::sum);
                        RecordedStackTrace st = e.getStackTrace();
                        if (st != null) {
                            for (RecordedFrame frame : st.getFrames()) {
                                String method = formatFrame(frame);
                                if (method.startsWith("com.chessengine.")) {
                                    allocSiteBytes.merge(method, w, Long::sum);
                                    break;
                                }
                            }
                        }
                    }
                    case "jdk.GCPhasePause" -> {
                        long d = e.getDuration().toNanos();
                        gcCount++;
                        gcPauseNs += d;
                        if (d > gcMaxPauseNs) gcMaxPauseNs = d;
                    }
                    default -> { }
                }
            }
        }

        System.out.println("=== JFR SUMMARY: " + jfrPath + " ===");
        System.out.printf("exec_samples=%d alloc_samples=%d alloc_weight_bytes=%d%n",
            execSamples, allocSamples, allocWeight);
        System.out.printf("gc_pause_events=%d gc_total_pause_ms=%.3f gc_max_pause_ms=%.3f%n",
            gcCount, gcPauseNs / 1e6, gcMaxPauseNs / 1e6);

        System.out.println("\n--- Top 15 CPU Leaf Frames ---");
        printTop(leafCpu, execSamples, 15, "samples");

        System.out.println("\n--- Top 15 Inclusive com.chessengine CPU Frames ---");
        printTop(inclusiveCpu, execSamples, 15, "samples");

        System.out.println("\n--- Top 12 Allocated Classes (weighted bytes) ---");
        printTop(allocClassBytes, allocWeight, 12, "bytes");

        System.out.println("\n--- Top 15 Deepest com.chessengine Allocation Sites (weighted bytes) ---");
        printTop(allocSiteBytes, allocWeight, 15, "bytes");
    }

    private static String formatFrame(RecordedFrame f) {
        var m = f.getMethod();
        return m.getType().getName() + "." + m.getName();
    }

    private static void printTop(Map<String, Long> map, long total, int limit, String unit) {
        map.entrySet().stream()
            .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()))
            .limit(limit)
            .forEach(e -> System.out.printf("  %14d (%5.1f%%) %s%n",
                e.getValue(), total > 0 ? 100.0 * e.getValue() / total : 0.0, e.getKey()));
    }
}
