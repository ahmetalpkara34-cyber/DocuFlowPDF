/** Turkish number formatting without relying on Intl (Hermes Intl support varies). */
export function fmtInt(n: number): string {
  const v = Math.round(n);
  const s = Math.abs(v).toString().replace(/\B(?=(\d{3})+(?!\d))/g, '.');
  return v < 0 ? `-${s}` : s;
}

export function fmtDec(n: number, digits = 1): string {
  const fixed = n.toFixed(digits);
  const [int, dec] = fixed.split('.');
  const intFmt = fmtInt(Number(int));
  const sign = n < 0 && Number(int) === 0 ? '-' : '';
  if (!dec || /^0+$/.test(dec)) return sign + intFmt;
  return `${sign}${intFmt},${dec}`;
}

export function fmtKcal(n: number): string {
  return `${fmtInt(n)} kcal`;
}

export function fmtMl(ml: number): string {
  if (ml >= 1000) return `${fmtDec(ml / 1000, ml % 1000 === 0 ? 0 : 2)} L`;
  return `${fmtInt(ml)} ml`;
}

/** Parses user input that may use a comma as the decimal separator. */
export function parseNum(s: string): number {
  const v = Number(String(s).replace(/\s/g, '').replace(',', '.'));
  return Number.isFinite(v) ? v : NaN;
}

export function clamp(v: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, v));
}

/** Lower-case + strip Turkish diacritics for search. */
export function normalizeTr(s: string): string {
  return s
    .replace(/İ/g, 'i')
    .replace(/I/g, 'ı')
    .toLowerCase()
    .replace(/ı/g, 'i')
    .replace(/ş/g, 's')
    .replace(/ğ/g, 'g')
    .replace(/ü/g, 'u')
    .replace(/ö/g, 'o')
    .replace(/ç/g, 'c')
    .replace(/[âà]/g, 'a')
    .replace(/[îì]/g, 'i')
    .replace(/[ûù]/g, 'u')
    .replace(/\s+/g, ' ')
    .trim();
}
