import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import com.sun.management.OperatingSystemMXBean;

// Used only by the two loopback benchmark servers.
public class Metrics {
    public static void premain(String file) throws Exception {
        var out = new PrintWriter(file);
        var os = (OperatingSystemMXBean)ManagementFactory.getOperatingSystemMXBean();
        var mem = ManagementFactory.getMemoryMXBean();
        var collectors = ManagementFactory.getGarbageCollectorMXBeans();
        out.println("epoch_ms,cpu_ns,heap_bytes,gcs,gc_ms");
        var monitor = new Thread(() -> {
            try {
                while (true) {
                    long n = 0, ms = 0;
                    for (var gc : collectors) {
                        n += gc.getCollectionCount();
                        ms += gc.getCollectionTime();
                    }
                    out.println(System.currentTimeMillis()+","+os.getProcessCpuTime()+","+
                            mem.getHeapMemoryUsage().getUsed()+","+n+","+ms);
                    out.flush();
                    Thread.sleep(50);
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        });
        monitor.setDaemon(true);
        monitor.start();
    }
}
