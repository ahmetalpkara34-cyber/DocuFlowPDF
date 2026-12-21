import { describe, expect, it } from '@jest/globals';
import { activityKcal, kcalFor } from '../lib/activities';
import { addDays, dayKey, diffDays, formatDayTitle } from '../lib/date';
import { fmtDec, fmtInt, normalizeTr, parseNum } from '../lib/format';
import { searchFoods } from '../lib/foodSearch';
import { FOODS } from '../data/foods';
import { bmr, computeTargets, goalProgress, makeMonthlyGoal, stepsToKcal, type Profile } from '../lib/nutrition';

const p: Profile = { name: 'Ayşe', sex: 'female', birthYear: 1996, heightCm: 165, weightKg: 70 };
const now = new Date(2026, 11, 21);

describe('format', () => {
  it('formats Turkish numbers', () => {
    expect(fmtInt(1250)).toBe('1.250');
    expect(fmtInt(-12500)).toBe('-12.500');
    expect(fmtDec(72.5)).toBe('72,5');
    expect(fmtDec(70)).toBe('70');
    expect(parseNum('72,4')).toBeCloseTo(72.4);
  });
  it('normalizes Turkish characters', () => {
    expect(normalizeTr('İSKENDER Çiğ Köfte')).toBe('iskender cig kofte');
    expect(normalizeTr('ŞIRA')).toBe('sira');
  });
});

describe('dates', () => {
  it('handles day keys', () => {
    expect(dayKey(new Date(2026, 0, 5))).toBe('2026-01-05');
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01');
    expect(diffDays('2026-02-27', '2026-03-01')).toBe(2);
    expect(formatDayTitle('2026-12-21', '2026-12-21')).toBe('Bugün');
    expect(formatDayTitle('2026-12-20', '2026-12-21')).toBe('Dün');
  });
});

describe('nutrition', () => {
  it('computes Mifflin-St Jeor BMR', () => {
    // 10*70 + 6.25*165 - 5*30 - 161 = 1420.25
    expect(bmr(p, now)).toBe(1420);
  });

  it('maintenance target is sedentary baseline', () => {
    const t = computeTargets(p, null, undefined, now);
    expect(t.baseline).toBe(Math.round(1420 * 1.2));
    expect(t.calories).toBe(1700);
    expect(t.dailyDelta).toBe(0);
    expect(t.waterMl).toBe(2250);
    expect(t.proteinG).toBeGreaterThan(90);
  });

  it('applies a monthly loss goal', () => {
    const goal = makeMonthlyGoal('2026-12-01', 70, 68);
    const t = computeTargets(p, goal, undefined, now);
    // 2 kg in 30 days = 513 kcal/day, but the floor (1420 BMR) caps it
    expect(t.calories).toBe(1420);
    expect(t.capped).toBe(true);
  });

  it('caps aggressive goals to a safe pace', () => {
    const m: Profile = { ...p, sex: 'male', weightKg: 100, heightCm: 185 };
    const goal = makeMonthlyGoal('2026-12-01', 100, 90); // 10 kg/month requested
    const t = computeTargets(m, goal, undefined, now);
    expect(t.capped).toBe(true);
    expect(t.dailyDelta).toBeLessThanOrEqual(Math.round((4 * 7700) / 30));
  });

  it('tracks goal progress', () => {
    const goal = makeMonthlyGoal('2026-12-01', 80, 77);
    const g = goalProgress(goal, 78.5, '2026-12-16');
    expect(g.percent).toBeCloseTo(50);
    expect(g.daysLeft).toBe(15);
    expect(g.onTrack).toBe(true);
    expect(g.achieved).toBe(false);
    expect(goalProgress(goal, 76.9, '2026-12-31').achieved).toBe(true);
  });

  it('estimates steps calories', () => {
    const k = stepsToKcal(10000, 70, 170);
    expect(k).toBeGreaterThan(180);
    expect(k).toBeLessThan(300);
  });
});

describe('activities', () => {
  it('computes net MET calories', () => {
    expect(activityKcal(6.5, 70, 60)).toBe(385);
    expect(kcalFor('basketball', 'moderate', 70, 30)).toBe(193);
    expect(kcalFor('walking', 'moderate', 80, 15)).toBe(50);
    expect(kcalFor('nope', 'moderate', 80, 15)).toBe(0);
  });
});

describe('food data', () => {
  it('has unique ids and sane values', () => {
    const ids = new Set(FOODS.map((f) => f.id));
    expect(ids.size).toBe(FOODS.length);
    for (const f of FOODS) {
      expect(f.kcal).toBeGreaterThanOrEqual(0);
      const macroKcal = f.protein * 4 + f.carbs * 4 + f.fat * 9;
      // alcohol has calories without macros
      if (!['bira', 'sarap', 'raki'].includes(f.id) && f.kcal > 40) {
        expect(Math.abs(macroKcal - f.kcal) / f.kcal).toBeLessThan(0.3);
      }
    }
  });

  it('searches with Turkish-insensitive matching', () => {
    expect(searchFoods('mercimek')[0].id).toBe('mercimek-corbasi');
    expect(searchFoods('cig kofte').map((f) => f.id)).toContain('cig-kofte-durum');
    expect(searchFoods('İSKENDER')[0].id).toBe('iskender');
    expect(searchFoods('zzzz')).toHaveLength(0);
  });
});
