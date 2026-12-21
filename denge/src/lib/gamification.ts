/**
 * Streaks, freezes, XP/levels, badges, the garden and unlockable themes.
 * Everything is derived from the logged data, so it can never drift out of sync.
 */
import { addDays, diffDays, weekdayMonFirst, type DayKey } from './date';
import type { DaySummary } from './summary';

// ---------- Streak ----------

export const MAX_FREEZES = 2;
export const FREEZE_EVERY = 7;

export interface StreakInfo {
  current: number;
  best: number;
  freezes: number;
  frozenDays: DayKey[];
  todayDone: boolean;
  /** Streak value reached on each completed day (for garden milestones). */
  valueOn: Record<DayKey, number>;
}

export function computeStreak(loggedDays: Set<DayKey>, today: DayKey): StreakInfo {
  const sorted = [...loggedDays].filter((d) => diffDays(d, today) >= 0).sort();
  const res: StreakInfo = { current: 0, best: 0, freezes: 0, frozenDays: [], todayDone: loggedDays.has(today), valueOn: {} };
  if (!sorted.length) return res;
  let streak = 0;
  let freezes = 0;
  for (let d = sorted[0]; diffDays(d, today) >= 0; d = addDays(d, 1)) {
    if (loggedDays.has(d)) {
      streak += 1;
      res.valueOn[d] = streak;
      if (streak % FREEZE_EVERY === 0 && freezes < MAX_FREEZES) freezes += 1;
      res.best = Math.max(res.best, streak);
    } else if (d === today) {
      // Today is still open: the streak is not broken yet.
    } else if (streak > 0 && freezes > 0) {
      freezes -= 1;
      res.frozenDays.push(d);
    } else {
      streak = 0;
    }
  }
  res.current = streak;
  res.freezes = freezes;
  return res;
}

// ---------- Stats for badges ----------

export interface Stats {
  daysLogged: number;
  bestStreak: number;
  currentStreak: number;
  photos: number;
  barcodes: number;
  planMeals: number;
  waterGoalDays: number;
  perfectDays: number;
  proteinDays: number;
  activityDays: number;
  maxBurned: number;
  maxSteps: number;
  earlyBreakfasts: number;
  distinctProduce: number;
  weekendsComplete: number;
  kgLost: number;
  goalsAchieved: number;
  healthConnected: boolean;
  remindersOn: boolean;
}

const PRODUCE_CATEGORIES = new Set(['meyve', 'salata', 'sebze']);

export function computeStats(
  summaries: DaySummary[],
  streak: StreakInfo,
  extra: { kgLost: number; goalsAchieved: number; healthConnected: boolean; remindersOn: boolean; categoryOf: (foodId: string) => string | undefined },
): Stats {
  const produce = new Set<string>();
  let weekendsComplete = 0;
  const logged = new Set(summaries.filter((s) => s.logged).map((s) => s.day));
  for (const s of summaries) {
    for (const id of s.foodIds) if (PRODUCE_CATEGORIES.has(extra.categoryOf(id) || '')) produce.add(id);
    if (weekdayMonFirst(s.day) === 6 && s.logged && logged.has(addDays(s.day, -1))) weekendsComplete += 1;
  }
  return {
    daysLogged: logged.size,
    bestStreak: streak.best,
    currentStreak: streak.current,
    photos: sum(summaries, (s) => s.photoCount),
    barcodes: sum(summaries, (s) => s.barcodeCount),
    planMeals: sum(summaries, (s) => s.planCount),
    waterGoalDays: summaries.filter((s) => s.waterGoal).length,
    perfectDays: summaries.filter((s) => s.perfect).length,
    proteinDays: summaries.filter((s) => s.proteinGood).length,
    activityDays: summaries.filter((s) => s.activityLogged).length,
    maxBurned: Math.max(0, ...summaries.map((s) => s.burned.total)),
    maxSteps: Math.max(0, ...summaries.map((s) => s.steps)),
    earlyBreakfasts: summaries.filter((s) => s.earlyBreakfast).length,
    distinctProduce: produce.size,
    weekendsComplete,
    kgLost: extra.kgLost,
    goalsAchieved: extra.goalsAchieved,
    healthConnected: extra.healthConnected,
    remindersOn: extra.remindersOn,
  };
}

function sum<T>(arr: T[], f: (x: T) => number): number {
  return arr.reduce((s, x) => s + f(x), 0);
}

// ---------- Badges & happiness cards ----------

export interface Badge {
  id: string;
  emoji: string;
  title: string;
  desc: string;
  check: (s: Stats) => boolean;
  /** A warm, non-material reward unlocked with the badge. */
  card: string;
}

export const BADGES: Badge[] = [
  { id: 'first-log', emoji: '🌱', title: 'İlk Adım', desc: 'İlk öğününü kaydet', check: (s) => s.daysLogged >= 1, card: 'Her büyük yolculuk küçük bir adımla başlar. Bugün o adımı attın, kendinle gurur duy! 🌱' },
  { id: 'streak-3', emoji: '🔥', title: 'Kıvılcım', desc: '3 gün üst üste kayıt', check: (s) => s.bestStreak >= 3, card: 'Üç gün! Alışkanlıklar böyle filizlenir. Kendine sevdiğin bir şarkıyı aç ve iki dakika dans et. 💃' },
  { id: 'streak-7', emoji: '🔥', title: 'Bir Hafta', desc: '7 günlük seri', check: (s) => s.bestStreak >= 7, card: 'Tam bir hafta! Bir mola kartı kazandın: bir günü kaçırırsan serin bozulmaz. Bugün kendine güzel bir yürüyüş hediye et. 🌤️' },
  { id: 'streak-14', emoji: '💪', title: 'Kararlı', desc: '14 günlük seri', check: (s) => s.bestStreak >= 14, card: 'İki hafta boyunca kendine söz verdin ve tuttun. Bu gerçek bir güç. Sevdiğin birine bunu anlat, birlikte sevinin! 🤗' },
  { id: 'streak-30', emoji: '🏅', title: 'Bir Ay', desc: '30 günlük seri', check: (s) => s.bestStreak >= 30, card: 'Otuz gün! Artık bu bir alışkanlık. Bahçende bir ağaç büyüdü; kendine sakin bir akşam ve güzel bir film ısmarla. 🌳' },
  { id: 'streak-100', emoji: '👑', title: 'Efsane', desc: '100 günlük seri', check: (s) => s.bestStreak >= 100, card: 'Yüz gün... Bu inanılmaz bir istikrar. Aynaya bak ve kendine teşekkür et. Sen bunu hak ediyorsun. 👑' },
  { id: 'photo-1', emoji: '📸', title: 'Gözü Pek', desc: 'Fotoğrafla ilk yemeğini ekle', check: (s) => s.photos >= 1, card: 'Yapay zekâ ile ilk tabağını taradın! Teknolojiyle sağlıklı yaşam bir arada. 📸' },
  { id: 'photo-25', emoji: '🎞️', title: 'Yemek Fotoğrafçısı', desc: '25 yemeği fotoğrafla ekle', check: (s) => s.photos >= 25, card: 'Tabakların artık bir albüm! En sevdiğin sağlıklı tarifi bir arkadaşınla paylaş. 🍽️' },
  { id: 'barcode-1', emoji: '🏷️', title: 'Etiket Dedektifi', desc: 'İlk barkodu tara', check: (s) => s.barcodes >= 1, card: 'Etiket okumak, kendine gösterdiğin özenin bir parçası. Harika başlangıç! 🔎' },
  { id: 'barcode-20', emoji: '🛒', title: 'Bilinçli Alışverişçi', desc: '20 ürün tara', check: (s) => s.barcodes >= 20, card: 'Artık markette neyi neden seçtiğini biliyorsun. Bu bir süper güç! 🛒' },
  { id: 'water-1', emoji: '💧', title: 'Damla Damla', desc: 'Su hedefine ilk kez ulaş', check: (s) => s.waterGoalDays >= 1, card: 'Vücudun sana teşekkür ediyor! Bir bardak suyu yavaşça, keyfini çıkararak iç. 💧' },
  { id: 'water-7', emoji: '🌊', title: 'Su Gibi', desc: '7 gün su hedefi', check: (s) => s.waterGoalDays >= 7, card: 'Yedi gün boyunca kendine iyi baktın. Bugün cildine ve kendine küçük bir bakım yap. 🧖' },
  { id: 'water-30', emoji: '🐬', title: 'Yunus', desc: '30 gün su hedefi', check: (s) => s.waterGoalDays >= 30, card: 'Otuz gün su hedefi! Bir sonraki hafta sonu suya yakın bir yerde, deniz ya da göl kenarında yürü. 🌊' },
  { id: 'perfect-1', emoji: '⚖️', title: 'Dengeli Gün', desc: 'Kalori ve su hedefini aynı gün tuttur', check: (s) => s.perfectDays >= 1, card: 'Mükemmel bir gün! Bahçende bir ayçiçeği açtı. Akşam kendine sevdiğin bir bitki çayı demle. 🌻' },
  { id: 'perfect-10', emoji: '🌻', title: 'Ayçiçeği Tarlası', desc: '10 dengeli gün', check: (s) => s.perfectDays >= 10, card: 'On dengeli gün! Bugün telefonsuz 15 dakika geçir; sadece nefes al ve etrafını izle. 🧘' },
  { id: 'protein-7', emoji: '🥚', title: 'Protein Gücü', desc: '7 gün protein hedefi', check: (s) => s.proteinDays >= 7, card: 'Kasların seni seviyor! Kendine yeni ve sağlıklı bir tarif dene. 🍳' },
  { id: 'move-1', emoji: '🏃', title: 'Harekete Geç', desc: 'İlk aktiviteni kaydet', check: (s) => s.activityDays >= 1, card: 'Hareket etmek kutlamaya değer! Sevdiğin bir şarkıyla esne ve gülümse. 🎶' },
  { id: 'move-10', emoji: '🚴', title: 'Enerji Topu', desc: '10 aktif gün', check: (s) => s.activityDays >= 10, card: 'On aktif gün! Bir arkadaşını yürüyüşe ya da maça davet et, birlikte daha eğlenceli. ⚽' },
  { id: 'burn-500', emoji: '⚡', title: 'Ter Döktü', desc: 'Bir günde 500 kcal yak', check: (s) => s.maxBurned >= 500, card: 'Bugün gerçekten çalıştın! Sıcak bir duş ve iyi bir uyku en güzel ödül. 🛁' },
  { id: 'steps-10k', emoji: '👟', title: '10 Bin Adım', desc: 'Bir günde 10.000 adım', check: (s) => s.maxSteps >= 10000, card: 'On bin adım! Bu gece ayaklarını uzat ve sevdiğin bir diziyi izle. 🎬' },
  { id: 'early-5', emoji: '🐦', title: 'Erkenci Kuş', desc: '5 kez saat 10’dan önce kahvaltı', check: (s) => s.earlyBreakfasts >= 5, card: 'Güne iyi başlamak her şeyi değiştirir. Yarın sabah pencereyi aç ve temiz havayı içine çek. ☀️' },
  { id: 'produce-10', emoji: '🥦', title: 'Renkli Tabak', desc: '10 farklı meyve, sebze veya salata', check: (s) => s.distinctProduce >= 10, card: 'Tabağın gökkuşağı gibi! Pazara gidip hiç denemediğin bir meyveyi dene. 🌈' },
  { id: 'weekend', emoji: '🎉', title: 'Hafta Sonu Kahramanı', desc: 'Cumartesi ve pazar ikisini de kaydet', check: (s) => s.weekendsComplete >= 1, card: 'Hafta sonu da kendini unutmadın! Sevdiklerinle güzel bir kahvaltı planla. 🥐' },
  { id: 'plan-5', emoji: '📋', title: 'Planlı', desc: 'Yemek planından 5 öğün ekle', check: (s) => s.planMeals >= 5, card: 'Plan yapmak kendine verdiğin bir hediye. Haftaya hazırlıklı başlamak harika hissettirir! 🗓️' },
  { id: 'kg-1', emoji: '📉', title: 'İlk Kilo', desc: 'İlk kilonu ver', check: (s) => s.kgLost >= 1, card: 'İlk kilo gitti! Kendine yeni bir spor tişörtü değil, sevdiğin bir parkta güzel bir gün hediye et. 🌳' },
  { id: 'kg-5', emoji: '🎯', title: 'Beş Kilo', desc: 'Toplam 5 kilo ver', check: (s) => s.kgLost >= 5, card: 'Beş kilo! Eski bir fotoğrafına bak ve ne kadar yol aldığını gör. Gurur duy! 📷' },
  { id: 'goal-1', emoji: '🏆', title: 'Hedef Avcısı', desc: 'Aylık kilo hedefine ulaş', check: (s) => s.goalsAchieved >= 1, card: 'Aylık hedefini tamamladın! Bu başarıyı sevdiklerinle kutla ve yeni ay için kendine güzel bir söz ver. 🏆' },
  { id: 'connected', emoji: '⌚', title: 'Bağlantı Kuruldu', desc: 'Sağlık uygulamasını veya saatini bağla', check: (s) => s.healthConnected, card: 'Saatin ve telefonun artık birlikte çalışıyor. Yaktığın her kalori sayılıyor! ⌚' },
  { id: 'reminders', emoji: '🔔', title: 'Kendine Not', desc: 'Hatırlatıcıları aç', check: (s) => s.remindersOn, card: 'Kendine hatırlatmak, kendine değer vermektir. 💛' },
];

export function earnedBadgeIds(stats: Stats): string[] {
  return BADGES.filter((b) => b.check(stats)).map((b) => b.id);
}

// ---------- XP & levels ----------

export const LEVELS: { title: string; emoji: string; xp: number }[] = [
  { title: 'Tohum', emoji: '🌰', xp: 0 },
  { title: 'Filiz', emoji: '🌱', xp: 100 },
  { title: 'Fidan', emoji: '🌿', xp: 250 },
  { title: 'Tomurcuk', emoji: '🌷', xp: 450 },
  { title: 'Çiçek', emoji: '🌸', xp: 700 },
  { title: 'Genç Ağaç', emoji: '🌳', xp: 1000 },
  { title: 'Meyveli Ağaç', emoji: '🍎', xp: 1400 },
  { title: 'Ulu Ağaç', emoji: '🌲', xp: 1900 },
  { title: 'Orman', emoji: '🏞️', xp: 2500 },
  { title: 'Efsane Orman', emoji: '🌈', xp: 3200 },
];

export function computeXp(summaries: DaySummary[], badgeCount: number): number {
  let xp = badgeCount * 50;
  for (const s of summaries) {
    if (s.logged) xp += 10;
    if (s.waterGoal) xp += 10;
    if (s.activityLogged) xp += 10;
    if (s.perfect) xp += 20;
  }
  return xp;
}

export interface LevelInfo {
  level: number; // 1-based
  title: string;
  emoji: string;
  xp: number;
  current: number; // xp at start of level
  next: number | null; // xp needed for next level
  progress: number; // 0..1
}

export function levelFor(xp: number): LevelInfo {
  let i = 0;
  while (i + 1 < LEVELS.length && xp >= LEVELS[i + 1].xp) i++;
  const cur = LEVELS[i];
  const next = LEVELS[i + 1]?.xp ?? null;
  return {
    level: i + 1,
    title: cur.title,
    emoji: cur.emoji,
    xp,
    current: cur.xp,
    next,
    progress: next === null ? 1 : (xp - cur.xp) / (next - cur.xp),
  };
}

// ---------- Garden ----------

export type PlotKind = 'future' | 'empty' | 'frozen' | 'sprout' | 'flower' | 'sunflower' | 'tree';

export const PLOT_EMOJI: Record<PlotKind, string> = {
  future: '',
  empty: '🟫',
  frozen: '❄️',
  sprout: '🌱',
  flower: '🌷',
  sunflower: '🌻',
  tree: '🌳',
};

export function plotFor(day: DayKey, today: DayKey, s: DaySummary | undefined, streak: StreakInfo): PlotKind {
  if (diffDays(day, today) < 0) return 'future';
  if (streak.frozenDays.includes(day)) return 'frozen';
  if (!s || !s.logged) return day === today ? 'future' : 'empty';
  const v = streak.valueOn[day] ?? 0;
  if (v > 0 && v % 7 === 0) return 'tree';
  if (s.perfect) return 'sunflower';
  if (s.waterGoal || s.calorieGood) return 'flower';
  return 'sprout';
}

// ---------- Themes ----------

export interface ThemeDef {
  id: string;
  name: string;
  emoji: string;
  primary: string;
  accent: string;
  minLevel: number;
}

export const THEMES: ThemeDef[] = [
  { id: 'nane', name: 'Nane', emoji: '🌿', primary: '#16A34A', accent: '#F97316', minLevel: 1 },
  { id: 'okyanus', name: 'Okyanus', emoji: '🌊', primary: '#0284C7', accent: '#F59E0B', minLevel: 2 },
  { id: 'gunbatimi', name: 'Gün Batımı', emoji: '🌅', primary: '#EA580C', accent: '#DB2777', minLevel: 3 },
  { id: 'lavanta', name: 'Lavanta', emoji: '💜', primary: '#7C3AED', accent: '#10B981', minLevel: 4 },
  { id: 'nar', name: 'Nar', emoji: '❤️', primary: '#DC2626', accent: '#0EA5E9', minLevel: 5 },
  { id: 'orman', name: 'Orman', emoji: '🌲', primary: '#166534', accent: '#CA8A04', minLevel: 6 },
  { id: 'gece', name: 'Gece Mavisi', emoji: '🌙', primary: '#4338CA', accent: '#F472B6', minLevel: 8 },
  { id: 'altin', name: 'Altın', emoji: '✨', primary: '#B45309', accent: '#7C3AED', minLevel: 10 },
];

export function themeById(id: string): ThemeDef {
  return THEMES.find((t) => t.id === id) ?? THEMES[0];
}

// ---------- Motivation ----------

const TIPS = [
  'Yemekten önce bir bardak su içmek tokluk hissini artırır. 💧',
  'Tabağının yarısını sebzeyle doldurmayı dene. 🥗',
  'Yavaş yemek, beynine “doydum” mesajını iletmesi için zaman tanır. 🍽️',
  '10 dakikalık bir yürüyüş bile gününü değiştirir. 🚶',
  'İyi uyku, iştah hormonlarını dengeler. 😴',
  'Protein seni daha uzun süre tok tutar. 🥚',
  'Şekerli içecek yerine maden suyuna limon sıkmayı dene. 🍋',
  'Atıştırmalıkları göz önünden kaldırmak işe yarar. 🙈',
  'Kendine karşı nazik ol; tek bir gün her şeyi belirlemez. 💛',
  'Merdiveni seçmek küçük ama güçlü bir alışkanlıktır. 🪜',
];

export function tipOfDay(day: DayKey): string {
  const n = day.split('-').reduce((s, x) => s + Number(x), 0);
  return TIPS[n % TIPS.length];
}
