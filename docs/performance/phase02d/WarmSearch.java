import com.chessengine.ai.SearchResult;
import java.util.Arrays;

// Additional production-only check, independent of the standard benchmark and JFR.
public class WarmSearch {
    public static void main(String[] args) {
        SearchResult[] expected = new SearchResult[6];
        long[][] times = new long[6][150];
        long[] totals = new long[150];
        for (int pass = -100; pass < 150; pass++) {
            for (int i = 0; i < 6; i++) {
                long start = System.nanoTime();
                var result = Profile.ai.search(Profile.roots[i % 3], 2 + i / 3);
                long elapsed = System.nanoTime() - start;
                if (pass == -100) expected[i] = result;
                Profile.require(expected[i].equals(result));
                if (pass >= 0) {
                    times[i][pass] = elapsed;
                    totals[pass] += elapsed;
                }
            }
        }
        for (int i = 0; i < 6; i++)
            print(args[0], Profile.names[i % 3] + (2 + i / 3), times[i]);
        print(args[0], "sum", totals);
    }

    private static void print(String run, String name, long[] times) {
        Arrays.sort(times);
        System.out.println(run + "," + name + "," + times[74] + "," + times[142]);
    }
}
