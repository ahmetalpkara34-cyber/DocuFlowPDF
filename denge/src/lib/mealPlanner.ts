/**
 * Offline meal planner. Builds daily menus from Turkish meal templates so that each
 * meal hits its share of the calorie target. Works without internet and costs nothing;
 * the AI planner (ai.ts) can personalise further when a Gemini key is available.
 */
import { FOOD_BY_ID, type Tag } from '../data/foods';
import { MEALS, scaleNutrients, sumNutrients, type MealType, type Nutrients } from './types';

export interface PlanPrefs {
  vegetarian: boolean;
  vegan: boolean;
  glutenFree: boolean;
  lactoseFree: boolean;
  /** Free text such as "balık sevmem, acı yok" – used by the AI planner, and for simple exclusions here. */
  dislikes: string;
}

export const DEFAULT_PREFS: PlanPrefs = { vegetarian: false, vegan: false, glutenFree: false, lactoseFree: false, dislikes: '' };

export interface PlanItem extends Nutrients {
  name: string;
  portion: string;
  foodId?: string;
}

export interface PlanMeal extends Nutrients {
  meal: MealType;
  title: string;
  items: PlanItem[];
  templateId?: string;
}

export interface PlanDay {
  meals: PlanMeal[];
  total: Nutrients;
}

export interface MealPlan {
  createdAt: string;
  source: 'local' | 'ai';
  targetKcal: number;
  days: PlanDay[];
  note?: string;
}

type T = { id: string; title: string; items: [string, number][] };

const TEMPLATES: Record<MealType, T[]> = {
  breakfast: [
    { id: 'b1', title: 'Klasik Türk kahvaltısı', items: [['haslanmis-yumurta', 2], ['beyaz-peynir', 1], ['siyah-zeytin', 1], ['domates-salatalik', 1], ['tam-bugday-ekmek', 2]] },
    { id: 'b2', title: 'Menemen tabağı', items: [['menemen', 1], ['tam-bugday-ekmek', 1], ['cay-sekersiz', 1]] },
    { id: 'b3', title: 'Meyveli yulaf', items: [['yulaf-sutlu', 1], ['muz', 0.5], ['ceviz', 0.5]] },
    { id: 'b4', title: 'Peynirli omlet', items: [['peynirli-omlet', 1], ['domates-salatalik', 1], ['tam-bugday-ekmek', 1]] },
    { id: 'b5', title: 'Yoğurt kasesi', items: [['suzme-yogurt', 1], ['granola', 0.6], ['cilek', 1], ['bal', 0.5]] },
    { id: 'b6', title: 'Avokadolu tost ekmeği', items: [['tam-bugday-ekmek', 2], ['avokado', 1], ['haslanmis-yumurta', 1]] },
    { id: 'b7', title: 'Simit ve peynir', items: [['simit', 1], ['beyaz-peynir', 1], ['domates-salatalik', 1], ['cay-sekersiz', 1]] },
    { id: 'b8', title: 'Vegan kahvaltı tabağı', items: [['tam-bugday-ekmek', 2], ['fistik-ezmesi', 1], ['muz', 1], ['domates-salatalik', 1]] },
    { id: 'b9', title: 'Tahin pekmezli kahvaltı', items: [['tam-bugday-ekmek', 2], ['tahin-pekmez', 0.6], ['yesil-zeytin', 1], ['domates-salatalik', 1]] },
  ],
  lunch: [
    { id: 'l1', title: 'Mercimek çorbası ve salata', items: [['mercimek-corbasi', 1], ['coban-salata', 1], ['tam-bugday-ekmek', 1]] },
    { id: 'l2', title: 'Izgara tavuk ve bulgur', items: [['izgara-tavuk', 1], ['bulgur-pilavi', 1], ['mevsim-salata', 1]] },
    { id: 'l3', title: 'Kuru fasulye ve pilav', items: [['kuru-fasulye', 1], ['pirinc-pilavi', 0.7], ['cacik', 0.5]] },
    { id: 'l4', title: 'Ton balıklı salata', items: [['ton-salata', 1], ['tam-bugday-ekmek', 1]] },
    { id: 'l5', title: 'Nohut ve yoğurt', items: [['nohut', 1], ['bulgur-pilavi', 0.6], ['yogurt-light', 0.5]] },
    { id: 'l6', title: 'Zeytinyağlı taze fasulye', items: [['taze-fasulye', 1], ['bulgur-pilavi', 1], ['yogurt', 0.5]] },
    { id: 'l7', title: 'Köfte ve salata', items: [['kofte', 1], ['coban-salata', 1], ['tam-bugday-ekmek', 1]] },
    { id: 'l8', title: 'Kısır ve ayran', items: [['kisir', 1.2], ['ayran', 1], ['mevsim-salata', 0.5]] },
    { id: 'l9', title: 'Yeşil mercimek ve salata', items: [['yesil-mercimek', 1], ['coban-salata', 1]] },
    { id: 'l10', title: 'Falafel ve humus', items: [['falafel', 1], ['humus', 1], ['mevsim-salata', 1]] },
  ],
  dinner: [
    { id: 'd1', title: 'Fırın somon ve sebze', items: [['somon', 1], ['firin-sebze', 1], ['mevsim-salata', 0.5]] },
    { id: 'd2', title: 'Tavuk sote ve bulgur', items: [['tavuk-sote', 1], ['bulgur-pilavi', 0.7], ['cacik', 0.5]] },
    { id: 'd3', title: 'Izgara levrek', items: [['levrek', 1], ['haslanmis-sebze', 1], ['coban-salata', 1]] },
    { id: 'd4', title: 'Etli türlü ve yoğurt', items: [['etli-turlu', 1], ['yogurt-light', 0.5], ['tam-bugday-ekmek', 1]] },
    { id: 'd5', title: 'Karnıyarık ve pilav', items: [['karniyarik', 1], ['pirinc-pilavi', 0.6], ['cacik', 0.5]] },
    { id: 'd6', title: 'Izgara köfte ve piyaz', items: [['kofte', 1], ['piyaz', 1]] },
    { id: 'd7', title: 'Imam bayıldı ve bulgur', items: [['imam-bayildi', 1], ['bulgur-pilavi', 0.7], ['yogurt', 0.5]] },
    { id: 'd8', title: 'Sebze çorbası ve mücver', items: [['sebze-corbasi', 1], ['kabak-mucver', 1], ['cacik', 0.5]] },
    { id: 'd9', title: 'Zeytinyağlı türlü ve nohut', items: [['turlu', 1], ['humus', 1], ['tam-bugday-ekmek', 1]] },
    { id: 'd10', title: 'Şiş kebap ve salata', items: [['sis-kebap', 1], ['coban-salata', 1], ['haslanmis-sebze', 0.5]] },
    { id: 'd11', title: 'Sebze çorbası ve taze fasulye', items: [['sebze-corbasi', 1], ['taze-fasulye', 1], ['bulgur-pilavi', 0.7]] },
    { id: 'd12', title: 'Kuru fasulye ve bulgur', items: [['kuru-fasulye', 1], ['bulgur-pilavi', 0.7], ['coban-salata', 1]] },
    { id: 'd13', title: 'İmam bayıldı ve salata', items: [['imam-bayildi', 1], ['bulgur-pilavi', 0.6], ['mevsim-salata', 1]] },
  ],
  snack: [
    { id: 's1', title: 'Elma ve ceviz', items: [['elma', 1], ['ceviz', 0.6]] },
    { id: 's2', title: 'Yoğurt ve meyve', items: [['yogurt-light', 1], ['cilek', 1]] },
    { id: 's3', title: 'Leblebi ve ayran', items: [['leblebi', 1], ['ayran', 1]] },
    { id: 's4', title: 'Muz ve badem', items: [['muz', 1], ['badem', 0.5]] },
    { id: 's5', title: 'Kefir', items: [['kefir', 1]] },
    { id: 's6', title: 'Kuru kayısı ve fındık', items: [['kuru-kayisi', 1], ['findik', 0.5]] },
    { id: 's7', title: 'Portakal ve badem', items: [['portakal', 1], ['badem', 0.5]] },
    { id: 's8', title: 'Humus ve havuç', items: [['humus', 1], ['domates-salatalik', 0.5]] },
  ],
};

function templateTags(t: T): Set<Tag> {
  const sets = t.items.map(([id]) => new Set(FOOD_BY_ID[id]?.tags ?? []));
  const all: Tag[] = ['v', 'V', 'g', 'l'];
  return new Set(all.filter((tag) => sets.every((s) => s.has(tag))));
}

const DISLIKE_HINTS: Record<string, string[]> = {
  balik: ['somon', 'levrek', 'hamsi', 'ton-baligi', 'ton-salata', 'balik-ekmek'],
  tavuk: ['izgara-tavuk', 'tavuk-sote', 'tavuk-but', 'tavuk-haslama', 'tavuk-suyu-corba', 'tavuk-durum'],
  et: ['kofte', 'sis-kebap', 'adana', 'etli-turlu', 'karniyarik', 'biftek', 'kuzu-pirzola'],
  yumurta: ['haslanmis-yumurta', 'menemen', 'peynirli-omlet', 'omlet', 'sahanda-yumurta'],
  patlican: ['karniyarik', 'imam-bayildi', 'patlican-musakka', 'patlican-salatasi'],
  nohut: ['nohut', 'humus', 'falafel', 'leblebi'],
  fasulye: ['kuru-fasulye', 'taze-fasulye', 'piyaz', 'barbunya'],
  mercimek: ['mercimek-corbasi', 'yesil-mercimek', 'ezogelin'],
};

function excludedIds(dislikes: string): Set<string> {
  const text = dislikes
    .toLowerCase()
    .replace(/ı/g, 'i')
    .replace(/ş/g, 's')
    .replace(/ğ/g, 'g')
    .replace(/ü/g, 'u')
    .replace(/ö/g, 'o')
    .replace(/ç/g, 'c');
  const out = new Set<string>();
  for (const [key, ids] of Object.entries(DISLIKE_HINTS)) if (text.includes(key)) ids.forEach((i) => out.add(i));
  return out;
}

export function allowedTemplates(meal: MealType, prefs: PlanPrefs): T[] {
  const strict = filterTemplates(meal, prefs, excludedIds(prefs.dislikes));
  if (strict.length) return strict;
  // Relax the dislikes before ever breaking a diet rule (vegan, gluten-free...).
  return filterTemplates(meal, prefs, new Set());
}

function filterTemplates(meal: MealType, prefs: PlanPrefs, excluded: Set<string>): T[] {
  return TEMPLATES[meal].filter((t) => {
    const tags = templateTags(t);
    if (prefs.vegan && !tags.has('V')) return false;
    if (prefs.vegetarian && !tags.has('v')) return false;
    if (prefs.glutenFree && !tags.has('g')) return false;
    if (prefs.lactoseFree && !tags.has('l')) return false;
    return !t.items.some(([id]) => excluded.has(id));
  });
}

function buildMeal(meal: MealType, t: T, targetKcal: number): PlanMeal {
  const base = t.items.map(([id, qty]) => {
    const f = FOOD_BY_ID[id];
    return { f, qty };
  });
  const baseKcal = base.reduce((s, x) => s + x.f.kcal * x.qty, 0);
  const factor = Math.min(1.6, Math.max(0.6, targetKcal / Math.max(1, baseKcal)));
  const items: PlanItem[] = base.map(({ f, qty }) => {
    const q = Math.round(qty * factor * 4) / 4 || 0.25;
    return {
      ...scaleNutrients(f, q),
      name: f.name,
      portion: `${q === 1 ? '' : `${String(q).replace('.', ',')} × `}${f.portion}`,
      foodId: f.id,
    };
  });
  const total = sumNutrients(items);
  return { meal, title: t.title, items, templateId: t.id, ...total };
}

/** Small deterministic PRNG so a plan can be regenerated with a seed. */
function rng(seed: number) {
  let s = seed >>> 0 || 1;
  return () => {
    s ^= s << 13;
    s ^= s >>> 17;
    s ^= s << 5;
    return ((s >>> 0) % 10000) / 10000;
  };
}

export function generateLocalPlan(targetKcal: number, prefs: PlanPrefs, days = 7, seed = Date.now()): MealPlan {
  const rand = rng(seed);
  const used: Record<MealType, string[]> = { breakfast: [], lunch: [], dinner: [], snack: [] };
  const planDays: PlanDay[] = [];
  let note: string | undefined;
  for (let d = 0; d < days; d++) {
    const meals: PlanMeal[] = [];
    for (const m of MEALS) {
      let options = allowedTemplates(m.id, prefs);
      if (!options.length) {
        options = TEMPLATES[m.id];
        note = 'Bazı öğünler için tercihlerine tam uyan tarif bulunamadı; en yakın seçenekler gösterildi.';
      }
      const fresh = options.filter((t) => !used[m.id].slice(-Math.min(options.length - 1, 4)).includes(t.id));
      const pool = fresh.length ? fresh : options;
      const t = pool[Math.floor(rand() * pool.length)];
      used[m.id].push(t.id);
      meals.push(buildMeal(m.id, t, targetKcal * m.share));
    }
    planDays.push({ meals, total: sumNutrients(meals) });
  }
  return { createdAt: new Date().toISOString(), source: 'local', targetKcal, days: planDays, note };
}

/** Replace one meal with a different template of the same type. */
export function swapMeal(plan: MealPlan, dayIndex: number, meal: MealType, prefs: PlanPrefs, seed = Date.now()): MealPlan {
  const day = plan.days[dayIndex];
  if (!day) return plan;
  const current = day.meals.find((m) => m.meal === meal);
  let options = allowedTemplates(meal, prefs);
  if (!options.length) options = TEMPLATES[meal];
  const others = options.filter((t) => t.id !== current?.templateId);
  const pool = others.length ? others : options;
  const t = pool[Math.floor(rng(seed)() * pool.length)];
  const share = MEALS.find((m) => m.id === meal)?.share ?? 0.25;
  const newMeal = buildMeal(meal, t, plan.targetKcal * share);
  const meals = day.meals.map((m) => (m.meal === meal ? newMeal : m));
  const days = plan.days.map((d, i) => (i === dayIndex ? { meals, total: sumNutrients(meals) } : d));
  return { ...plan, days };
}
