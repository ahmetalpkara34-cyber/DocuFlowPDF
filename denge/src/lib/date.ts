/** Local-time day helpers. Days are keyed as 'YYYY-MM-DD' in the device's time zone. */

export type DayKey = string;

const pad = (n: number) => (n < 10 ? `0${n}` : `${n}`);

export function dayKey(d: Date = new Date()): DayKey {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

export function parseDayKey(key: DayKey): Date {
  const [y, m, d] = key.split('-').map(Number);
  return new Date(y, m - 1, d);
}

export function addDays(key: DayKey, n: number): DayKey {
  const d = parseDayKey(key);
  d.setDate(d.getDate() + n);
  return dayKey(d);
}

/** Whole days from a to b (b - a). */
export function diffDays(a: DayKey, b: DayKey): number {
  const ms = parseDayKey(b).getTime() - parseDayKey(a).getTime();
  return Math.round(ms / 86_400_000);
}

export function startOfDay(key: DayKey): Date {
  return parseDayKey(key);
}

export function endOfDay(key: DayKey): Date {
  const d = parseDayKey(key);
  d.setHours(23, 59, 59, 999);
  return d;
}

const MONTHS = ['Ocak', 'Şubat', 'Mart', 'Nisan', 'Mayıs', 'Haziran', 'Temmuz', 'Ağustos', 'Eylül', 'Ekim', 'Kasım', 'Aralık'];
const WEEKDAYS = ['Pazar', 'Pazartesi', 'Salı', 'Çarşamba', 'Perşembe', 'Cuma', 'Cumartesi'];
export const WEEKDAYS_SHORT = ['Pzt', 'Sal', 'Çar', 'Per', 'Cum', 'Cmt', 'Paz'];

export function formatDayTitle(key: DayKey, today: DayKey = dayKey()): string {
  const diff = diffDays(key, today);
  if (diff === 0) return 'Bugün';
  if (diff === 1) return 'Dün';
  if (diff === -1) return 'Yarın';
  const d = parseDayKey(key);
  return `${d.getDate()} ${MONTHS[d.getMonth()]} ${WEEKDAYS[d.getDay()]}`;
}

export function formatShortDate(key: DayKey): string {
  const d = parseDayKey(key);
  return `${d.getDate()} ${MONTHS[d.getMonth()]}`;
}

export function monthName(monthIndex: number): string {
  return MONTHS[monthIndex];
}

/** Monday-first weekday index 0..6 */
export function weekdayMonFirst(key: DayKey): number {
  return (parseDayKey(key).getDay() + 6) % 7;
}

export function minutesToHHMM(min: number): string {
  const h = Math.floor(min / 60) % 24;
  const m = min % 60;
  return `${pad(h)}:${pad(m)}`;
}

export function hhmmToMinutes(s: string): number {
  const [h, m] = s.split(':').map(Number);
  return (h || 0) * 60 + (m || 0);
}
