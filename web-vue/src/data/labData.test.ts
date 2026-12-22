import { describe, expect, it } from 'vitest';
import { computeHeadlineEvidence, labDataset } from './labData';

describe('canonical lab datasets', () => {
  it('loads recorded Apple M4 M1–M10 provenance without fabrication', () => {
    expect(labDataset.schema_version).toBe('1.0');
    expect(labDataset.provenance).toBe('local_apple_m4_verified_only');
    expect(labDataset.search_ablation_depth4.length).toBeGreaterThanOrEqual(6);
    expect(labDataset.parallel_scaling_m5.map((r) => r.threads)).toEqual([1, 2, 4, 8]);
  });

  it('derives headline evidence matching recorded M4 and M10 artifacts', () => {
    const h = computeHeadlineEvidence();
    expect(h.medianSpeedupX).toBeGreaterThan(35);
    expect(h.medianSpeedupX).toBeLessThan(42);
    expect(h.m4ReductionPct).toBeCloseTo(99.7456, 2);
    expect(h.pyChecked).toBe(1310);
    expect(h.pyMismatches).toBe(0);
    expect(h.holdoutGames).toBe(24);
    expect(h.holdoutWins).toBe(22);
    expect(h.holdoutDraws).toBe(1);
    expect(h.holdoutLosses).toBe(1);
  });
});
