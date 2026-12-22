#!/usr/bin/env python3
"""Seeded differential verification of PlySense BitboardPosition against
the independent reference library python-chess (installed in temp venv).
"""
import json
import pathlib
import subprocess
import sys

import chess

ROOT = pathlib.Path(__file__).resolve().parents[2]
JAVA_HOME = pathlib.Path("/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home")
SEED_FENS = [
    "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
    "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1",
    "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1",
    "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8",
    "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10",
    "k3r3/8/8/3pP3/8/8/8/4K3 w - d6 0 21",  # pinned en passant
    "r3k3/1P6/8/8/8/8/8/4K3 w q - 0 1",     # promotion + capture
]

JAVA_PROBE = r"""
import com.chessengine.engine.BitMove;
import com.chessengine.engine.BitboardPosition;
import java.util.Arrays;
import java.util.Random;

public class PyChessDiffProbe {
    public static void main(String[] args) {
        Random rng = new Random(0xC4E5510L);
        int[] buf = new int[BitboardPosition.MAX_MOVES];
        for (String fen : args) {
            BitboardPosition pos = BitboardPosition.fromFen(fen);
            for (int ply = 0; ply < 180; ply++) {
                int end = pos.generateLegal(buf, 0);
                String[] moves = new String[end];
                for (int i = 0; i < end; i++) moves[i] = BitMove.toUci(buf[i]);
                Arrays.sort(moves);
                System.out.println(pos.toFen()
                    + "\t" + pos.isInCheck()
                    + "\t" + String.join(",", moves));
                if (end == 0) break;
                int pick = buf[rng.nextInt(end)];
                if (!pos.makeMove(pick)) throw new AssertionError("Generated illegal move!");
            }
        }
    }
}
"""

def main():
    work = ROOT / "target" / "pychess-diff"
    work.mkdir(parents=True, exist_ok=True)
    java_file = work / "PyChessDiffProbe.java"
    java_file.write_text(JAVA_PROBE)
    cp = f"{ROOT / 'target/classes'}"
    subprocess.run([str(JAVA_HOME / "bin/javac"), "-cp", cp, "-d", str(work), str(java_file)], check=True)
    proc = subprocess.run(
        [str(JAVA_HOME / "bin/java"), "-cp", f"{work}:{cp}", "PyChessDiffProbe", *SEED_FENS],
        check=True, capture_output=True, text=True,
    )

    lines = [l for l in proc.stdout.splitlines() if l.strip()]
    mismatches = 0
    checks = 0
    ep_cases = 0
    promo_cases = 0
    castle_cases = 0
    checkmate_cases = 0
    stalemate_cases = 0

    for line in lines:
        fen, in_check_str, moves_str = line.split("\t")
        board = chess.Board(fen)
        expected_check = board.is_check()
        actual_check = (in_check_str == "true")
        expected_moves = sorted(m.uci() for m in board.legal_moves)
        actual_moves = sorted(m for m in moves_str.split(",") if m)

        if any(board.is_en_passant(chess.Move.from_uci(m)) for m in expected_moves):
            ep_cases += 1
        if any(len(m) == 5 for m in expected_moves):
            promo_cases += 1
        if any(board.is_castling(chess.Move.from_uci(m)) for m in expected_moves):
            castle_cases += 1
        if board.is_checkmate():
            checkmate_cases += 1
        if board.is_stalemate():
            stalemate_cases += 1

        if expected_check != actual_check or expected_moves != actual_moves:
            mismatches += 1
            print(f"MISMATCH at {fen}", file=sys.stderr)
            print(f"  check: expected={expected_check} actual={actual_check}", file=sys.stderr)
            print(f"  only_pychess={sorted(set(expected_moves) - set(actual_moves))}", file=sys.stderr)
            print(f"  only_plysense={sorted(set(actual_moves) - set(expected_moves))}", file=sys.stderr)
            if mismatches >= 5:
                break
        checks += 1

    report = {
        "reference": f"python-chess {chess.__version__}",
        "seed": "0xC4E5510",
        "seed_positions": len(SEED_FENS),
        "positions_checked": checks,
        "en_passant_positions": ep_cases,
        "promotion_positions": promo_cases,
        "castling_positions": castle_cases,
        "checkmate_positions": checkmate_cases,
        "stalemate_positions": stalemate_cases,
        "mismatches": mismatches,
        "status": "PASS" if mismatches == 0 else "FAIL",
    }
    out = ROOT / "docs" / "benchmarks" / "milestone-m10" / "python_chess_diff.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))
    if mismatches > 0:
        sys.exit(1)

if __name__ == "__main__":
    main()
