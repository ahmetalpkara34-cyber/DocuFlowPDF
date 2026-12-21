import type { DayKey } from '../lib/date';
import type { FoodEntry, HealthDay } from '../lib/types';

export type HealthProviderId = 'apple' | 'healthconnect' | 'huawei';

export interface HealthContext {
  weightKg: number;
  heightCm: number;
  bmr: number;
}

export interface Availability {
  available: boolean;
  /** Turkish explanation when not available, e.g. "Health Connect yüklü değil". */
  reason?: string;
  /** True when the user can fix it by installing / updating an app. */
  installable?: boolean;
}

export interface HealthProvider {
  id: HealthProviderId;
  name: string;
  /** Which apps / watches feed this platform, for the UI. */
  covers: string;
  canWrite: boolean;
  availability(): Promise<Availability>;
  /** Asks for permissions. Resolves true when at least reading is allowed. */
  connect(): Promise<boolean>;
  readDay(day: DayKey, ctx: HealthContext): Promise<HealthDay | null>;
  readLatestWeight(): Promise<{ kg: number; day: DayKey } | null>;
  writeWater(ml: number, time: Date): Promise<string[]>;
  writeFood(entry: FoodEntry): Promise<string[]>;
  writeWeight(kg: number, time: Date): Promise<void>;
  deleteRecords(kind: 'water' | 'food', ids: string[]): Promise<void>;
  openSettings?(): void;
  installUrl?: string;
}

/** Fraction of `day` elapsed at `now` (1 for past days). */
export function dayFraction(start: Date, end: Date, now = new Date()): number {
  if (now >= end) return 1;
  if (now <= start) return 0;
  return (now.getTime() - start.getTime()) / (end.getTime() - start.getTime());
}
