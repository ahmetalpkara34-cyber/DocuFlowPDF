import { addDays, diffDays, type DayKey } from './date';
import { clamp } from './format';

export type Sex = 'female' | 'male';

export interface Profile {
  name: string;
  sex: Sex;
  birthYear: number;
  heightCm: number;
  weightKg: number;
}

/** A goal for one month (30 days by default): reach targetWeight by endDay. */
export interface MonthlyGoal {
  startDay: DayKey;
  endDay: DayKey;
  startWeight: number;
  targetWeight: number;
}

export interface Targets {
  bmr: number;
  /** Energy burned on a sedentary day (BMR × 1.2). Activities are added on top. */
  baseline: number;
  /** Daily intake target before activity calories. */
  calories: number;
  /** kcal/day deficit (+) or surplus (-) the goal asks for after safety limits. */
  dailyDelta: number;
  proteinG: number;
  carbsG: number;
  fatG: number;
  waterMl: number;
  /** True when the requested goal was too aggressive and the target was capped. */
  capped: boolean;
}

export const KCAL_PER_KG = 7700;
/** Sedentary multiplier; all movement is counted separately as "burned" calories. */
export const SEDENTARY_FACTOR = 1.2;
/** Safe pace limits. */
export const MAX_LOSS_KG_PER_MONTH = 4;
export const MAX_GAIN_KG_PER_MONTH = 2;

export function ageFrom(birthYear: number, now = new Date()): number {
  return Math.max(10, now.getFullYear() - birthYear);
}

/** Mifflin–St Jeor */
export function bmr(p: Profile, now = new Date()): number {
  const age = ageFrom(p.birthYear, now);
  const base = 10 * p.weightKg + 6.25 * p.heightCm - 5 * age;
  return Math.round(p.sex === 'male' ? base + 5 : base - 161);
}

export function bmi(weightKg: number, heightCm: number): number {
  const m = heightCm / 100;
  return weightKg / (m * m);
}

export function bmiLabel(v: number): string {
  if (v < 18.5) return 'Zayıf';
  if (v < 25) return 'Normal';
  if (v < 30) return 'Fazla kilolu';
  return 'Obez';
}

export function minCalories(sex: Sex): number {
  return sex === 'male' ? 1500 : 1200;
}

export function recommendedWaterMl(weightKg: number): number {
  return clamp(Math.round((weightKg * 33) / 250) * 250, 1500, 4000);
}

export function goalDays(goal: MonthlyGoal): number {
  return Math.max(1, diffDays(goal.startDay, goal.endDay));
}

export function makeMonthlyGoal(startDay: DayKey, startWeight: number, targetWeight: number, days = 30): MonthlyGoal {
  return { startDay, endDay: addDays(startDay, days), startWeight, targetWeight };
}

/** Clamp a requested monthly change (kg, negative = lose) to a safe range. */
export function safeMonthlyChange(kg: number): number {
  return clamp(kg, -MAX_LOSS_KG_PER_MONTH, MAX_GAIN_KG_PER_MONTH);
}

export function computeTargets(p: Profile, goal: MonthlyGoal | null, waterGoalMl?: number, now = new Date()): Targets {
  const b = bmr(p, now);
  const baseline = Math.round(b * SEDENTARY_FACTOR);
  let dailyDelta = 0;
  let capped = false;
  if (goal) {
    const days = goalDays(goal);
    const kg = goal.startWeight - goal.targetWeight; // + = lose
    const monthlyEquivalent = (kg * 30) / days;
    const safe = -safeMonthlyChange(-monthlyEquivalent);
    if (Math.abs(safe - monthlyEquivalent) > 0.01) capped = true;
    dailyDelta = Math.round((safe * KCAL_PER_KG) / 30);
  }
  let calories = baseline - dailyDelta;
  const floor = Math.max(minCalories(p.sex), Math.round(b * 1.0));
  if (calories < floor) {
    calories = floor;
    capped = capped || dailyDelta > 0;
    dailyDelta = baseline - calories;
  }
  calories = Math.round(calories / 10) * 10;

  // Macros: protein 1.6 g/kg (max 30% of energy), fat 30%, rest carbs.
  const proteinG = Math.round(Math.min(p.weightKg * 1.6, (calories * 0.3) / 4));
  const fatG = Math.round((calories * 0.3) / 9);
  const carbsG = Math.max(0, Math.round((calories - proteinG * 4 - fatG * 9) / 4));

  return {
    bmr: b,
    baseline,
    calories,
    dailyDelta,
    proteinG,
    carbsG,
    fatG,
    waterMl: waterGoalMl ?? recommendedWaterMl(p.weightKg),
    capped,
  };
}

export interface GoalProgress {
  totalChange: number; // kg wanted (negative = lose)
  achievedChange: number;
  percent: number; // 0..100
  daysLeft: number;
  daysTotal: number;
  /** Where the weight "should" be today on a straight line from start to target. */
  expectedToday: number;
  onTrack: boolean;
  done: boolean;
  achieved: boolean;
}

export function goalProgress(goal: MonthlyGoal, currentWeight: number, today: DayKey): GoalProgress {
  const daysTotal = goalDays(goal);
  const elapsed = clamp(diffDays(goal.startDay, today), 0, daysTotal);
  const totalChange = goal.targetWeight - goal.startWeight;
  const achievedChange = currentWeight - goal.startWeight;
  const percent = totalChange === 0 ? 100 : clamp((achievedChange / totalChange) * 100, 0, 100);
  const expectedToday = goal.startWeight + (totalChange * elapsed) / daysTotal;
  const losing = totalChange < 0;
  const onTrack = losing ? currentWeight <= expectedToday + 0.3 : currentWeight >= expectedToday - 0.3;
  const achieved = losing ? currentWeight <= goal.targetWeight : totalChange > 0 ? currentWeight >= goal.targetWeight : Math.abs(achievedChange) <= 0.5;
  return {
    totalChange,
    achievedChange,
    percent,
    daysLeft: Math.max(0, daysTotal - elapsed),
    daysTotal,
    expectedToday,
    onTrack,
    done: diffDays(goal.endDay, today) >= 0,
    achieved,
  };
}

/** Rough net kcal for walking N steps (resting energy excluded). */
export function stepsToKcal(steps: number, weightKg: number, heightCm: number): number {
  const strideM = (heightCm * 0.415) / 100;
  const km = (steps * strideM) / 1000;
  return Math.round(km * weightKg * 0.45);
}
