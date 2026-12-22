import { describe, expect, it } from 'vitest';
import { getSearchSimulation, SEARCH_ALGO_OPTIONS } from './searchSim';

describe('deterministic educational search simulations', () => {
  it('provides step-by-step traces for all nine algorithms', () => {
    expect(SEARCH_ALGO_OPTIONS).toHaveLength(9);
    for (const opt of SEARCH_ALGO_OPTIONS) {
      const sim = getSearchSimulation(opt.id);
      expect(sim.nodes.length).toBeGreaterThanOrEqual(4);
      expect(sim.steps.length).toBeGreaterThanOrEqual(3);
    }
  });

  it('prunes strictly more branches in good-order alpha-beta than plain minimax', () => {
    const mm = getSearchSimulation('minimax');
    const ab = getSearchSimulation('alpha-beta');
    expect(mm.steps.at(-1)!.prunedCount).toBe(0);
    expect(ab.steps.at(-1)!.prunedCount).toBeGreaterThan(0);
  });
});
