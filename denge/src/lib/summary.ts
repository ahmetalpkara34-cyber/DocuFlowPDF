import { resolveBurned, type BurnedResult } from './burned';
import { addDays, diffDays, type DayKey } from './date';
import type { Targets } from './nutrition';
import { sumNutrients, type DayLog, type Nutrients } from './types';

export interface DaySummary {
  day: DayKey;
  logged: boolean;
  eaten: Nutrients;
  burned: BurnedResult;
  /** Target plus counted activity calories */
  budget: number;
  remaining: number;
  waterMl: number;
  waterGoal: boolean;
  calorieGood: boolean;
  proteinGood: boolean;
  perfect: boolean;
  activityLogged: boolean;
  steps: number;
  photoCount: number;
  barcodeCount: number;
  planCount: number;
  earlyBreakfast: boolean;
  foodIds: string[];
}

export function summarizeDay(day: DayKey, log: DayLog | undefined, targets: Targets, eatBackPct = 100): DaySummary {
  const foods = log?.foods ?? [];
  const eaten = sumNutrients(foods);
  const burned = resolveBurned(log?.health, log?.activities ?? []);
  const budget = Math.round(targets.calories + (burned.total * eatBackPct) / 100);
  const waterMl = (log?.water ?? []).reduce((s, w) => s + w.ml, 0);
  const logged = foods.length > 0;
  const calorieGood = logged && eaten.kcal >= budget * 0.8 && eaten.kcal <= budget * 1.1;
  const proteinGood = logged && eaten.protein >= targets.proteinG * 0.9;
  const waterGoal = waterMl >= targets.waterMl;
  const earlyBreakfast = foods.some((f) => f.meal === 'breakfast' && new Date(f.time).getHours() < 10);
  return {
    day,
    logged,
    eaten,
    burned,
    budget,
    remaining: budget - Math.round(eaten.kcal),
    waterMl,
    waterGoal,
    calorieGood,
    proteinGood,
    perfect: logged && calorieGood && waterGoal,
    activityLogged: burned.total >= 100 || (log?.activities.length ?? 0) > 0,
    steps: log?.health?.steps ?? 0,
    photoCount: foods.filter((f) => f.source === 'photo').length,
    barcodeCount: foods.filter((f) => f.source === 'barcode').length,
    planCount: foods.filter((f) => f.source === 'plan').length,
    earlyBreakfast,
    foodIds: foods.map((f) => f.foodId).filter((x): x is string => !!x),
  };
}

export function summarizeRange(
  days: Record<DayKey, DayLog>,
  targets: Targets,
  today: DayKey,
  eatBackPct = 100,
): DaySummary[] {
  const keys = Object.keys(days).filter((k) => diffDays(k, today) >= 0).sort();
  if (!keys.length) return [summarizeDay(today, undefined, targets, eatBackPct)];
  const out: DaySummary[] = [];
  for (let k = keys[0]; diffDays(k, today) >= 0; k = addDays(k, 1)) {
    out.push(summarizeDay(k, days[k], targets, eatBackPct));
  }
  return out;
}
