/**
 * Burned-calorie resolution. Priority (as requested):
 *   1. Smartwatch / band data (via Apple Health, Health Connect or Huawei Health)
 *   2. Phone / health-app data (phone motion calories, or steps converted to kcal)
 *   3. Manual activities entered in the app
 * Manual activities are always counted when no device data exists; when device data
 * exists they are counted only if the user marked them as "not tracked by my device".
 */
import type { BurnSource, HealthDay, HealthWorkout, ManualActivity } from './types';
import { stepsToKcal } from './nutrition';

export interface RawEnergyRecord {
  kcal: number;
  /** Android package name or iOS bundle identifier of the app that wrote the record */
  origin?: string;
  /** Health Connect device type (1 = watch, 2 = phone, 4 = ring, 6 = band...) or HealthKit device model string */
  deviceType?: number;
  deviceModel?: string;
  deviceManufacturer?: string;
  /** iOS sourceRevision.productType, e.g. "Watch7,1" or "iPhone16,2" */
  productType?: string;
}

const WEARABLE_DEVICE_TYPES = new Set([1, 4, 6, 7]); // watch, ring, fitness band, chest strap

/** Companion apps whose activity data comes from a wearable. */
const WEARABLE_ORIGINS = [
  'com.xiaomi.wearable',
  'com.mi.health',
  'com.huami.watch.hmwatchmanager',
  'com.xiaomi.hm.health',
  'com.fitbit.fitbitmobile',
  'com.garmin.android.apps.connectmobile',
  'com.garmin.connect.mobile',
  'com.samsung.android.wear.shealth',
  'com.google.android.wearable.healthservices',
  'com.google.android.apps.fitness.wear',
  'fi.polar.polarflow',
  'com.suunto.android',
  'com.ouraring.oura',
  'com.whoop.android',
  'com.huami.midong',
  'com.zepp.app',
  'com.amazfit',
];

const ORIGIN_NAMES: [string, string][] = [
  ['com.sec.android.app.shealth', 'Samsung Health'],
  ['com.samsung.android.wear.shealth', 'Galaxy Watch'],
  ['com.google.android.apps.fitness', 'Google Fit'],
  ['com.google.android.apps.healthdata', 'Health Connect'],
  ['com.fitbit', 'Fitbit'],
  ['com.xiaomi.wearable', 'Mi Fitness'],
  ['com.mi.health', 'Mi Fitness'],
  ['com.huami.watch.hmwatchmanager', 'Zepp'],
  ['com.zepp', 'Zepp'],
  ['com.xiaomi.hm.health', 'Zepp Life'],
  ['com.huami.midong', 'Zepp Life'],
  ['com.huawei.health', 'Huawei Health'],
  ['com.huawei.iossporthealth', 'Huawei Health'],
  ['com.garmin', 'Garmin Connect'],
  ['fi.polar', 'Polar Flow'],
  ['com.ouraring', 'Oura'],
  ['com.apple.health', 'Apple Health'],
];

export function originName(origin?: string): string | undefined {
  if (!origin) return undefined;
  const o = origin.toLowerCase();
  const hit = ORIGIN_NAMES.find(([prefix]) => o.startsWith(prefix.toLowerCase()));
  return hit?.[1];
}

export function isWearable(r: RawEnergyRecord): boolean {
  if (r.deviceType !== undefined && WEARABLE_DEVICE_TYPES.has(r.deviceType)) return true;
  if (r.productType && /^watch/i.test(r.productType)) return true;
  if (r.deviceModel && /watch|band|ring|fit/i.test(r.deviceModel) && !/iphone|phone/i.test(r.deviceModel)) return true;
  const o = (r.origin || '').toLowerCase();
  return WEARABLE_ORIGINS.some((w) => o.startsWith(w));
}

export function deviceLabel(r: RawEnergyRecord): string {
  if (r.productType && /^watch/i.test(r.productType)) return 'Apple Watch';
  if (r.deviceModel && /watch/i.test(r.deviceModel)) {
    const m = r.deviceModel.trim();
    return /^watch$/i.test(m) ? 'Apple Watch' : m;
  }
  if (r.productType && /^iphone/i.test(r.productType)) return 'iPhone';
  return originName(r.origin) || r.deviceModel || 'Sağlık uygulaması';
}

/** Groups by origin and keeps the largest origin, so two apps reporting the same calories are not added twice. */
function bestOrigin(records: RawEnergyRecord[]): { kcal: number; label?: string } {
  const byOrigin = new Map<string, { kcal: number; sample: RawEnergyRecord }>();
  for (const r of records) {
    const key = r.origin || r.deviceModel || 'unknown';
    const cur = byOrigin.get(key);
    if (cur) cur.kcal += r.kcal;
    else byOrigin.set(key, { kcal: r.kcal, sample: r });
  }
  let best: { kcal: number; label?: string } = { kcal: 0 };
  for (const v of byOrigin.values()) {
    if (v.kcal > best.kcal) best = { kcal: v.kcal, label: deviceLabel(v.sample) };
  }
  return best;
}

export interface HealthInputs {
  active: RawEnergyRecord[];
  /** Total-calorie records, used only when no active-calorie records exist. */
  total?: RawEnergyRecord[];
  steps: number;
  workouts: HealthWorkout[];
  weightKg: number;
  heightCm: number;
  bmr: number;
  /** Fraction of the day covered so far (1 for past days). */
  dayFraction: number;
}

export function buildHealthDay(input: HealthInputs, now = new Date()): HealthDay {
  const active = input.active.filter((r) => r.kcal > 0);
  let source: BurnSource = 'none';
  let kcal = 0;
  let sourceName: string | undefined;
  let fromSteps = false;

  const watch = bestOrigin(active.filter(isWearable));
  const phone = bestOrigin(active.filter((r) => !isWearable(r)));
  if (watch.kcal > 0) {
    source = 'watch';
    kcal = watch.kcal;
    sourceName = watch.label;
  } else if (phone.kcal > 0) {
    source = 'phone';
    kcal = phone.kcal;
    sourceName = phone.label;
  } else if (input.total && input.total.length) {
    // Only total calories available: subtract resting energy for the covered part of the day.
    const rest = input.bmr * input.dayFraction;
    const tWatch = bestOrigin(input.total.filter(isWearable));
    const tPhone = bestOrigin(input.total.filter((r) => !isWearable(r)));
    const pick = tWatch.kcal > 0 ? { ...tWatch, src: 'watch' as const } : { ...tPhone, src: 'phone' as const };
    const net = Math.max(0, pick.kcal - rest);
    if (net > 0) {
      source = pick.src;
      kcal = net;
      sourceName = pick.label;
    }
  }
  const workoutKcal = input.workouts.reduce((s, w) => s + w.kcal, 0);
  if (source === 'none' && workoutKcal > 0) {
    source = 'watch';
    kcal = workoutKcal;
    sourceName = input.workouts[0]?.sourceName;
  }
  if (source === 'none' && input.steps > 0) {
    source = 'phone';
    kcal = stepsToKcal(input.steps, input.weightKg, input.heightCm);
    fromSteps = true;
    sourceName = 'Adım sayısı';
  }
  return {
    activeKcal: Math.round(kcal),
    activeSource: source,
    sourceName,
    steps: Math.round(input.steps),
    fromSteps,
    workouts: input.workouts,
    syncedAt: now.toISOString(),
  };
}

export type BurnedSource = 'watch' | 'phone' | 'manual' | 'none';

export interface BurnedResult {
  total: number;
  deviceKcal: number;
  manualKcal: number;
  source: BurnedSource;
  label: string;
}

export function resolveBurned(health: HealthDay | undefined, manual: ManualActivity[]): BurnedResult {
  const hasDevice = !!health && health.activeSource !== 'none' && health.activeKcal > 0;
  if (hasDevice && health) {
    const extra = manual.filter((m) => m.countWithDevice).reduce((s, m) => s + m.kcal, 0);
    const icon = health.activeSource === 'watch' ? '⌚' : '📱';
    return {
      total: health.activeKcal + extra,
      deviceKcal: health.activeKcal,
      manualKcal: extra,
      source: health.activeSource,
      label: `${icon} ${health.sourceName || (health.activeSource === 'watch' ? 'Akıllı saat' : 'Telefon')}`,
    };
  }
  const m = manual.reduce((s, a) => s + a.kcal, 0);
  return {
    total: m,
    deviceKcal: 0,
    manualKcal: m,
    source: m > 0 ? 'manual' : 'none',
    label: m > 0 ? '✍️ Manuel giriş' : 'Henüz aktivite yok',
  };
}
