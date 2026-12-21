/**
 * App actions that touch more than the store: they mirror water, meals and weight into
 * Apple Health / Health Connect (so a watch face or other apps see them) and keep reminders fresh.
 */
import { getProviders, type HealthProvider } from '../health';
import { dayKey, type DayKey } from '../lib/date';
import type { FoodEntry } from '../lib/types';
import { useStore } from '../store';

export function activeProvider(): HealthProvider | null {
  const h = useStore.getState().health;
  if (!h.connected || !h.provider) return null;
  return getProviders().find((p) => p.id === h.provider) ?? null;
}

function writer(): HealthProvider | null {
  const p = activeProvider();
  return p && p.canWrite && useStore.getState().health.writeEnabled ? p : null;
}

let afterChange: (() => void) | null = null;
/** Set by the notification service so reminders adapt after each log (e.g. skip water once the goal is met). */
export function onDataChanged(fn: () => void) {
  afterChange = fn;
}
const changed = () => {
  try {
    afterChange?.();
  } catch {
    // reminders are best-effort
  }
};

export function logWater(ml: number, day: DayKey = dayKey()) {
  const entry = useStore.getState().addWater(day, ml);
  const p = writer();
  if (p && ml > 0)
    p.writeWater(ml, new Date(entry.time))
      .then((ids) => ids.length && useStore.getState().updateWater(day, entry.id, { healthIds: ids }))
      .catch(() => {});
  changed();
}

/** Lowers today's water (e.g. a mistaken tap); also removes / rewrites the health-app records. */
export function reduceWater(ml: number, day: DayKey = dayKey()) {
  const { removed, shortened } = useStore.getState().subtractWater(day, ml);
  const p = writer();
  if (p) {
    const ids = [...removed, ...(shortened ? [shortened.before] : [])].flatMap((w) => w.healthIds ?? []);
    if (ids.length) p.deleteRecords('water', ids).catch(() => {});
    if (shortened)
      p.writeWater(shortened.after.ml, new Date(shortened.after.time))
        .then((nid) => nid.length && useStore.getState().updateWater(day, shortened.after.id, { healthIds: nid }))
        .catch(() => {});
  }
  changed();
}

export function undoWater(day: DayKey = dayKey()) {
  const removed = useStore.getState().removeLastWater(day);
  if (removed?.healthIds?.length) writer()?.deleteRecords('water', removed.healthIds).catch(() => {});
  changed();
}

export function logFood(day: DayKey, entry: Omit<FoodEntry, 'id' | 'time'> & { time?: string }): FoodEntry {
  const full = useStore.getState().addFood(day, entry);
  const p = writer();
  if (p)
    p.writeFood(full)
      .then((ids) => ids.length && useStore.getState().updateFood(day, full.id, { healthIds: ids }))
      .catch(() => {});
  changed();
  return full;
}

export function deleteFood(day: DayKey, id: string) {
  const removed = useStore.getState().removeFood(day, id);
  if (removed?.healthIds?.length) writer()?.deleteRecords('food', removed.healthIds).catch(() => {});
  changed();
}

export function logWeight(kg: number, day: DayKey = dayKey()) {
  useStore.getState().addWeight(kg, day, 'manual');
  writer()?.writeWeight(kg, new Date()).catch(() => {});
  changed();
}

export function notifyChanged() {
  changed();
}
