import { addDays, dayKey } from '../lib/date';
import { bmr } from '../lib/nutrition';
import { useStore } from '../store';
import { activeProvider } from './actions';

let running: Promise<void> | null = null;

/**
 * Pulls burned calories, steps and workouts for today and yesterday (yesterday may get late
 * watch syncs), plus the latest weight from a smart scale / health app.
 */
export function syncHealth(): Promise<void> {
  if (running) return running;
  running = (async () => {
    const p = activeProvider();
    if (!p) return;
    const s = useStore.getState();
    const ctx = { weightKg: s.profile.weightKg, heightCm: s.profile.heightCm, bmr: bmr(s.profile) };
    const today = dayKey();
    for (const day of [today, addDays(today, -1)]) {
      try {
        const h = await p.readDay(day, ctx);
        if (h) useStore.getState().setHealthDay(day, h);
      } catch {
        // permission missing or platform busy: keep last values
      }
    }
    try {
      const w = await p.readLatestWeight();
      const last = useStore.getState().weights.at(-1);
      if (w && (!last || w.day > last.day)) useStore.getState().addWeight(w.kg, w.day, 'health');
    } catch {
      // ignore
    }
    useStore.getState().setHealth({ lastSync: new Date().toISOString() });
  })().finally(() => {
    running = null;
  });
  return running;
}
