import { describe, expect, it } from '@jest/globals';

import { ACCESSORIES, applyTone, isUnlocked } from '../lib/avatar';
import { habitProgress } from '../lib/habits';
import { checkWaterGoal, computeTargets, longGoalProgress } from '../lib/nutrition';
import { summarizeDay } from '../lib/summary';

describe('water goal check', () => {
  it('reads litres and millilitres', () => {
    expect(checkWaterGoal(2.5)?.ml).toBe(2500);
    expect(checkWaterGoal(2500)?.ml).toBe(2500);
    expect(checkWaterGoal(2.5)?.note).toBeUndefined();
  });
  it('pulls extreme values into 1,5–5 L with a message', () => {
    const hi = checkWaterGoal(30)!;
    expect(hi.ml).toBe(5000);
    expect(hi.tone).toBe('high');
    expect(hi.note).toContain('30 L');
    expect(hi.note).toContain('5 L');
    const lo = checkWaterGoal(0.5)!;
    expect(lo.ml).toBe(1500);
    expect(lo.note).toContain('1,5 L');
    expect(checkWaterGoal(0)).toBeNull();
    expect(checkWaterGoal(NaN)).toBeNull();
  });
});

describe('long-term goal', () => {
  it('tracks percent, milestones and next monthly step', () => {
    const p = longGoalProgress({ startDay: '2026-01-01', startWeight: 90, targetWeight: 70 }, 80);
    expect(p.percent).toBe(50);
    expect(p.milestones).toEqual([25, 50]);
    expect(p.remainingKg).toBe(10);
    expect(p.monthsLeft).toBe(4);
    expect(p.nextMonthKg).toBe(-3);
    const g = longGoalProgress({ startDay: '2026-01-01', startWeight: 55, targetWeight: 60 }, 59);
    expect(g.nextMonthKg).toBe(1);
    expect(longGoalProgress({ startDay: '2026-01-01', startWeight: 90, targetWeight: 70 }, 69).achieved).toBe(true);
  });
});

describe('habits', () => {
  it('counts this week only', () => {
    const t = computeTargets({ name: '', sex: 'female', birthYear: 1990, heightCm: 165, weightKg: 70 }, null);
    const mk = (day: string, water: number) =>
      summarizeDay(day, { foods: [], water: [{ id: day, ml: water, time: `${day}T10:00:00` }], activities: [] }, t);
    // 2026-12-21 is a Monday
    const byDay = { '2026-12-20': mk('2026-12-20', 3000), '2026-12-21': mk('2026-12-21', 3000), '2026-12-22': mk('2026-12-22', 100) };
    const [w] = habitProgress({ activeDays: null, steps: null, waterDays: 3, proteinDays: null }, byDay, '2026-12-22');
    expect(w.done).toBe(1);
    expect(w.target).toBe(3);
    expect(w.complete).toBe(false);
  });
});

describe('avatar', () => {
  it('applies skin tones to people only', () => {
    expect(applyTone('👩', 3)).toBe('👩\u{1F3FD}');
    expect(applyTone('👩‍🦰', 1)).toBe('👩\u{1F3FB}\u200D🦰');
    expect(applyTone('🐱', 3)).toBe('🐱');
    expect(applyTone('👩', 0)).toBe('👩');
  });
  it('locks accessories by level and badge', () => {
    const crown = ACCESSORIES.find((a) => a.id === 'crown')!;
    const fire = ACCESSORIES.find((a) => a.id === 'fire')!;
    expect(isUnlocked(crown, 5, [])).toBe(false);
    expect(isUnlocked(crown, 6, [])).toBe(true);
    expect(isUnlocked(fire, 1, ['streak-7'])).toBe(true);
  });
});
