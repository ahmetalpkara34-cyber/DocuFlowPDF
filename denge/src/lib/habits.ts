/**
 * Optional habit goals that sit next to the weight goals, measured over the current week (Mon–Sun).
 */
import { addDays, weekdayMonFirst, type DayKey } from './date';
import type { DaySummary } from './summary';

export interface HabitGoals {
  /** Days per week with ≥100 kcal activity or a logged sport. */
  activeDays: number | null;
  /** Steps per day (needs a phone/watch connection). */
  steps: number | null;
  /** Days per week reaching the water goal. */
  waterDays: number | null;
  /** Days per week with protein goal reached. */
  proteinDays: number | null;
}

export const DEFAULT_HABITS: HabitGoals = { activeDays: null, steps: null, waterDays: null, proteinDays: null };

export interface HabitProgress {
  id: keyof HabitGoals;
  emoji: string;
  title: string;
  target: number;
  done: number;
  /** Units for the "done/target" label. */
  unit: string;
  complete: boolean;
}

export const HABIT_META: Record<keyof HabitGoals, { emoji: string; title: (n: number) => string; options: number[]; unit: string }> = {
  activeDays: { emoji: '🏃', title: (n) => `Haftada ${n} gün hareket`, options: [2, 3, 4, 5, 7], unit: 'gün' },
  steps: { emoji: '👣', title: (n) => `Günde ${n.toLocaleString('tr-TR')} adım`, options: [5000, 7500, 10000, 12000], unit: 'gün' },
  waterDays: { emoji: '💧', title: (n) => `Haftada ${n} gün su hedefi`, options: [3, 5, 7], unit: 'gün' },
  proteinDays: { emoji: '🥚', title: (n) => `Haftada ${n} gün protein hedefi`, options: [3, 5, 7], unit: 'gün' },
};

export function weekDays(today: DayKey): DayKey[] {
  const monday = addDays(today, -weekdayMonFirst(today));
  return Array.from({ length: 7 }, (_, i) => addDays(monday, i));
}

export function habitProgress(goals: HabitGoals, byDay: Record<DayKey, DaySummary | undefined>, today: DayKey): HabitProgress[] {
  const week = weekDays(today).map((d) => byDay[d]).filter((s): s is DaySummary => !!s);
  const out: HabitProgress[] = [];
  const push = (id: keyof HabitGoals, target: number, done: number) =>
    out.push({ id, emoji: HABIT_META[id].emoji, title: HABIT_META[id].title(target), target: id === 'steps' ? 7 : target, done, unit: HABIT_META[id].unit, complete: done >= (id === 'steps' ? 7 : target) });
  if (goals.activeDays) push('activeDays', goals.activeDays, week.filter((s) => s.activityLogged).length);
  if (goals.steps) push('steps', goals.steps, week.filter((s) => s.steps >= goals.steps!).length);
  if (goals.waterDays) push('waterDays', goals.waterDays, week.filter((s) => s.waterGoal).length);
  if (goals.proteinDays) push('proteinDays', goals.proteinDays, week.filter((s) => s.proteinGood).length);
  return out;
}
