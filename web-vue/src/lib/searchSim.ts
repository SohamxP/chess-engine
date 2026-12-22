/**
 * Deterministic educational search tree simulations.
 * Clearly labeled as illustrative toy trees — NOT actual PlySense engine traces.
 */

export type SearchAlgoId =
  | 'minimax'
  | 'alpha-beta'
  | 'pvs'
  | 'move-ordering'
  | 'iterative-deepening'
  | 'aspiration'
  | 'lmr'
  | 'nmp'
  | 'quiescence';

export interface SimTreeNode {
  id: string;
  label: string;
  depth: number;
  x: number;
  y: number;
  parent?: string;
  children?: string[];
  staticValue?: number;
  noisy?: boolean;
}

export interface SimStep {
  activeNodeId: string;
  visitedIds: string[];
  prunedIds: string[];
  scores: Record<string, string>;
  bounds: Record<string, string>;
  pv: string[];
  note: string;
  visitedCount: number;
  prunedCount: number;
}

export interface SearchSimulation {
  id: SearchAlgoId;
  title: string;
  summary: string;
  engineLink: string;
  nodes: SimTreeNode[];
  steps: SimStep[];
}

const STANDARD_TREE: SimTreeNode[] = [
  { id: 'R', label: 'Root', depth: 0, x: 360, y: 38, children: ['A', 'B', 'C'] },
  { id: 'A', label: '1. e4', depth: 1, x: 140, y: 120, parent: 'R', children: ['A1', 'A2'] },
  { id: 'B', label: '1. d4', depth: 1, x: 360, y: 120, parent: 'R', children: ['B1', 'B2'] },
  { id: 'C', label: '1. c4', depth: 1, x: 580, y: 120, parent: 'R', children: ['C1', 'C2'] },
  { id: 'A1', label: '+3', depth: 2, x: 90, y: 208, parent: 'A', staticValue: 3 },
  { id: 'A2', label: '+5', depth: 2, x: 190, y: 208, parent: 'A', staticValue: 5 },
  { id: 'B1', label: '+2', depth: 2, x: 310, y: 208, parent: 'B', staticValue: 2 },
  { id: 'B2', label: '+9', depth: 2, x: 410, y: 208, parent: 'B', staticValue: 9 },
  { id: 'C1', label: '+1', depth: 2, x: 530, y: 208, parent: 'C', staticValue: 1 },
  { id: 'C2', label: '+4', depth: 2, x: 630, y: 208, parent: 'C', staticValue: 4 },
];

const POOR_ORDER_TREE: SimTreeNode[] = [
  { id: 'R', label: 'Root', depth: 0, x: 360, y: 38, children: ['C', 'B', 'A'] },
  { id: 'C', label: '1. c4', depth: 1, x: 140, y: 120, parent: 'R', children: ['C1', 'C2'] },
  { id: 'B', label: '1. d4', depth: 1, x: 360, y: 120, parent: 'R', children: ['B1', 'B2'] },
  { id: 'A', label: '1. e4', depth: 1, x: 580, y: 120, parent: 'R', children: ['A1', 'A2'] },
  { id: 'C1', label: '+4', depth: 2, x: 90, y: 208, parent: 'C', staticValue: 4 },
  { id: 'C2', label: '+1', depth: 2, x: 190, y: 208, parent: 'C', staticValue: 1 },
  { id: 'B1', label: '+9', depth: 2, x: 310, y: 208, parent: 'B', staticValue: 9 },
  { id: 'B2', label: '+2', depth: 2, x: 410, y: 208, parent: 'B', staticValue: 2 },
  { id: 'A1', label: '+5', depth: 2, x: 530, y: 208, parent: 'A', staticValue: 5 },
  { id: 'A2', label: '+3', depth: 2, x: 630, y: 208, parent: 'A', staticValue: 3 },
];

const Q_TREE: SimTreeNode[] = [
  { id: 'R', label: 'd=0', depth: 0, x: 360, y: 38, children: ['Q1', 'Q2'] },
  { id: 'Q1', label: 'Qxe5!', depth: 1, x: 220, y: 120, parent: 'R', noisy: true, children: ['Q1a'] },
  { id: 'Q2', label: 'Quiet', depth: 1, x: 500, y: 120, parent: 'R', staticValue: 1 },
  { id: 'Q1a', label: 'Rxe5', depth: 2, x: 220, y: 208, parent: 'Q1', noisy: true, staticValue: -6 },
];

function buildAlphaBetaSteps(nodes: SimTreeNode[], usePvs: boolean, label: string): SimStep[] {
  const byId = new Map(nodes.map((n) => [n.id, n]));
  const visited: string[] = [];
  const pruned: string[] = [];
  const scores: Record<string, string> = {};
  const bounds: Record<string, string> = {};
  const steps: SimStep[] = [];

  const push = (activeNodeId: string, note: string, pv: string[]) => {
    steps.push({
      activeNodeId,
      visitedIds: [...visited],
      prunedIds: [...pruned],
      scores: { ...scores },
      bounds: { ...bounds },
      pv: [...pv],
      note,
      visitedCount: visited.length,
      prunedCount: pruned.length,
    });
  };

  function negamax(id: string, alpha: number, beta: number, color: number): { val: number; pv: string[] } {
    const node = byId.get(id)!;
    visited.push(id);
    bounds[id] = `[${alpha === -Infinity ? '-∞' : alpha}, ${beta === Infinity ? '+∞' : beta}]`;
    if (!node.children || node.children.length === 0) {
      const val = color * (node.staticValue ?? 0);
      scores[id] = `${val >= 0 ? '+' : ''}${val}`;
      push(id, `Leaf ${node.label} evaluated from side-to-move perspective: ${scores[id]}.`, [id]);
      return { val, pv: [id] };
    }
    push(id, `${label}: enter ${node.label} with window ${bounds[id]}.`, [id]);

    let best = -Infinity;
    let bestPv: string[] = [id];
    for (let i = 0; i < node.children.length; i++) {
      const childId = node.children[i];
      let res: { val: number; pv: string[] };
      if (usePvs && i > 0 && alpha > -Infinity && beta < Infinity) {
        push(id, `PVS zero-window probe on ${childId} with [-${alpha + 1}, -${alpha}].`, bestPv);
        const scout = negamax(childId, -(alpha + 1), -alpha, -color);
        const sVal = -scout.val;
        if (sVal > alpha && sVal < beta) {
          push(id, `PVS probe failed high (${sVal}) inside window — re-search ${childId} with full window.`, bestPv);
          res = negamax(childId, -beta, -alpha, -color);
        } else {
          res = scout;
        }
      } else {
        res = negamax(childId, -beta, -alpha, -color);
      }
      const val = -res.val;
      if (val > best) {
        best = val;
        bestPv = [id, ...res.pv];
      }
      if (val > alpha) {
        alpha = val;
        bounds[id] = `[${alpha === -Infinity ? '-∞' : alpha}, ${beta === Infinity ? '+∞' : beta}]`;
      }
      scores[id] = `${best >= 0 ? '+' : ''}${best}`;
      if (alpha >= beta) {
        for (const rem of node.children.slice(i + 1)) pruned.push(rem);
        push(id, `Beta cutoff at ${node.label} (α=${alpha} ≥ β=${beta}). Pruned ${node.children.slice(i + 1).join(', ')}.`, bestPv);
        break;
      }
      push(id, `Back up ${val >= 0 ? '+' : ''}${val} from ${childId} to ${node.label}; best=${scores[id]}.`, bestPv);
    }
    return { val: best, pv: bestPv };
  }

  negamax(nodes[0].id, -Infinity, Infinity, 1);
  return steps;
}

function buildMinimaxSteps(): SimStep[] {
  const byId = new Map(STANDARD_TREE.map((n) => [n.id, n]));
  const visited: string[] = [];
  const scores: Record<string, string> = {};
  const bounds: Record<string, string> = {};
  const steps: SimStep[] = [];

  function run(id: string, maximizing: boolean): { val: number; pv: string[] } {
    const n = byId.get(id)!;
    visited.push(id);
    bounds[id] = maximizing ? 'MAX' : 'MIN';
    if (!n.children?.length) {
      const val = n.staticValue ?? 0;
      scores[id] = `${val >= 0 ? '+' : ''}${val}`;
      steps.push({
        activeNodeId: id, visitedIds: [...visited], prunedIds: [], scores: { ...scores }, bounds: { ...bounds },
        pv: [id], note: `Evaluate leaf ${n.label} directly (no pruning in plain minimax).`,
        visitedCount: visited.length, prunedCount: 0,
      });
      return { val, pv: [id] };
    }
    let best = maximizing ? -Infinity : Infinity;
    let pv: string[] = [id];
    for (const c of n.children) {
      const res = run(c, !maximizing);
      if ((maximizing && res.val > best) || (!maximizing && res.val < best)) {
        best = res.val;
        pv = [id, ...res.pv];
      }
      scores[id] = `${best >= 0 ? '+' : ''}${best}`;
      steps.push({
        activeNodeId: id, visitedIds: [...visited], prunedIds: [], scores: { ...scores }, bounds: { ...bounds },
        pv: [...pv], note: `${maximizing ? 'MAX' : 'MIN'} node ${n.label} updates best to ${scores[id]} after visiting ${c}.`,
        visitedCount: visited.length, prunedCount: 0,
      });
    }
    return { val: best, pv };
  }

  run('R', true);
  return steps;
}

export function getSearchSimulation(id: SearchAlgoId): SearchSimulation {
  if (id === 'minimax') {
    return {
      id,
      title: 'Minimax / Negamax (Unpruned Baseline)',
      summary: 'Visits every leaf unconditionally. Negamax folds MAX/MIN symmetry into one negated recursion.',
      engineLink: 'src/main/java/com/chessengine/engine/BitboardSearch.java',
      nodes: STANDARD_TREE,
      steps: buildMinimaxSteps(),
    };
  }
  if (id === 'alpha-beta') {
    return {
      id,
      title: 'Alpha-Beta Pruning',
      summary: 'Tracks lower bound α and upper bound β; cuts off remaining siblings whenever α ≥ β.',
      engineLink: 'src/main/java/com/chessengine/engine/BitboardSearch.java',
      nodes: STANDARD_TREE,
      steps: buildAlphaBetaSteps(STANDARD_TREE, false, 'Alpha-Beta'),
    };
  }
  if (id === 'pvs') {
    return {
      id,
      title: 'Principal Variation Search (PVS)',
      summary: 'Searches the first (likely best) move with a full window and probes siblings with a null window [α, α+1].',
      engineLink: 'src/main/java/com/chessengine/engine/BitboardSearch.java',
      nodes: STANDARD_TREE,
      steps: buildAlphaBetaSteps(STANDARD_TREE, true, 'PVS'),
    };
  }
  if (id === 'move-ordering') {
    return {
      id,
      title: 'Move Ordering Sensitivity (Poor vs Good Order)',
      summary: 'Same tree with weak moves ordered first: alpha-beta must visit more nodes before finding the best defense.',
      engineLink: 'src/main/java/com/chessengine/engine/BitboardSearch.java',
      nodes: POOR_ORDER_TREE,
      steps: buildAlphaBetaSteps(POOR_ORDER_TREE, false, 'Poor-Order αβ'),
    };
  }
  if (id === 'iterative-deepening') {
    return {
      id,
      title: 'Iterative Deepening (Depth 1 → 2 → 3)',
      summary: 'Searches shallow depths first to populate TT & PV move ordering and enable safe time/cancel exits.',
      engineLink: 'src/main/java/com/chessengine/engine/BitboardSearch.java',
      nodes: STANDARD_TREE,
      steps: [
        { activeNodeId: 'R', visitedIds: ['R', 'A', 'B', 'C'], prunedIds: [], scores: { A: '+3', B: '+2', C: '+1', R: '+3' }, bounds: { R: 'd=1' }, pv: ['R', 'A'], note: 'Iteration d=1 completes quickly: stores TT best move 1. e4 for root ordering.', visitedCount: 4, prunedCount: 0 },
        { activeNodeId: 'A', visitedIds: ['R', 'A', 'A1', 'A2'], prunedIds: [], scores: { A1: '+3', A2: '+5', A: '+3' }, bounds: { R: 'd=2' }, pv: ['R', 'A', 'A1'], note: 'Iteration d=2 tries PV move 1. e4 FIRST — establishes strong lower bound α=+3 immediately.', visitedCount: 4, prunedCount: 0 },
        { activeNodeId: 'B', visitedIds: ['R', 'A', 'A1', 'A2', 'B', 'B1'], prunedIds: ['B2'], scores: { A: '+3', B1: '+2', B: '≤+2' }, bounds: { R: '[+3, +∞)' }, pv: ['R', 'A', 'A1'], note: 'Because d=1 ordered 1. e4 first, 1. d4 refutes at B1 (+2 < α=+3) and prunes B2 immediately!', visitedCount: 6, prunedCount: 1 },
        { activeNodeId: 'R', visitedIds: ['R', 'A', 'A1', 'A2', 'B', 'B1', 'C', 'C1'], prunedIds: ['B2', 'C2'], scores: { R: '+3', A: '+3', B: '≤+2', C: '≤+1' }, bounds: { R: 'd=2 done' }, pv: ['R', 'A', 'A1'], note: 'Iteration d=2 finishes visiting 8 nodes instead of 10, ready for d=3 or deadline stop.', visitedCount: 8, prunedCount: 2 },
      ],
    };
  }
  if (id === 'aspiration') {
    return {
      id,
      title: 'Aspiration Windows',
      summary: 'Starts each iteration with a narrow window around the previous score; widens only on fail-low or fail-high.',
      engineLink: 'src/main/java/com/chessengine/engine/BitboardSearch.java',
      nodes: STANDARD_TREE,
      steps: [
        { activeNodeId: 'R', visitedIds: ['R'], prunedIds: [], scores: { R: 'prev +3' }, bounds: { R: '[+2, +4]' }, pv: ['R'], note: 'Previous depth scored +3. Try narrow aspiration window [3-1, 3+1] = [+2, +4].', visitedCount: 1, prunedCount: 0 },
        { activeNodeId: 'A', visitedIds: ['R', 'A', 'A1'], prunedIds: ['A2'], scores: { A1: '+3', A: '+3' }, bounds: { R: '[+3, +4]' }, pv: ['R', 'A', 'A1'], note: 'Result +3 fits cleanly inside [+2, +4] — tighter β=+4 enables extra cutoffs.', visitedCount: 3, prunedCount: 1 },
        { activeNodeId: 'B', visitedIds: ['R', 'A', 'A1', 'B', 'B1'], prunedIds: ['A2', 'B2'], scores: { B1: '+2', B: '≤+2' }, bounds: { R: '[+3, +4]' }, pv: ['R', 'A', 'A1'], note: 'If a move ever returned +5 ≥ β=+4 (fail-high), search would double δ and re-search.', visitedCount: 5, prunedCount: 2 },
        { activeNodeId: 'R', visitedIds: ['R', 'A', 'A1', 'B', 'B1', 'C', 'C1'], prunedIds: ['A2', 'B2', 'C2'], scores: { R: '+3' }, bounds: { R: 'EXACT +3' }, pv: ['R', 'A', 'A1'], note: 'Exact score +3 confirmed without re-search because it stayed inside [+2, +4].', visitedCount: 7, prunedCount: 3 },
      ],
    };
  }
  if (id === 'lmr') {
    return {
      id,
      title: 'Late Move Reductions (LMR)',
      summary: 'Searches quiet late moves at reduced depth first; re-searches at full depth only if they beat α.',
      engineLink: 'src/main/java/com/chessengine/engine/BitboardSearch.java',
      nodes: STANDARD_TREE,
      steps: [
        { activeNodeId: 'A', visitedIds: ['R', 'A', 'A1', 'A2'], prunedIds: [], scores: { A: '+3' }, bounds: { R: 'full depth' }, pv: ['R', 'A', 'A1'], note: 'First move 1. e4 searched at full depth d — establishes α=+3.', visitedCount: 4, prunedCount: 0 },
        { activeNodeId: 'B', visitedIds: ['R', 'A', 'A1', 'A2', 'B'], prunedIds: ['B2'], scores: { B: '+2' }, bounds: { B: 'reduced d-1' }, pv: ['R', 'A', 'A1'], note: 'Quiet late move 1. d4 reduced by 1 ply (d-1). Fails low (+2 ≤ α=+3) — no re-search needed!', visitedCount: 5, prunedCount: 1 },
        { activeNodeId: 'C', visitedIds: ['R', 'A', 'A1', 'A2', 'B', 'C'], prunedIds: ['B2', 'C2'], scores: { C: '+1', R: '+3' }, bounds: { C: 'reduced d-1' }, pv: ['R', 'A', 'A1'], note: 'Quiet late move 1. c4 also fails low at d-1. Huge tree reduction with safety re-search on surprises.', visitedCount: 6, prunedCount: 2 },
      ],
    };
  }
  if (id === 'nmp') {
    return {
      id,
      title: 'Null-Move Pruning (NMP)',
      summary: 'Passes the turn to check if position is still ≥ β after reduced depth; guarded against check and pawn-only zugzwang.',
      engineLink: 'src/main/java/com/chessengine/engine/BitboardSearch.java',
      nodes: STANDARD_TREE,
      steps: [
        { activeNodeId: 'R', visitedIds: ['R'], prunedIds: [], scores: {}, bounds: { R: 'β=+2, pass' }, pv: ['R'], note: 'Not in check and has non-pawn material (zugzwang guard passes). Try null move (pass turn).', visitedCount: 1, prunedCount: 0 },
        { activeNodeId: 'A', visitedIds: ['R', 'A'], prunedIds: [], scores: { A: '+4' }, bounds: { A: 'R=2 reduced' }, pv: ['R'], note: 'Even giving opponent a free move, reduced search returns +4 ≥ β=+2.', visitedCount: 2, prunedCount: 0 },
        { activeNodeId: 'R', visitedIds: ['R', 'A'], prunedIds: ['B', 'C', 'B1', 'B2', 'C1', 'C2'], scores: { R: '≥+2' }, bounds: { R: 'NMP cutoff' }, pv: ['R'], note: 'Beta cutoff! M10 audit fixed irreversiblePly reset on makeNullMove() so repetition checks never cross a null move.', visitedCount: 2, prunedCount: 6 },
      ],
    };
  }
  return {
    id: 'quiescence',
    title: 'Quiescence Search (Horizon Effect Guard)',
    summary: 'At depth 0, extends captures/checks so the engine never stops mid-exchange and thinks hanging a queen won a pawn.',
    engineLink: 'src/main/java/com/chessengine/engine/BitboardSearch.java',
    nodes: Q_TREE,
    steps: [
      { activeNodeId: 'R', visitedIds: ['R'], prunedIds: [], scores: {}, bounds: { R: 'd=0 -> Q' }, pv: ['R'], note: 'Static eval at depth 0 stops blindly. Entering Q-search checks tactical captures.', visitedCount: 1, prunedCount: 0 },
      { activeNodeId: 'Q1', visitedIds: ['R', 'Q1'], prunedIds: [], scores: { Q1: 'naive +3' }, bounds: { Q1: 'capture' }, pv: ['R', 'Q1'], note: 'Qxe5 grabs a pawn (+3 if stopped naively!), but Q-search MUST keep searching recaptures.', visitedCount: 2, prunedCount: 0 },
      { activeNodeId: 'Q1a', visitedIds: ['R', 'Q1', 'Q1a'], prunedIds: [], scores: { Q1a: '-6', Q1: '-6' }, bounds: { Q1a: 'recapture' }, pv: ['R', 'Q1', 'Q1a'], note: 'Rxe5 recaptures the queen! True tactical score is -6 (losing), not +3.', visitedCount: 3, prunedCount: 0 },
      { activeNodeId: 'Q2', visitedIds: ['R', 'Q1', 'Q1a', 'Q2'], prunedIds: [], scores: { Q2: '+1', R: '+1' }, bounds: { R: 'stand pat' }, pv: ['R', 'Q2'], note: 'Engine chooses quiet stand-pat line (+1) instead of blundering the queen. Lazy SEE prunes losing captures.', visitedCount: 4, prunedCount: 0 },
    ],
  };
}

export const SEARCH_ALGO_OPTIONS: { id: SearchAlgoId; label: string }[] = [
  { id: 'alpha-beta', label: 'Alpha-Beta' },
  { id: 'minimax', label: 'Minimax / Negamax' },
  { id: 'pvs', label: 'PVS' },
  { id: 'move-ordering', label: 'Move Ordering' },
  { id: 'iterative-deepening', label: 'Iterative Deepening' },
  { id: 'aspiration', label: 'Aspiration Windows' },
  { id: 'lmr', label: 'Late Move Reductions' },
  { id: 'nmp', label: 'Null-Move Pruning' },
  { id: 'quiescence', label: 'Quiescence Search' },
];
