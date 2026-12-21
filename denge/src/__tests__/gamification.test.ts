import { describe, expect, it } from '@jest/globals';
import { buildHealthDay, isWearable, resolveBurned } from '../lib/burned';
import { BADGES, computeStreak, computeXp, earnedBadgeIds, levelFor, plotFor, type Stats } from '../lib/gamification';
import { generateLocalPlan, swapMeal } from '../lib/mealPlanner';
import { DEFAULT_REMINDERS, planNotifications } from '../lib/notificationPlan';
import { computeTargets } from '../lib/nutrition';
import { summarizeDay } from '../lib/summary';
import type { DayLog, ManualActivity } from '../lib/types';

const days = (list: string[]) => new Set(list);

describe('streak', () => {
  it('counts consecutive days and keeps today open', () => {
    const s = computeStreak(days(['2026-12-18', '2026-12-19', '2026-12-20']), '2026-12-21');
    expect(s.current).toBe(3);
    expect(s.todayDone).toBe(false);
    const s2 = computeStreak(days(['2026-12-19', '2026-12-20', '2026-12-21']), '2026-12-21');
    expect(s2.current).toBe(3);
    expect(s2.todayDone).toBe(true);
  });

  it('breaks after a missed day without freezes', () => {
    const s = computeStreak(days(['2026-12-15', '2026-12-16', '2026-12-18']), '2026-12-18');
    expect(s.current).toBe(1);
    expect(s.best).toBe(2);
  });

  it('earns a freeze every 7 days and uses it on a missed day', () => {
    const list = ['2026-12-01', '2026-12-02', '2026-12-03', '2026-12-04', '2026-12-05', '2026-12-06', '2026-12-07', '2026-12-09'];
    const s = computeStreak(days(list), '2026-12-09');
    expect(s.frozenDays).toEqual(['2026-12-08']);
    expect(s.current).toBe(8);
    expect(s.freezes).toBe(0);
  });
});

describe('levels & badges', () => {
  it('maps xp to levels', () => {
    expect(levelFor(0).level).toBe(1);
    expect(levelFor(120).title).toBe('Filiz');
    expect(levelFor(99999).next).toBeNull();
    expect(levelFor(175).progress).toBeCloseTo(0.5);
  });

  it('has unique badge ids and evaluates them', () => {
    expect(new Set(BADGES.map((b) => b.id)).size).toBe(BADGES.length);
    const stats: Stats = {
      daysLogged: 1, bestStreak: 7, currentStreak: 7, photos: 0, barcodes: 1, planMeals: 0, waterGoalDays: 0,
      perfectDays: 0, proteinDays: 0, activityDays: 0, maxBurned: 0, maxSteps: 0, earlyBreakfasts: 0,
      distinctProduce: 0, weekendsComplete: 0, kgLost: 0, goalsAchieved: 0, healthConnected: false, remindersOn: true,
    };
    const ids = earnedBadgeIds(stats);
    expect(ids).toEqual(expect.arrayContaining(['first-log', 'streak-3', 'streak-7', 'barcode-1', 'reminders']));
    expect(ids).not.toContain('streak-14');
  });
});

const profile = { name: 'A', sex: 'male' as const, birthYear: 1990, heightCm: 180, weightKg: 80 };
const targets = computeTargets(profile, null, 2500, new Date(2026, 11, 21));

const act = (kcal: number, countWithDevice = false): ManualActivity => ({
  id: 'a', activityId: 'basketball', name: 'Basketbol', emoji: '🏀', minutes: 30, intensity: 'moderate', kcal, countWithDevice, time: '',
});

describe('burned calories priority', () => {
  it('prefers watch over phone data', () => {
    const h = buildHealthDay({
      active: [
        { kcal: 200, origin: 'com.sec.android.app.shealth', deviceType: 2 },
        { kcal: 350, origin: 'com.sec.android.app.shealth', deviceType: 1, deviceModel: 'Galaxy Watch7' },
      ],
      steps: 8000, workouts: [], weightKg: 80, heightCm: 180, bmr: 1780, dayFraction: 1,
    });
    expect(h.activeSource).toBe('watch');
    expect(h.activeKcal).toBe(350);
    expect(h.sourceName).toBe('Galaxy Watch7');
  });

  it('detects Apple Watch by product type and does not double count origins', () => {
    expect(isWearable({ kcal: 1, productType: 'Watch7,1' })).toBe(true);
    expect(isWearable({ kcal: 1, productType: 'iPhone16,2', origin: 'com.apple.health.123' })).toBe(false);
    const h = buildHealthDay({
      active: [
        { kcal: 300, origin: 'com.xiaomi.wearable' },
        { kcal: 280, origin: 'com.huami.watch.hmwatchmanager' },
      ],
      steps: 0, workouts: [], weightKg: 80, heightCm: 180, bmr: 1780, dayFraction: 1,
    });
    expect(h.activeKcal).toBe(300);
  });

  it('falls back to steps when no calorie data exists', () => {
    const h = buildHealthDay({ active: [], steps: 10000, workouts: [], weightKg: 80, heightCm: 180, bmr: 1780, dayFraction: 0.5 });
    expect(h.activeSource).toBe('phone');
    expect(h.fromSteps).toBe(true);
    expect(h.activeKcal).toBeGreaterThan(200);
  });

  it('uses total calories minus resting energy when only totals exist', () => {
    const h = buildHealthDay({
      active: [], total: [{ kcal: 2400, origin: 'com.huawei.health' }], steps: 0, workouts: [],
      weightKg: 80, heightCm: 180, bmr: 1800, dayFraction: 1,
    });
    expect(h.activeKcal).toBe(600);
  });

  it('uses manual entries only without device data, or when flagged', () => {
    expect(resolveBurned(undefined, [act(200)]).total).toBe(200);
    expect(resolveBurned(undefined, [act(200)]).source).toBe('manual');
    const health = buildHealthDay({ active: [{ kcal: 400, deviceType: 1, deviceModel: 'Pixel Watch 3' }], steps: 0, workouts: [], weightKg: 80, heightCm: 180, bmr: 1780, dayFraction: 1 });
    expect(resolveBurned(health, [act(200)]).total).toBe(400);
    expect(resolveBurned(health, [act(200, true)]).total).toBe(600);
  });
});

describe('day summary', () => {
  it('computes budget and perfect day', () => {
    const log: DayLog = {
      foods: [{ id: '1', meal: 'lunch', name: 'x', portion: '', source: 'photo', time: new Date(2026, 11, 21, 13).toISOString(), kcal: targets.calories + 150, protein: 150, carbs: 200, fat: 60 }],
      water: [{ id: 'w', ml: 2500, time: '' }],
      activities: [act(200)],
    };
    const s = summarizeDay('2026-12-21', log, targets);
    expect(s.budget).toBe(targets.calories + 200);
    expect(s.remaining).toBe(50);
    expect(s.perfect).toBe(true);
    expect(s.photoCount).toBe(1);
    const half = summarizeDay('2026-12-21', log, targets, 50);
    expect(half.budget).toBe(targets.calories + 100);
  });

  it('garden plots reflect day quality', () => {
    const streak = computeStreak(days(['2026-12-20']), '2026-12-21');
    const s = summarizeDay('2026-12-20', { foods: [{ id: '1', meal: 'lunch', name: 'x', portion: '', source: 'search', time: '', kcal: 100, protein: 1, carbs: 1, fat: 1 }], water: [], activities: [] }, targets);
    expect(plotFor('2026-12-20', '2026-12-21', s, streak)).toBe('sprout');
    expect(plotFor('2026-12-19', '2026-12-21', undefined, streak)).toBe('empty');
    expect(plotFor('2026-12-22', '2026-12-21', undefined, streak)).toBe('future');
    expect(computeXp([s], 2)).toBe(110);
  });
});

describe('local meal planner', () => {
  it('builds plans near the calorie target', () => {
    const plan = generateLocalPlan(1800, { vegetarian: false, vegan: false, glutenFree: false, lactoseFree: false, dislikes: '' }, 7, 42);
    expect(plan.days).toHaveLength(7);
    for (const d of plan.days) {
      expect(d.meals).toHaveLength(4);
      expect(d.total.kcal).toBeGreaterThan(1800 * 0.75);
      expect(d.total.kcal).toBeLessThan(1800 * 1.25);
    }
  });

  it('respects vegan and dislikes', () => {
    const plan = generateLocalPlan(2000, { vegetarian: false, vegan: true, glutenFree: false, lactoseFree: false, dislikes: 'nohut sevmem' }, 3, 7);
    const names = plan.days.flatMap((d) => d.meals.flatMap((m) => m.items.map((i) => i.foodId)));
    expect(names).not.toContain('izgara-tavuk');
    expect(names).not.toContain('humus');
    expect(names).not.toContain('yogurt');
  });

  it('swaps a single meal', () => {
    const plan = generateLocalPlan(2000, { vegetarian: false, vegan: false, glutenFree: false, lactoseFree: false, dislikes: '' }, 1, 3);
    const before = plan.days[0].meals.find((m) => m.meal === 'dinner')!.templateId;
    const after = swapMeal(plan, 0, 'dinner', { vegetarian: false, vegan: false, glutenFree: false, lactoseFree: false, dislikes: '' }, 9);
    expect(after.days[0].meals.find((m) => m.meal === 'dinner')!.templateId).not.toBe(before);
  });
});

describe('notification planning', () => {
  const ctx = { now: new Date(2026, 11, 21, 12, 0), todayWaterMl: 0, waterGoalMl: 2000, todayLogged: false, mealsLoggedToday: [], streak: 5 };

  it('schedules only future reminders and a comeback note', () => {
    const list = planNotifications(DEFAULT_REMINDERS, ctx, 2);
    expect(list.every((n) => n.date > ctx.now)).toBe(true);
    expect(list.some((n) => n.id === 'meal-0-breakfast')).toBe(false);
    expect(list.some((n) => n.id === 'meal-0-lunch')).toBe(true);
    expect(list.find((n) => n.id === 'streak-0')?.title).toContain('5 günlük');
    expect(list[list.length - 1].id).toBe('comeback');
  });

  it('skips today water reminders once the goal is met and streak reminder once logged', () => {
    const list = planNotifications(DEFAULT_REMINDERS, { ...ctx, todayWaterMl: 2000, todayLogged: true, mealsLoggedToday: ['lunch'] }, 2);
    expect(list.some((n) => n.id.startsWith('water-0-'))).toBe(false);
    expect(list.some((n) => n.id.startsWith('water-1-'))).toBe(true);
    expect(list.some((n) => n.id === 'streak-0')).toBe(false);
    expect(list.some((n) => n.id === 'meal-0-lunch')).toBe(false);
    expect(list.length).toBeLessThanOrEqual(60);
  });
});
