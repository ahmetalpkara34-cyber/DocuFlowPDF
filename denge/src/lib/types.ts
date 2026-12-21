import type { Intensity } from './activities';
import type { DayKey } from './date';

export type MealType = 'breakfast' | 'lunch' | 'dinner' | 'snack';

export const MEALS: { id: MealType; label: string; emoji: string; share: number }[] = [
  { id: 'breakfast', label: 'Kahvaltı', emoji: '🍳', share: 0.25 },
  { id: 'lunch', label: 'Öğle yemeği', emoji: '🥗', share: 0.35 },
  { id: 'dinner', label: 'Akşam yemeği', emoji: '🍲', share: 0.3 },
  { id: 'snack', label: 'Ara öğün', emoji: '🍎', share: 0.1 },
];

export const MEAL_LABEL: Record<MealType, string> = {
  breakfast: 'Kahvaltı',
  lunch: 'Öğle yemeği',
  dinner: 'Akşam yemeği',
  snack: 'Ara öğün',
};

export type EntrySource = 'search' | 'photo' | 'barcode' | 'quick' | 'plan' | 'custom';

export interface Nutrients {
  kcal: number;
  protein: number;
  carbs: number;
  fat: number;
}

export interface FoodEntry extends Nutrients {
  id: string;
  meal: MealType;
  name: string;
  /** Text shown under the name, e.g. "1,5 × 1 kase (250 g)" */
  portion: string;
  source: EntrySource;
  foodId?: string;
  barcode?: string;
  /** ISO time the entry was logged */
  time: string;
  /** Record ids written to Apple Health / Health Connect, to delete them with the entry */
  healthIds?: string[];
}

export interface WaterEntry {
  id: string;
  ml: number;
  time: string;
  healthIds?: string[];
}

export interface ManualActivity {
  id: string;
  activityId: string;
  name: string;
  emoji: string;
  minutes: number;
  intensity: Intensity;
  kcal: number;
  /** When a watch / health app already reports activity, count this one too (it was not tracked). */
  countWithDevice: boolean;
  time: string;
}

export type BurnSource = 'watch' | 'phone' | 'none';

export interface HealthWorkout {
  name: string;
  emoji: string;
  minutes: number;
  kcal: number;
  sourceName?: string;
}

export interface HealthDay {
  /** Net active kcal reported by the best source */
  activeKcal: number;
  activeSource: BurnSource;
  /** Human readable origin, e.g. "Apple Watch", "Samsung Health" */
  sourceName?: string;
  steps: number;
  /** True when activeKcal was estimated from steps (no calorie data available) */
  fromSteps: boolean;
  workouts: HealthWorkout[];
  syncedAt: string;
}

export interface DayLog {
  foods: FoodEntry[];
  water: WaterEntry[];
  activities: ManualActivity[];
  health?: HealthDay;
}

export interface WeightEntry {
  day: DayKey;
  kg: number;
  source: 'manual' | 'health';
}

export const emptyDay = (): DayLog => ({ foods: [], water: [], activities: [] });

export function sumNutrients(entries: Nutrients[]): Nutrients {
  return entries.reduce(
    (acc, e) => ({
      kcal: acc.kcal + e.kcal,
      protein: acc.protein + e.protein,
      carbs: acc.carbs + e.carbs,
      fat: acc.fat + e.fat,
    }),
    { kcal: 0, protein: 0, carbs: 0, fat: 0 },
  );
}

export function scaleNutrients(n: Nutrients, factor: number): Nutrients {
  const r = (v: number) => Math.round(v * factor * 10) / 10;
  return { kcal: Math.round(n.kcal * factor), protein: r(n.protein), carbs: r(n.carbs), fat: r(n.fat) };
}

export const uid = (): string => `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 8)}`;
