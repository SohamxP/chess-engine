import { describe, expect, it } from 'vitest';
import {
  computeAttackMask,
  decodeBitMove,
  encodeBitMove,
  parseFenToBitboards,
  popcount64,
  squareToIndex,
  indexToSquare,
} from './bitboard';

describe('bitboard mirror matching Java engine conventions', () => {
  it('uses row-major top-down indexing (0 = a8, 63 = h1)', () => {
    expect(squareToIndex('a8')).toBe(0);
    expect(squareToIndex('h8')).toBe(7);
    expect(squareToIndex('e4')).toBe(36);
    expect(squareToIndex('a1')).toBe(56);
    expect(squareToIndex('h1')).toBe(63);
    expect(indexToSquare(36)).toBe('e4');
  });

  it('parses starting position occupancy and piece counts accurately', () => {
    const start = parseFenToBitboards('rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1');
    expect(popcount64(start.whiteOcc)).toBe(16);
    expect(popcount64(start.blackOcc)).toBe(16);
    expect(popcount64(start.allOcc)).toBe(32);
    expect(popcount64(start.pieces[0])).toBe(8); // WP
    expect(popcount64(start.pieces[1])).toBe(2); // WN
    expect(popcount64(start.pieces[5])).toBe(1); // WK
    expect(start.zobristHash).not.toBe(0n);
  });

  it('round-trips 32-bit BitMove encoding identically to Java BitMove', () => {
    const encoded = encodeBitMove(squareToIndex('e2'), squareToIndex('e4'), 0, 15, 0, 4);
    const decoded = decodeBitMove(encoded);
    expect(decoded.from).toBe(52);
    expect(decoded.to).toBe(36);
    expect(decoded.piece).toBe(0);
    expect(decoded.captured).toBe(15);
    expect(decoded.promo).toBe(0);
    expect(decoded.flags).toBe(4); // DOUBLE_PUSH
  });

  it('computes knight and sliding attack masks honoring blockers', () => {
    const start = parseFenToBitboards('rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1');
    expect(popcount64(computeAttackMask('N', squareToIndex('e4'), start.allOcc))).toBe(8);
    // Rook on a1 blocked by a2 pawn and b1 knight
    expect(popcount64(computeAttackMask('R', squareToIndex('a1'), start.allOcc))).toBe(2);
    // Empty board rook from e4 hits 14 squares
    expect(popcount64(computeAttackMask('R', squareToIndex('e4'), 0n))).toBe(14);
  });
});
