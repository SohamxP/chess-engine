/**
 * Exact JavaScript BigInt mirror of PlySense's Java BitboardPosition, BitMove,
 * and Zobrist hashing conventions:
 *   sq = (row << 3) | col, where 0 = a8, 7 = h8, 56 = a1, 63 = h1.
 *   piece indices: 0..5 = P,N,B,R,Q,K; 6..11 = p,n,b,r,q,k.
 */

export const PIECE_CHARS = ['P', 'N', 'B', 'R', 'Q', 'K', 'p', 'n', 'b', 'r', 'q', 'k'] as const;
export const PIECE_LABELS = [
  'White Pawn',
  'White Knight',
  'White Bishop',
  'White Rook',
  'White Queen',
  'White King',
  'Black Pawn',
  'Black Knight',
  'Black Bishop',
  'Black Rook',
  'Black Queen',
  'Black King',
] as const;

export const MASK64 = 0xffffffffffffffffn;
export const ZOBRIST_SEED = 0x506c7953656e7365n; // "PlySense"

function splitMix64(z: bigint): bigint {
  z = (z + 0x9e3779b97f4a7c15n) & MASK64;
  z = (((z ^ (z >> 30n)) * 0xbf58476d1ce4e5b9n) & MASK64);
  z = (((z ^ (z >> 27n)) * 0x94d049bb133111ebn) & MASK64);
  return (z ^ (z >> 31n)) & MASK64;
}

interface ZobristTables {
  piece: bigint[][];
  side: bigint;
  castling: bigint[];
  epFile: bigint[];
}

let cachedZobrist: ZobristTables | null = null;

export function getZobristTables(): ZobristTables {
  if (cachedZobrist) return cachedZobrist;
  let state = ZOBRIST_SEED;
  const piece: bigint[][] = [];
  for (let p = 0; p < 12; p++) {
    const row: bigint[] = [];
    for (let sq = 0; sq < 64; sq++) {
      state = splitMix64(state);
      row.push(state);
    }
    piece.push(row);
  }
  state = splitMix64(state);
  const side = state;
  const castling: bigint[] = [];
  for (let m = 0; m < 16; m++) {
    state = splitMix64(state);
    castling.push(state);
  }
  const epFile: bigint[] = [];
  for (let f = 0; f < 8; f++) {
    state = splitMix64(state);
    epFile.push(state);
  }
  cachedZobrist = { piece, side, castling, epFile };
  return cachedZobrist;
}

export function squareToIndex(sq: string): number {
  const file = sq.charCodeAt(0) - 97; // a=0..h=7
  const rank = Number(sq[1]); // 1..8
  const row = 8 - rank; // rank 8 -> row 0
  return (row << 3) | file;
}

export function indexToSquare(idx: number): string {
  const row = idx >> 3;
  const col = idx & 7;
  return String.fromCharCode(97 + col) + String(8 - row);
}

export function pieceIndex(ch: string): number {
  return PIECE_CHARS.indexOf(ch as (typeof PIECE_CHARS)[number]);
}

export interface ParsedBitboards {
  pieces: bigint[];
  whiteOcc: bigint;
  blackOcc: bigint;
  allOcc: bigint;
  whiteToMove: boolean;
  castling: number;
  epSquare: number;
  zobristHash: bigint;
}

export function parseFenToBitboards(fen: string): ParsedBitboards {
  const parts = fen.trim().split(/\s+/);
  const placement = parts[0] ?? '';
  const pieces = new Array<bigint>(12).fill(0n);
  let whiteOcc = 0n;
  let blackOcc = 0n;
  const tables = getZobristTables();
  let hash = 0n;

  const ranks = placement.split('/');
  for (let r = 0; r < 8 && r < ranks.length; r++) {
    let c = 0;
    for (const ch of ranks[r]) {
      if (ch >= '1' && ch <= '8') {
        c += Number(ch);
      } else {
        const p = pieceIndex(ch);
        if (p >= 0 && c < 8) {
          const sq = (r << 3) | c;
          const bit = 1n << BigInt(sq);
          pieces[p] |= bit;
          if (p < 6) whiteOcc |= bit;
          else blackOcc |= bit;
          hash ^= tables.piece[p][sq];
          c += 1;
        }
      }
    }
  }

  const whiteToMove = parts[1] !== 'b';
  if (whiteToMove) hash ^= tables.side;

  const castleStr = parts[2] ?? '-';
  let castling = 0;
  if (castleStr.includes('K')) castling |= 1;
  if (castleStr.includes('Q')) castling |= 2;
  if (castleStr.includes('k')) castling |= 4;
  if (castleStr.includes('q')) castling |= 8;
  hash ^= tables.castling[castling];

  const epStr = parts[3] ?? '-';
  let epSquare = -1;
  if (/^[a-h][1-8]$/.test(epStr)) {
    epSquare = squareToIndex(epStr);
    hash ^= tables.epFile[epSquare & 7];
  }

  return {
    pieces,
    whiteOcc,
    blackOcc,
    allOcc: whiteOcc | blackOcc,
    whiteToMove,
    castling,
    epSquare,
    zobristHash: hash & MASK64,
  };
}

export function popcount64(bb: bigint): number {
  let x = bb & MASK64;
  let count = 0;
  while (x !== 0n) {
    x &= x - 1n;
    count += 1;
  }
  return count;
}

export function formatHex64(bb: bigint): string {
  return '0x' + (bb & MASK64).toString(16).toUpperCase().padStart(16, '0');
}

export function bitIsSet(bb: bigint, sqIdx: number): boolean {
  return ((bb >> BigInt(sqIdx)) & 1n) === 1n;
}

export function computeAttackMask(
  pieceType: 'N' | 'K' | 'P' | 'p' | 'B' | 'R' | 'Q',
  sqIdx: number,
  allOcc: bigint,
): bigint {
  const row = sqIdx >> 3;
  const col = sqIdx & 7;
  let mask = 0n;

  const set = (r: number, c: number) => {
    if (r >= 0 && r < 8 && c >= 0 && c < 8) {
      mask |= 1n << BigInt((r << 3) | c);
    }
  };

  const ray = (dr: number, dc: number) => {
    let r = row + dr;
    let c = col + dc;
    while (r >= 0 && r < 8 && c >= 0 && c < 8) {
      const idx = (r << 3) | c;
      mask |= 1n << BigInt(idx);
      if ((allOcc & (1n << BigInt(idx))) !== 0n) break;
      r += dr;
      c += dc;
    }
  };

  if (pieceType === 'N') {
    for (const [dr, dc] of [[-2, -1], [-2, 1], [-1, -2], [-1, 2], [1, -2], [1, 2], [2, -1], [2, 1]]) {
      set(row + dr, col + dc);
    }
  } else if (pieceType === 'K') {
    for (const dr of [-1, 0, 1]) {
      for (const dc of [-1, 0, 1]) {
        if (dr !== 0 || dc !== 0) set(row + dr, col + dc);
      }
    }
  } else if (pieceType === 'P') {
    set(row - 1, col - 1);
    set(row - 1, col + 1);
  } else if (pieceType === 'p') {
    set(row + 1, col - 1);
    set(row + 1, col + 1);
  } else if (pieceType === 'B') {
    ray(-1, -1); ray(-1, 1); ray(1, -1); ray(1, 1);
  } else if (pieceType === 'R') {
    ray(-1, 0); ray(1, 0); ray(0, -1); ray(0, 1);
  } else if (pieceType === 'Q') {
    ray(-1, -1); ray(-1, 1); ray(1, -1); ray(1, 1);
    ray(-1, 0); ray(1, 0); ray(0, -1); ray(0, 1);
  }

  return mask;
}

/** Exact mirror of Java BitMove.encode (32-bit packed integer). */
export function encodeBitMove(
  from: number,
  to: number,
  piece: number,
  captured: number,
  promo: number,
  flags: number,
): number {
  return (from & 0x3f)
    | ((to & 0x3f) << 6)
    | ((piece & 0xf) << 12)
    | ((captured & 0xf) << 16)
    | ((promo & 0x7) << 20)
    | ((flags & 0xf) << 23);
}

export function decodeBitMove(encoded: number) {
  return {
    from: encoded & 0x3f,
    to: (encoded >>> 6) & 0x3f,
    piece: (encoded >>> 12) & 0xf,
    captured: (encoded >>> 16) & 0xf,
    promo: (encoded >>> 20) & 0x7,
    flags: (encoded >>> 23) & 0xf,
  };
}
