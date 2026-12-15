import java.nio.file.Path;
import java.util.*;
import jdk.jfr.consumer.*;

public class Summary {
    static final Map<String,long[]> totals = new TreeMap<>();
    static void add(String key, long bytes) {
        long[] t = totals.computeIfAbsent(key, k -> new long[3]);
        t[bytes == 0 ? 0 : 1]++;
        t[2] += bytes;
    }
    public static void main(String[] args) throws Exception {
        long gc = 0, pauses = 0, max = 0;
        try (var file = new RecordingFile(Path.of(args[0]))) {
            while (file.hasMoreEvents()) {
                var e = file.readEvent();
                String name = e.getEventType().getName();
                if (name.equals("jdk.GarbageCollection")) {
                    gc++;
                    pauses += e.getDuration("sumOfPauses").toNanos();
                    max = Math.max(max, e.getDuration("longestPause").toNanos());
                    continue;
                }
                boolean cpu = name.equals("jdk.ExecutionSample");
                if (!cpu && !name.equals("jdk.ObjectAllocationSample")) continue;
                if (!"main".equals(e.getThread(cpu ? "sampledThread" : "eventThread").getJavaName())) continue;
                long bytes = cpu ? 0 : e.getLong("weight");
                var frames = new LinkedHashSet<String>();
                if (e.getStackTrace() != null)
                    for (var f : e.getStackTrace().getFrames()) {
                        var m = f.getMethod();
                        String type = m.getType().getName();
                        if (type.startsWith("com.chessengine."))
                            frames.add(type.substring(type.lastIndexOf('.') + 1) + "." + m.getName());
                    }
                add("main", bytes);
                if (!frames.contains("ChessAI.search")) {
                    add("outside search", bytes);
                    for (var f : frames) add("outside " + f, bytes);
                    continue;
                }
                add("search", bytes);
                if (frames.contains("LegalMoveGenerator.generateLegalMoves") &&
                        !frames.contains("Board.copy") && frames.stream().noneMatch(f -> f.startsWith("AttackDetector."))) {
                    var leaf = e.getStackTrace().getFrames().getFirst();
                    if (frames.contains("Board.makeMove") || (leaf.getMethod().getName().equals("generateLegalMoves")
                            && leaf.getLineNumber() == 27)) add("simulation call site or callee", bytes);
                }
                for (var f : frames) add("inclusive " + f, bytes);
                if (frames.contains("Board.copy"))
                    for (var f : frames) add("copy with " + f, bytes);
                for (String group : List.of("Board.copy", "AttackDetector.", "Game.repetitionKey",
                        "Game.getSearchKey", "ChessAI.orderedMoves", "Game.copy", "PositionEvaluator.",
                        "MoveGenerator.", "Board.makeMove", "Game.getAllLegalMoves", "other")) {
                    if (group.equals("other") || frames.stream().anyMatch(f -> f.startsWith(group))) {
                        add("bucket " + group, bytes);
                        if (group.equals("Game.getAllLegalMoves")) {
                            var leaf = e.getStackTrace().getFrames().getFirst();
                            add("list residual " + leaf.getMethod().getType().getName() + "."
                                + leaf.getMethod().getName() + ":" + leaf.getLineNumber(), bytes);
                        }
                        break;
                    }
                }
            }
        }
        System.out.printf("# collections=%d sum_pause_ns=%d longest_pause_ns=%d%n", gc, pauses, max);
        System.out.println("group,execution_samples,allocation_samples,weighted_bytes");
        totals.forEach((k,v) -> System.out.printf("%s,%d,%d,%d%n", k, v[0], v[1], v[2]));
    }
}
