/**
 * Android: Health Connect is the shared hub. Samsung Health (Galaxy Watch), Google Fit / Fitbit /
 * Pixel Watch, Mi Fitness (Xiaomi), Zepp (Amazfit), Garmin, Oura, Withings… all sync into it.
 * Huawei Health does not, so Huawei phones/watches get an optional HMS Health Kit provider.
 */
import { NativeModules } from 'react-native';
import {
  deleteRecordsByUuids,
  getSdkStatus,
  initialize,
  insertRecords,
  openHealthConnectSettings,
  readRecords,
  requestPermission,
  SdkAvailabilityStatus,
  type Permission,
} from 'react-native-health-connect';

import { buildHealthDay, type RawEnergyRecord } from '../lib/burned';
import { dayKey, endOfDay, startOfDay, type DayKey } from '../lib/date';
import type { FoodEntry, HealthWorkout, MealType } from '../lib/types';
import { huaweiProvider } from './huawei';
import { dayFraction, type HealthContext, type HealthProvider } from './types';
import { healthConnectWorkoutName } from './workoutNames';

export * from './types';

const PERMS: Permission[] = [
  { accessType: 'read', recordType: 'ActiveCaloriesBurned' },
  { accessType: 'read', recordType: 'TotalCaloriesBurned' },
  { accessType: 'read', recordType: 'Steps' },
  { accessType: 'read', recordType: 'ExerciseSession' },
  { accessType: 'read', recordType: 'Weight' },
  { accessType: 'write', recordType: 'Hydration' },
  { accessType: 'write', recordType: 'Nutrition' },
  { accessType: 'write', recordType: 'Weight' },
];

const MEAL_TYPE: Record<MealType, number> = { breakfast: 1, lunch: 2, dinner: 3, snack: 4 };

let ready: Promise<boolean> | null = null;
const init = () => (ready ??= initialize().catch(() => false));

async function readAll<T extends 'ActiveCaloriesBurned' | 'TotalCaloriesBurned' | 'Steps' | 'ExerciseSession' | 'Weight'>(
  type: T,
  startTime: Date,
  endTime: Date,
) {
  const out = [];
  let pageToken: string | undefined;
  do {
    const res = await readRecords(type, {
      timeRangeFilter: { operator: 'between', startTime: startTime.toISOString(), endTime: endTime.toISOString() },
      pageToken,
    });
    out.push(...res.records);
    pageToken = res.pageToken || undefined;
  } while (pageToken);
  return out;
}

const toRaw = (r: { energy: { inKilocalories: number }; metadata?: { dataOrigin?: string; device?: { type?: number; model?: string; manufacturer?: string } } }): RawEnergyRecord => ({
  kcal: r.energy.inKilocalories,
  origin: r.metadata?.dataOrigin,
  deviceType: r.metadata?.device?.type,
  deviceModel: r.metadata?.device?.model,
  deviceManufacturer: r.metadata?.device?.manufacturer,
});

const plusMinute = (d: Date) => new Date(d.getTime() + 60_000);

const healthConnect: HealthProvider = {
  id: 'healthconnect',
  name: 'Health Connect',
  covers: 'Samsung Health (Galaxy Watch), Google Fit, Fitbit, Pixel Watch, Mi Fitness (Xiaomi), Zepp (Amazfit), Garmin, Oura, Withings…',
  canWrite: true,
  installUrl: 'market://details?id=com.google.android.apps.healthdata',

  async availability() {
    const status = await getSdkStatus().catch(() => SdkAvailabilityStatus.SDK_UNAVAILABLE);
    if (status === SdkAvailabilityStatus.SDK_AVAILABLE) return { available: true };
    if (status === SdkAvailabilityStatus.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED)
      return { available: false, installable: true, reason: 'Health Connect’in güncellenmesi gerekiyor.' };
    return { available: false, installable: true, reason: 'Health Connect bu telefonda yüklü değil.' };
  },

  async connect() {
    if (!(await init())) return false;
    const granted = await requestPermission(PERMS);
    return granted.some((p) => p.accessType === 'read');
  },

  async readDay(day: DayKey, ctx: HealthContext) {
    if (!(await init())) return null;
    const start = startOfDay(day);
    const end = endOfDay(day);
    const safe = <T>(p: Promise<T[]>) => p.catch(() => [] as T[]);
    const [active, total, steps, sessions] = await Promise.all([
      safe(readAll('ActiveCaloriesBurned', start, end)),
      safe(readAll('TotalCaloriesBurned', start, end)),
      safe(readAll('Steps', start, end)),
      safe(readAll('ExerciseSession', start, end)),
    ]);
    // Several apps may write the same steps; keep the biggest origin.
    const stepsByOrigin = new Map<string, number>();
    for (const s of steps) {
      const k = s.metadata?.dataOrigin ?? '?';
      stepsByOrigin.set(k, (stepsByOrigin.get(k) ?? 0) + s.count);
    }
    const workouts: HealthWorkout[] = sessions.map((s) => {
      const n = healthConnectWorkoutName(s.exerciseType, s.title);
      return {
        ...n,
        minutes: Math.round((new Date(s.endTime).getTime() - new Date(s.startTime).getTime()) / 60000),
        kcal: 0,
        sourceName: s.metadata?.dataOrigin,
      };
    });
    return buildHealthDay({
      active: active.map(toRaw),
      total: total.map(toRaw),
      steps: Math.max(0, ...stepsByOrigin.values()),
      workouts,
      weightKg: ctx.weightKg,
      heightCm: ctx.heightCm,
      bmr: ctx.bmr,
      dayFraction: dayFraction(start, end),
    });
  },

  async readLatestWeight() {
    if (!(await init())) return null;
    const end = new Date();
    const start = new Date(end.getTime() - 60 * 86400_000);
    const list = await readAll('Weight', start, end).catch(() => []);
    const last = list.sort((a, b) => a.time.localeCompare(b.time)).pop();
    return last ? { kg: Math.round(last.weight.inKilograms * 10) / 10, day: dayKey(new Date(last.time)) } : null;
  },

  async writeWater(ml, time) {
    if (!(await init())) return [];
    return insertRecords([
      { recordType: 'Hydration', startTime: time.toISOString(), endTime: plusMinute(time).toISOString(), volume: { value: ml, unit: 'milliliters' } },
    ]);
  },

  async writeFood(e: FoodEntry) {
    if (!(await init())) return [];
    const t = new Date(e.time);
    return insertRecords([
      {
        recordType: 'Nutrition',
        startTime: t.toISOString(),
        endTime: plusMinute(t).toISOString(),
        name: e.name,
        mealType: MEAL_TYPE[e.meal],
        energy: { value: e.kcal, unit: 'kilocalories' },
        protein: { value: e.protein, unit: 'grams' },
        totalCarbohydrate: { value: e.carbs, unit: 'grams' },
        totalFat: { value: e.fat, unit: 'grams' },
      },
    ]);
  },

  async writeWeight(kg, time) {
    if (!(await init())) return;
    await insertRecords([{ recordType: 'Weight', time: time.toISOString(), weight: { value: kg, unit: 'kilograms' } }]);
  },

  async deleteRecords(kind, ids) {
    if (!ids.length || !(await init())) return;
    await deleteRecordsByUuids(kind === 'water' ? 'Hydration' : 'Nutrition', ids, []);
  },

  openSettings: () => openHealthConnectSettings(),
};

export function getProviders(): HealthProvider[] {
  const list = [healthConnect];
  // Only offered when the app was built with Huawei support (see README: EXPO_PUBLIC_HUAWEI=1).
  if (NativeModules.HmsHealthAccount) list.push(huaweiProvider);
  return list;
}
