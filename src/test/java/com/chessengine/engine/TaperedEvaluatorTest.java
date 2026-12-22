package com.chessengine.engine;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TaperedEvaluatorTest {
    @Test void startPositionIsBalancedAndSymmetric() {
        BitboardPosition start = BitboardPosition.startPosition();
        assertEquals(0, TaperedEvaluator.INSTANCE.evaluate(start));
    }

    @Test void rewardsPassedPawnBishopPairAndOpenFileRook() {
        BitboardPosition passed = BitboardPosition.fromFen("4k3/8/4P3/8/8/8/8/4K3 w - - 0 1");
        BitboardPosition blocked = BitboardPosition.fromFen("4k3/4p3/4P3/8/8/8/8/4K3 w - - 0 1");
        assertTrue(TaperedEvaluator.INSTANCE.evaluate(passed) > TaperedEvaluator.INSTANCE.evaluate(blocked) + 100);

        BitboardPosition twoBishops = BitboardPosition.fromFen("4k3/8/8/8/8/2BB4/8/4K3 w - - 0 1");
        BitboardPosition twoKnights = BitboardPosition.fromFen("4k3/8/8/8/8/2NN4/8/4K3 w - - 0 1");
        assertTrue(TaperedEvaluator.INSTANCE.evaluate(twoBishops) > TaperedEvaluator.INSTANCE.evaluate(twoKnights));

        BitboardPosition openRook = BitboardPosition.fromFen("4k3/8/8/8/8/8/3P4/R3K3 w - - 0 1");
        BitboardPosition closedRook = BitboardPosition.fromFen("4k3/8/8/8/8/8/P7/R3K3 w - - 0 1");
        assertTrue(TaperedEvaluator.INSTANCE.evaluate(openRook) > TaperedEvaluator.INSTANCE.evaluate(closedRook));
    }

    @Test void dampensOppositeColoredBishopEndgame() {
        // c2 (6+2=8, light) vs g1 (7+6=13, dark) = opposite-colored; vs h1 (7+7=14, light) = same-colored
        BitboardPosition opp = BitboardPosition.fromFen("4k3/4p3/4p3/8/8/8/2B5/4K1b1 w - - 0 1");
        BitboardPosition same = BitboardPosition.fromFen("4k3/4p3/4p3/8/8/8/2B5/4K2b w - - 0 1");
        assertTrue(Math.abs(TaperedEvaluator.INSTANCE.evaluate(opp)) < Math.abs(TaperedEvaluator.INSTANCE.evaluate(same)));
    }
}
