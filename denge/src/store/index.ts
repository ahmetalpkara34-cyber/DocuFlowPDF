import AsyncStorage from '@react-native-async-storage/async-storage';
import { create } from 'zustand';
import { createJSONStorage, persist } from 'zustand/middleware';

import type { Food } from '../data/foods';
import { dayKey, type DayKey } from '../lib/date';
import type { MealPlan, PlanPrefs } from '../lib/mealPlanner';
import { DEFAULT_PREFS } from '../lib/mealPlanner';
import { DEFAULT_REMINDERS, type ReminderSettings } from '../lib/notificationPlan';
import type { MonthlyGoal, Profile } from '../lib/nutrition';
import type { Product } from '../lib/openFoodFacts';
import { emptyDay, uid, type DayLog, type FoodEntry, type HealthDay, type ManualActivity, type WaterEntry, type WeightEntry } from '../lib/types';

export type HealthProviderId = 'apple' | 'healthconnect' | 'huawei';
export type ColorMode = 'system' | 'light' | 'dark';

export interface GoalRecord {
  goal: MonthlyGoal;
  finalWeight: number;
  achieved: boolean;
}

export interface AppState {
  hydrated: boolean;
  onboarded: boolean;
  profile: Profile;
  goal: MonthlyGoal | null;
  goalHistory: GoalRecord[];
  /** null = recommended from weight */
  waterGoalMl: number | null;
  reminders: ReminderSettings;
  eatBackPct: number;
  themeId: string;
  colorMode: ColorMode;
  days: Record<DayKey, DayLog>;
  weights: WeightEntry[];
  customFoods: Food[];
  recentFoodIds: string[];
  favoriteFoodIds: string[];
  products: Record<string, Product>;
  plan: MealPlan | null;
  planPrefs: PlanPrefs;
  health: { provider: HealthProviderId | null; connected: boolean; writeEnabled: boolean; lastSync: string | null };
  celebratedBadges: string[];
  waterQuickMl: number;

  // actions
  setHydrated: () => void;
  completeOnboarding: (p: Profile, goal: MonthlyGoal | null, waterGoalMl: number | null) => void;
  updateProfile: (p: Partial<Profile>) => void;
  setGoal: (goal: MonthlyGoal | null) => void;
  closeGoal: (record: GoalRecord) => void;
  setWaterGoal: (ml: number | null) => void;
  addFood: (day: DayKey, entry: Omit<FoodEntry, 'id' | 'time'> & { time?: string }) => FoodEntry;
  updateFood: (day: DayKey, id: string, patch: Partial<FoodEntry>) => void;
  removeFood: (day: DayKey, id: string) => FoodEntry | undefined;
  addWater: (day: DayKey, ml: number) => WaterEntry;
  updateWater: (day: DayKey, id: string, patch: Partial<WaterEntry>) => void;
  removeLastWater: (day: DayKey) => WaterEntry | undefined;
  addActivity: (day: DayKey, a: Omit<ManualActivity, 'id' | 'time'>) => void;
  removeActivity: (day: DayKey, id: string) => void;
  setHealthDay: (day: DayKey, h: HealthDay) => void;
  addWeight: (kg: number, day?: DayKey, source?: WeightEntry['source']) => void;
  removeWeight: (day: DayKey) => void;
  addCustomFood: (f: Omit<Food, 'id'>) => Food;
  removeCustomFood: (id: string) => void;
  toggleFavorite: (id: string) => void;
  cacheProduct: (p: Product) => void;
  setPlan: (plan: MealPlan | null) => void;
  setPlanPrefs: (p: PlanPrefs) => void;
  setReminders: (r: ReminderSettings) => void;
  setEatBack: (pct: number) => void;
  setTheme: (id: string) => void;
  setColorMode: (m: ColorMode) => void;
  setHealth: (h: Partial<AppState['health']>) => void;
  markCelebrated: (ids: string[]) => void;
  setWaterQuick: (ml: number) => void;
  importData: (json: string) => boolean;
  resetAll: () => void;
}

const defaultProfile: Profile = { name: '', sex: 'female', birthYear: 1995, heightCm: 165, weightKg: 70 };

const initial = {
  onboarded: false,
  profile: defaultProfile,
  goal: null,
  goalHistory: [],
  waterGoalMl: null,
  reminders: DEFAULT_REMINDERS,
  eatBackPct: 100,
  themeId: 'nane',
  colorMode: 'system' as ColorMode,
  days: {},
  weights: [],
  customFoods: [],
  recentFoodIds: [],
  favoriteFoodIds: [],
  products: {},
  plan: null,
  planPrefs: DEFAULT_PREFS,
  health: { provider: null, connected: false, writeEnabled: true, lastSync: null },
  celebratedBadges: [],
  waterQuickMl: 250,
};

const withDay = (days: Record<DayKey, DayLog>, day: DayKey, f: (d: DayLog) => DayLog) => ({
  ...days,
  [day]: f(days[day] ?? emptyDay()),
});

/** Keys saved to the device. Everything stays local: no account, no server. */
const PERSIST_KEYS = Object.keys(initial) as (keyof typeof initial)[];

export const useStore = create<AppState>()(
  persist(
    (set, get) => ({
      hydrated: false,
      ...initial,

      setHydrated: () => set({ hydrated: true }),

      completeOnboarding: (p, goal, waterGoalMl) =>
        set((s) => ({
          onboarded: true,
          profile: p,
          goal,
          waterGoalMl,
          weights: [...s.weights.filter((w) => w.day !== dayKey()), { day: dayKey(), kg: p.weightKg, source: 'manual' }],
        })),

      updateProfile: (p) => set((s) => ({ profile: { ...s.profile, ...p } })),
      setGoal: (goal) => set({ goal }),
      closeGoal: (record) => set((s) => ({ goal: null, goalHistory: [...s.goalHistory, record] })),
      setWaterGoal: (ml) => set({ waterGoalMl: ml }),

      addFood: (day, entry) => {
        const full: FoodEntry = { ...entry, id: uid(), time: entry.time ?? new Date().toISOString() };
        set((s) => ({
          days: withDay(s.days, day, (d) => ({ ...d, foods: [...d.foods, full] })),
          recentFoodIds: full.foodId
            ? [full.foodId, ...s.recentFoodIds.filter((x) => x !== full.foodId)].slice(0, 20)
            : s.recentFoodIds,
        }));
        return full;
      },
      updateFood: (day, id, patch) =>
        set((s) => ({ days: withDay(s.days, day, (d) => ({ ...d, foods: d.foods.map((f) => (f.id === id ? { ...f, ...patch } : f)) })) })),
      removeFood: (day, id) => {
        const removed = get().days[day]?.foods.find((f) => f.id === id);
        set((s) => ({ days: withDay(s.days, day, (d) => ({ ...d, foods: d.foods.filter((f) => f.id !== id) })) }));
        return removed;
      },

      addWater: (day, ml) => {
        const w: WaterEntry = { id: uid(), ml, time: new Date().toISOString() };
        set((s) => ({ days: withDay(s.days, day, (d) => ({ ...d, water: [...d.water, w] })) }));
        return w;
      },
      updateWater: (day, id, patch) =>
        set((s) => ({ days: withDay(s.days, day, (d) => ({ ...d, water: d.water.map((w) => (w.id === id ? { ...w, ...patch } : w)) })) })),
      removeLastWater: (day) => {
        const list = get().days[day]?.water ?? [];
        const last = list[list.length - 1];
        if (last) set((s) => ({ days: withDay(s.days, day, (d) => ({ ...d, water: d.water.slice(0, -1) })) }));
        return last;
      },

      addActivity: (day, a) =>
        set((s) => ({
          days: withDay(s.days, day, (d) => ({ ...d, activities: [...d.activities, { ...a, id: uid(), time: new Date().toISOString() }] })),
        })),
      removeActivity: (day, id) =>
        set((s) => ({ days: withDay(s.days, day, (d) => ({ ...d, activities: d.activities.filter((x) => x.id !== id) })) })),

      setHealthDay: (day, h) => set((s) => ({ days: withDay(s.days, day, (d) => ({ ...d, health: h })) })),

      addWeight: (kg, day = dayKey(), source = 'manual') =>
        set((s) => {
          const weights = [...s.weights.filter((w) => w.day !== day), { day, kg, source }].sort((a, b) => a.day.localeCompare(b.day));
          const latest = weights[weights.length - 1];
          return { weights, profile: { ...s.profile, weightKg: latest.kg } };
        }),
      removeWeight: (day) =>
        set((s) => {
          const weights = s.weights.filter((w) => w.day !== day);
          const latest = weights[weights.length - 1];
          return { weights, profile: latest ? { ...s.profile, weightKg: latest.kg } : s.profile };
        }),

      addCustomFood: (f) => {
        const food: Food = { ...f, id: `custom-${uid()}` };
        set((s) => ({ customFoods: [food, ...s.customFoods] }));
        return food;
      },
      removeCustomFood: (id) => set((s) => ({ customFoods: s.customFoods.filter((f) => f.id !== id) })),
      toggleFavorite: (id) =>
        set((s) => ({
          favoriteFoodIds: s.favoriteFoodIds.includes(id) ? s.favoriteFoodIds.filter((x) => x !== id) : [id, ...s.favoriteFoodIds],
        })),
      cacheProduct: (p) => set((s) => ({ products: { ...s.products, [p.barcode]: p } })),

      setPlan: (plan) => set({ plan }),
      setPlanPrefs: (planPrefs) => set({ planPrefs }),
      setReminders: (reminders) => set({ reminders }),
      setEatBack: (eatBackPct) => set({ eatBackPct }),
      setTheme: (themeId) => set({ themeId }),
      setColorMode: (colorMode) => set({ colorMode }),
      setHealth: (h) => set((s) => ({ health: { ...s.health, ...h } })),
      markCelebrated: (ids) => set((s) => ({ celebratedBadges: [...new Set([...s.celebratedBadges, ...ids])] })),
      setWaterQuick: (waterQuickMl) => set({ waterQuickMl }),

      importData: (json) => {
        try {
          const data = JSON.parse(json);
          if (!data || typeof data !== 'object' || !data.profile || !data.days) return false;
          const patch: Partial<AppState> = {};
          for (const k of PERSIST_KEYS) if (k in data) (patch as Record<string, unknown>)[k] = data[k];
          set(patch);
          return true;
        } catch {
          return false;
        }
      },
      resetAll: () => set({ ...initial }),
    }),
    {
      name: 'denge-store',
      version: 1,
      storage: createJSONStorage(() => AsyncStorage),
      partialize: (s) => Object.fromEntries(PERSIST_KEYS.map((k) => [k, s[k]])) as Partial<AppState>,
      onRehydrateStorage: () => (state) => state?.setHydrated(),
    },
  ),
);

export function exportData(): string {
  const s = useStore.getState();
  const data = Object.fromEntries(PERSIST_KEYS.map((k) => [k, s[k]]));
  return JSON.stringify({ app: 'denge', version: 1, exportedAt: new Date().toISOString(), ...data }, null, 2);
}
