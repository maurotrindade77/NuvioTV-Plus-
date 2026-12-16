import com.nuvio.tv.data.local.UsageVisit;
import java.lang.management.ManagementFactory;
import java.util.Locale;

// Run against compiled FullDebug classes. No emulator, network, database or UI.
class CounterCost {
    static void sample(int n, boolean enabled, int size) {
        var cpu = ManagementFactory.getThreadMXBean();
        var v = new UsageVisit("test", "HLS", System.currentTimeMillis(), "sample");
        if (!enabled) v.pause(true, 0);
        long start = cpu.getCurrentThreadCpuTime();
        for (int i = 0; i < n; i++) {
            v.receive(size, System.currentTimeMillis());
        }
        long elapsed = cpu.getCurrentThreadCpuTime() - start;
        long bytes = v.snapshot(1, true).getItem().getBytes();
        if (bytes != (enabled ? (long) n * size : 0)) throw new AssertionError(bytes);
        if (n >= 1_000_000) {
            System.out.printf(Locale.ROOT, "%s,%d,%d,%d,%.3f%n", enabled, size, n, bytes, (double) elapsed / n);
        }
    }
    public static void main(String[] args) {
        System.out.println("enabled,read_bytes,calls,total_bytes,cpu_ns_per_call");
        for (boolean enabled : new boolean[]{true, false}) sample(300_000, enabled, 8192);
        for (int i = 0; i < 6; i++) {
            for (int size : new int[]{1, 8192}) {
                sample(2_000_000, i % 2 == 0, size);
                sample(2_000_000, i % 2 != 0, size);
            }
        }
    }
}
