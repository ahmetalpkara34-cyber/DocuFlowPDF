import { FOODS, type Food } from '../data/foods';
import { normalizeTr } from './format';

const INDEX = FOODS.map((f) => ({ food: f, key: normalizeTr(f.name), id: f.id.replace(/-/g, ' ') }));

/** Ranks foods: prefix of name > word prefix > substring. Extra foods (custom) are searched first. */
export function searchFoods(query: string, extra: Food[] = [], limit = 40): Food[] {
  const q = normalizeTr(query);
  const all = [...extra.map((f) => ({ food: f, key: normalizeTr(f.name), id: f.id })), ...INDEX];
  if (!q) return all.slice(0, limit).map((x) => x.food);
  const words = q.split(' ');
  const scored: { food: Food; score: number }[] = [];
  for (const item of all) {
    let score = 0;
    if (item.key.startsWith(q)) score = 100;
    else if (item.key.split(' ').some((w) => w.startsWith(q))) score = 80;
    else if (item.key.includes(q)) score = 60;
    else if (words.length > 1 && words.every((w) => item.key.includes(w))) score = 50;
    else if (item.id.includes(q)) score = 40;
    if (score > 0) scored.push({ food: item.food, score: score - item.key.length / 100 });
  }
  scored.sort((a, b) => b.score - a.score);
  return scored.slice(0, limit).map((s) => s.food);
}

/** Best single match for an AI-detected dish name, if it is close enough. */
export function bestMatch(name: string): Food | undefined {
  const r = searchFoods(name, [], 1);
  if (!r.length) return undefined;
  const a = normalizeTr(r[0].name);
  const b = normalizeTr(name);
  return a.includes(b) || b.includes(a) ? r[0] : undefined;
}
