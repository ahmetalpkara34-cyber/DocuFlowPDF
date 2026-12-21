/**
 * Pure planning of local notifications for the next few days. The app re-plans every
 * time it opens or something is logged, so reminders adapt (e.g. no water reminders
 * once today's goal is met). Phone notifications are mirrored to paired smartwatches
 * (Apple Watch, Wear OS, Galaxy Watch, Huawei, Xiaomi) by the watch companion apps.
 */
import type { MealType } from './types';

export interface ReminderSettings {
  water: { enabled: boolean; intervalMin: number; startMin: number; endMin: number };
  meals: { enabled: boolean; breakfast: number; lunch: number; dinner: number };
  streak: { enabled: boolean; timeMin: number };
}

export const DEFAULT_REMINDERS: ReminderSettings = {
  water: { enabled: true, intervalMin: 120, startMin: 10 * 60, endMin: 20 * 60 },
  meals: { enabled: true, breakfast: 9 * 60, lunch: 13 * 60, dinner: 19 * 60 },
  streak: { enabled: true, timeMin: 20 * 60 + 30 },
};

export type NotifCategory = 'water' | 'meal' | 'streak' | 'comeback';

export interface PlannedNotification {
  id: string;
  date: Date;
  title: string;
  body: string;
  category: NotifCategory;
  data: Record<string, string>;
}

export interface PlanContext {
  now: Date;
  todayWaterMl: number;
  waterGoalMl: number;
  todayLogged: boolean;
  mealsLoggedToday: MealType[];
  streak: number;
  name?: string;
}

const WATER_LINES = [
  'Bir bardak su içme vakti! 💧',
  'Vücudun suya bayılıyor, bir yudum al. 💧',
  'Su molası! Saatinden “+250 ml” ile hemen ekle. ⌚',
  'Hidrasyon zamanı, bir bardak su seni bekliyor. 🥤',
];

const MEAL_TEXT: Record<'breakfast' | 'lunch' | 'dinner', [string, string]> = {
  breakfast: ['Günaydın! ☀️', 'Kahvaltını eklemeyi unutma. Fotoğrafını çekmen yeterli.'],
  lunch: ['Öğle arası 🥗', 'Ne yedin? Fotoğraf çek ya da barkodu tara.'],
  dinner: ['Akşam yemeği 🍲', 'Günün son öğününü kaydet, hedefine ne kadar kaldığını gör.'],
};

function at(base: Date, dayOffset: number, minutes: number): Date {
  const d = new Date(base.getFullYear(), base.getMonth(), base.getDate() + dayOffset, 0, 0, 0, 0);
  d.setMinutes(minutes);
  return d;
}

export function planNotifications(s: ReminderSettings, ctx: PlanContext, daysAhead = 4): PlannedNotification[] {
  const out: PlannedNotification[] = [];
  const { now } = ctx;
  const later = (d: Date) => d.getTime() > now.getTime() + 30_000;

  for (let day = 0; day < daysAhead; day++) {
    const isToday = day === 0;
    if (s.water.enabled && s.water.intervalMin >= 30 && !(isToday && ctx.todayWaterMl >= ctx.waterGoalMl)) {
      let i = 0;
      for (let m = s.water.startMin; m <= s.water.endMin; m += s.water.intervalMin, i++) {
        const date = at(now, day, m);
        if (!later(date)) continue;
        out.push({
          id: `water-${day}-${m}`,
          date,
          title: 'Su hatırlatıcısı',
          body: WATER_LINES[(i + day) % WATER_LINES.length],
          category: 'water',
          data: { kind: 'water' },
        });
      }
    }
    if (s.meals.enabled) {
      for (const meal of ['breakfast', 'lunch', 'dinner'] as const) {
        if (isToday && ctx.mealsLoggedToday.includes(meal)) continue;
        const date = at(now, day, s.meals[meal]);
        if (!later(date)) continue;
        const [title, body] = MEAL_TEXT[meal];
        out.push({ id: `meal-${day}-${meal}`, date, title, body, category: 'meal', data: { kind: 'meal', meal } });
      }
    }
    if (s.streak.enabled && !(isToday && ctx.todayLogged)) {
      const date = at(now, day, s.streak.timeMin);
      if (later(date)) {
        const streakNow = isToday ? ctx.streak : 0;
        out.push({
          id: `streak-${day}`,
          date,
          title: streakNow > 0 ? `🔥 ${streakNow} günlük serin seni bekliyor` : '🌱 Bahçen seni bekliyor',
          body: streakNow > 0 ? 'Bugün henüz bir şey eklemedin. Serini korumak için tek bir öğün yeter!' : 'Bugün bir öğün ekle, bahçende yeni bir filiz çıksın.',
          category: 'streak',
          data: { kind: 'streak' },
        });
      }
    }
  }
  // A gentle "we miss you" note if the app is not opened for a while.
  out.push({
    id: 'comeback',
    date: at(now, daysAhead + 1, 19 * 60),
    title: 'Seni özledik 💛',
    body: `${ctx.name ? `${ctx.name}, ` : ''}bahçen biraz susadı. Bir öğün ekleyip kaldığın yerden devam et!`,
    category: 'comeback',
    data: { kind: 'comeback' },
  });
  return out.sort((a, b) => a.date.getTime() - b.date.getTime()).slice(0, 60);
}
