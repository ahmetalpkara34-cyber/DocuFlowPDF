/**
 * Huawei Health (HMS Health Kit) for Huawei phones and watches on Android.
 * Huawei Health does not write to Health Connect, so it is read directly.
 * It only reports today's totals, which is all the app needs for the live counter.
 */
import { HmsDataController, HmsHealthAccount } from '@hmscore/react-native-hms-health';

import { buildHealthDay, type RawEnergyRecord } from '../lib/burned';
import { dayKey, endOfDay, startOfDay, type DayKey } from '../lib/date';
import { dayFraction, type HealthContext, type HealthProvider } from './types';

/** Sums numeric field values whose key matches `re` anywhere inside a HMS result object. */
export function sumHmsField(obj: unknown, re: RegExp): number {
  let total = 0;
  const walk = (o: unknown) => {
    if (Array.isArray(o)) o.forEach(walk);
    else if (o && typeof o === 'object') {
      for (const [k, v] of Object.entries(o)) {
        if (k === 'fieldValues' && v && typeof v === 'object') {
          for (const [fk, fv] of Object.entries(v)) if (re.test(fk) && typeof fv === 'number') total += fv;
        } else walk(v);
      }
    }
  };
  walk(obj);
  return total;
}

export const huaweiProvider: HealthProvider = {
  id: 'huawei',
  name: 'Huawei Health',
  covers: 'Huawei / Honor telefonlar ve Huawei Watch, Huawei Band',
  canWrite: false,

  async availability() {
    return { available: true };
  },

  async connect() {
    const res = (await HmsHealthAccount.signIn([HmsHealthAccount.HEALTHKIT_CALORIES_READ, HmsHealthAccount.HEALTHKIT_STEP_READ])) as { isSuccess?: boolean };
    if (res?.isSuccess === false) return false;
    await HmsDataController.initDataController();
    return true;
  },

  async readDay(day: DayKey, ctx: HealthContext) {
    if (day !== dayKey()) return null; // HMS summary API is "today" only.
    const [cal, steps] = await Promise.all([
      HmsDataController.readTodaySummation({ dataType: HmsDataController.DT_CONTINUOUS_CALORIES_BURNT } as never),
      HmsDataController.readTodaySummation({ dataType: HmsDataController.DT_CONTINUOUS_STEPS_DELTA } as never),
    ]);
    const kcal = sumHmsField(cal, /calorie/i);
    const active: RawEnergyRecord[] = kcal > 0 ? [{ kcal, origin: 'com.huawei.health' }] : [];
    return buildHealthDay({
      active,
      steps: sumHmsField(steps, /step/i),
      workouts: [],
      weightKg: ctx.weightKg,
      heightCm: ctx.heightCm,
      bmr: ctx.bmr,
      dayFraction: dayFraction(startOfDay(day), endOfDay(day)),
    });
  },

  async readLatestWeight() {
    return null;
  },
  async writeWater() {
    return [];
  },
  async writeFood() {
    return [];
  },
  async writeWeight() {},
  async deleteRecords() {},
};
