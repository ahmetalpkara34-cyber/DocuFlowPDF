/**
 * iOS: Apple Health (HealthKit). Apple Watch, iPhone, and apps that sync into Apple Health
 * (Samsung/Galaxy Watch via third-party apps, Huawei Health, Mi Fitness, Zepp, Garmin, Fitbit…) all
 * appear here, so one connection covers every brand on iPhone.
 */
import {
  deleteObjects,
  isHealthDataAvailable,
  queryQuantitySamples,
  queryWorkoutSamples,
  requestAuthorization,
  saveCorrelationSample,
  saveQuantitySample,
} from '@kingstinct/react-native-healthkit';

import { buildHealthDay, type RawEnergyRecord } from '../lib/burned';
import { dayKey, endOfDay, startOfDay, type DayKey } from '../lib/date';
import type { FoodEntry, HealthWorkout } from '../lib/types';
import { dayFraction, type HealthContext, type HealthProvider } from './types';
import { appleWorkoutName } from './workoutNames';

export * from './types';

const READ = [
  'HKQuantityTypeIdentifierActiveEnergyBurned',
  'HKQuantityTypeIdentifierBasalEnergyBurned',
  'HKQuantityTypeIdentifierStepCount',
  'HKQuantityTypeIdentifierBodyMass',
  'HKQuantityTypeIdentifierDietaryWater',
  'HKWorkoutTypeIdentifier',
] as const;

const SHARE = [
  'HKQuantityTypeIdentifierDietaryWater',
  'HKQuantityTypeIdentifierDietaryEnergyConsumed',
  'HKQuantityTypeIdentifierDietaryProtein',
  'HKQuantityTypeIdentifierDietaryCarbohydrates',
  'HKQuantityTypeIdentifierDietaryFatTotal',
  'HKQuantityTypeIdentifierBodyMass',
  'HKCorrelationTypeIdentifierFood',
] as const;

const range = (day: DayKey) => ({ date: { startDate: startOfDay(day), endDate: endOfDay(day) } });

const apple: HealthProvider = {
  id: 'apple',
  name: 'Apple Sağlık',
  covers: 'Apple Watch, iPhone ve Apple Sağlık’a veri yazan tüm uygulamalar (Huawei Health, Mi Fitness, Zepp, Garmin, Samsung saatler için köprü uygulamalar…)',
  canWrite: true,

  async availability() {
    return isHealthDataAvailable() ? { available: true } : { available: false, reason: 'Bu cihazda Apple Sağlık kullanılamıyor (ör. iPad).' };
  },

  async connect() {
    // iOS never reveals whether read access was granted; the request itself succeeding is all we get.
    return requestAuthorization({ toRead: READ as never, toShare: SHARE as never });
  },

  async readDay(day: DayKey, ctx: HealthContext) {
    const [active, steps, workouts] = await Promise.all([
      queryQuantitySamples('HKQuantityTypeIdentifierActiveEnergyBurned', { limit: 0, unit: 'kcal', filter: range(day) }),
      queryQuantitySamples('HKQuantityTypeIdentifierStepCount', { limit: 0, unit: 'count', filter: range(day) }),
      queryWorkoutSamples({ limit: 0, filter: range(day) }),
    ]);
    const rec: RawEnergyRecord[] = active.map((s) => ({
      kcal: s.quantity,
      origin: s.sourceRevision?.source?.bundleIdentifier,
      deviceModel: s.device?.model ?? s.device?.name,
      deviceManufacturer: s.device?.manufacturer,
      productType: s.sourceRevision?.productType,
    }));
    // Steps from iPhone and watch overlap; Apple de-duplicates only in statistics queries,
    // so keep the largest single source instead of summing everything.
    const bySource = new Map<string, number>();
    for (const s of steps) {
      const k = s.sourceRevision?.source?.bundleIdentifier ?? '?';
      bySource.set(k, (bySource.get(k) ?? 0) + s.quantity);
    }
    const stepTotal = Math.max(0, ...bySource.values());
    const wk: HealthWorkout[] = workouts.map((w) => {
      const n = appleWorkoutName(Number(w.workoutActivityType));
      return {
        ...n,
        minutes: Math.round((w.duration?.quantity ?? 0) / 60),
        kcal: Math.round(w.totalEnergyBurned?.quantity ?? 0),
        sourceName: w.sourceRevision?.source?.name,
      };
    });
    return buildHealthDay({
      active: rec,
      steps: stepTotal,
      workouts: wk,
      weightKg: ctx.weightKg,
      heightCm: ctx.heightCm,
      bmr: ctx.bmr,
      dayFraction: dayFraction(startOfDay(day), endOfDay(day)),
    });
  },

  async readLatestWeight() {
    const [s] = await queryQuantitySamples('HKQuantityTypeIdentifierBodyMass', { limit: 1, ascending: false, unit: 'kg' });
    return s ? { kg: Math.round(s.quantity * 10) / 10, day: dayKey(new Date(s.startDate)) } : null;
  },

  async writeWater(ml, time) {
    const s = await saveQuantitySample('HKQuantityTypeIdentifierDietaryWater', 'ml', ml, time, time);
    return s ? [s.uuid] : [];
  },

  async writeFood(e: FoodEntry) {
    const t = new Date(e.time);
    const meta = { HKFoodType: e.name };
    const samples = [
      { quantityType: 'HKQuantityTypeIdentifierDietaryEnergyConsumed', unit: 'kcal', quantity: e.kcal },
      { quantityType: 'HKQuantityTypeIdentifierDietaryProtein', unit: 'g', quantity: e.protein },
      { quantityType: 'HKQuantityTypeIdentifierDietaryCarbohydrates', unit: 'g', quantity: e.carbs },
      { quantityType: 'HKQuantityTypeIdentifierDietaryFatTotal', unit: 'g', quantity: e.fat },
    ]
      .filter((x) => x.quantity > 0)
      .map((x) => ({ ...x, startDate: t, endDate: t, metadata: meta }));
    const c = await saveCorrelationSample('HKCorrelationTypeIdentifierFood', samples as never, t, t, meta as never);
    return c ? [c.uuid] : [];
  },

  async writeWeight(kg, time) {
    await saveQuantitySample('HKQuantityTypeIdentifierBodyMass', 'kg', kg, time, time);
  },

  async deleteRecords(kind, ids) {
    if (!ids.length) return;
    await deleteObjects(kind === 'water' ? 'HKQuantityTypeIdentifierDietaryWater' : 'HKCorrelationTypeIdentifierFood', { uuids: ids } as never);
  },
};

export function getProviders(): HealthProvider[] {
  return [apple];
}
