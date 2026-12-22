import com.chessengine.board.Board;
import com.chessengine.engine.BitboardPosition;
import com.chessengine.game.Game;
import com.chessengine.rules.LegalMoveGenerator;
import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Benchmarks M2b BitboardPosition against M2a Board/Game on perft and move generation. */
public final class M2BitboardBench {
    record PerftCase(String id, String fen, int depth, long expected) { }
    private static final List<PerftCase> PERFT = List.of(
        new PerftCase("start", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", 4, 197_281L),
        new PerftCase("start", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", 5, 4_865_609L),
        new PerftCase("kiwipete", "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 4, 4_085_603L),
        new PerftCase("rook-pawn", "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 4, 43_238L),
        new PerftCase("pos4", "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 3, 9_467L),
        new PerftCase("pos5", "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 3, 62_379L),
        new PerftCase("pos6", "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10", 3, 89_890L)
    );

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args[0]);
        Files.createDirectories(out.getParent());
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (bean.isThreadAllocatedMemorySupported() && !bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        long tid = Thread.currentThread().threadId();

        // Warmup
        BitboardPosition wp = BitboardPosition.startPosition();
        for (int i = 0; i < 3; i++) wp.perft(4);

        StringBuilder sb = new StringBuilder();
        sb.append("id,depth,mode,expected,actual,duration_ms,nps,allocated_bytes\n");
        for (PerftCase tc : PERFT) {
            BitboardPosition pos = BitboardPosition.fromFen(tc.fen());
            long b0 = bean.getThreadAllocatedBytes(tid);
            long t0 = System.nanoTime();
            long actual = pos.perft(tc.depth());
            long dt = System.nanoTime() - t0;
            long bytes = bean.getThreadAllocatedBytes(tid) - b0;
            if (actual != tc.expected()) throw new AssertionError(tc.id() + " mismatch");
            sb.append(String.format(Locale.ROOT, "%s,%d,bitboard_perft,%d,%d,%.3f,%.0f,%d%n",
                tc.id(), tc.depth(), tc.expected(), actual, dt / 1e6, actual * 1e9 / dt, bytes));
        }
        // Micro: generateLegal zero-alloc vs Board generateAllLegalMoves
        String[] microFens = {
            "start,rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            "kiwipete,r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
            "rook-pawn,8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"
        };
        sb.append("\n# micro_movegen: id,mode,iters,ns_per_op,bytes_per_op,legal_moves\n");
        int[] buf = new int[BitboardPosition.MAX_MOVES];
        LegalMoveGenerator lmg = new LegalMoveGenerator();
        int iters = 20_000;
        for (String entry : microFens) {
            String[] kv = entry.split(",", 2);
            BitboardPosition bb = BitboardPosition.fromFen(kv[1]);
            Board board = new Game(kv[1]).getBoard();
            long sink = 0;
            for (int i = 0; i < 5_000; i++) sink += bb.generateLegal(buf, 0);
            long b0 = bean.getThreadAllocatedBytes(tid);
            long t0 = System.nanoTime();
            for (int i = 0; i < iters; i++) sink += bb.generateLegal(buf, 0);
            long dt = System.nanoTime() - t0;
            long bytes = bean.getThreadAllocatedBytes(tid) - b0;
            sb.append(String.format(Locale.ROOT, "# %s,bitboard_genLegal,%d,%.1f,%.1f,%d%n",
                kv[0], iters, (double) dt / iters, (double) bytes / iters, bb.generateLegal(buf, 0)));

            for (int i = 0; i < 5_000; i++) sink += lmg.generateAllLegalMoves(board).size();
            b0 = bean.getThreadAllocatedBytes(tid);
            t0 = System.nanoTime();
            for (int i = 0; i < iters; i++) sink += lmg.generateAllLegalMoves(board).size();
            dt = System.nanoTime() - t0;
            bytes = bean.getThreadAllocatedBytes(tid) - b0;
            sb.append(String.format(Locale.ROOT, "# %s,charboard_genLegal_m2a,%d,%.1f,%.1f,%d%n",
                kv[0], iters, (double) dt / iters, (double) bytes / iters, lmg.generateAllLegalMoves(board).size()));
            if (sink == 0) System.err.println("impossible");
        }
        Files.writeString(out, sb.toString());
        System.out.print(sb);
    }
}
