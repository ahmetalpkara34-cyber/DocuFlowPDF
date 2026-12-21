/**
 * AI features on Google Gemini's free tier (generateContent REST API).
 * - Photo → foods with estimated portions and calories
 * - Personalised meal plans
 *
 * Key resolution: the user's own key (Settings) → EXPO_PUBLIC_GEMINI_API_KEY → proxy URL.
 * Each model has its own free quota, so on 429/404 we try the next model in the list.
 */
import { MEALS, sumNutrients, type MealType } from './types';
import type { MealPlan, PlanDay, PlanMeal, PlanPrefs } from './mealPlanner';

export const DEFAULT_MODELS = ['gemini-3.5-flash-lite', 'gemini-3.1-flash-lite', 'gemini-flash-latest'];

export interface AiConfig {
  apiKey?: string;
  /** Optional proxy (see server/ai-proxy) that adds the key server-side. */
  proxyUrl?: string;
  models?: string[];
}

export class AiError extends Error {
  constructor(
    public kind: 'no-key' | 'quota' | 'network' | 'bad-response' | 'invalid-key',
    message: string,
  ) {
    super(message);
  }
}

export function aiAvailable(cfg: AiConfig): boolean {
  return !!(cfg.apiKey || cfg.proxyUrl);
}

type Part = { text: string } | { inlineData: { mimeType: string; data: string } };

async function generate(cfg: AiConfig, parts: Part[], schema: object, fetchImpl: typeof fetch): Promise<unknown> {
  if (!aiAvailable(cfg)) throw new AiError('no-key', 'Yapay zekâ anahtarı eklenmemiş.');
  const models = cfg.models?.length ? cfg.models : DEFAULT_MODELS;
  const makeBody = (withSchema: boolean) => ({
    contents: [{ role: 'user', parts }],
    generationConfig: {
      responseMimeType: 'application/json',
      ...(withSchema ? { responseJsonSchema: schema } : {}),
      temperature: 0.2,
    },
  });
  let lastErr: AiError = new AiError('network', 'Yapay zekâya ulaşılamadı.');
  let withSchema = true;
  for (let i = 0; i < models.length; i++) {
    const model = models[i];
    const url = cfg.proxyUrl
      ? `${cfg.proxyUrl.replace(/\/$/, '')}/v1beta/models/${model}:generateContent`
      : `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`;
    let res: Response;
    try {
      res = await fetchImpl(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', ...(cfg.apiKey ? { 'x-goog-api-key': cfg.apiKey } : {}) },
        body: JSON.stringify(makeBody(withSchema)),
      });
    } catch {
      throw new AiError('network', 'İnternet bağlantısı yok gibi görünüyor.');
    }
    if (res.ok) {
      const json = await res.json();
      return parseJsonText(extractText(json));
    }
    const status = res.status;
    if (status === 400 || status === 401 || status === 403) {
      const text = await res.text().catch(() => '');
      if (/api.?key|permission|unauthenticated/i.test(text) || status !== 400) {
        throw new AiError('invalid-key', 'Yapay zekâ anahtarı geçersiz. Ayarlardan kontrol et.');
      }
      lastErr = new AiError('bad-response', 'İstek kabul edilmedi.');
      if (withSchema) {
        // Retry the same model once without the schema (the prompt still asks for JSON).
        withSchema = false;
        i--;
      }
      continue;
    }
    if (status === 429) lastErr = new AiError('quota', 'Ücretsiz günlük yapay zekâ kotası doldu. Biraz sonra tekrar dene.');
    else if (status === 404) lastErr = new AiError('bad-response', 'Model bulunamadı.');
    else lastErr = new AiError('network', `Yapay zekâ servisi yanıt vermedi (${status}).`);
  }
  throw lastErr;
}

export function extractText(json: unknown): string {
  const j = json as { candidates?: { content?: { parts?: { text?: string }[] } }[] };
  const parts = j?.candidates?.[0]?.content?.parts ?? [];
  const text = parts.map((p) => p.text ?? '').join('');
  if (!text) throw new AiError('bad-response', 'Yapay zekâ boş yanıt verdi.');
  return text;
}

export function parseJsonText(text: string): unknown {
  const cleaned = text.trim().replace(/^```(?:json)?\s*/i, '').replace(/```$/, '').trim();
  try {
    return JSON.parse(cleaned);
  } catch {
    const start = cleaned.search(/[{[]/);
    const end = Math.max(cleaned.lastIndexOf('}'), cleaned.lastIndexOf(']'));
    if (start >= 0 && end > start) {
      try {
        return JSON.parse(cleaned.slice(start, end + 1));
      } catch {
        /* fall through */
      }
    }
    throw new AiError('bad-response', 'Yapay zekâ yanıtı okunamadı.');
  }
}

// ---------- Photo analysis ----------

export interface DetectedFood {
  name: string;
  portion: string;
  grams: number;
  kcal: number;
  protein: number;
  carbs: number;
  fat: number;
  confidence: number;
}

export interface PhotoAnalysis {
  isFood: boolean;
  items: DetectedFood[];
  note?: string;
}

const PHOTO_SCHEMA = {
  type: 'object',
  properties: {
    isFood: { type: 'boolean', description: 'false if the image does not show food or drink' },
    note: { type: 'string', description: 'Short Turkish note for the user, e.g. assumptions about hidden oil or sauce' },
    items: {
      type: 'array',
      items: {
        type: 'object',
        properties: {
          name: { type: 'string', description: 'Turkish dish or food name' },
          portion: { type: 'string', description: 'Turkish portion description, e.g. "1 kase", "2 dilim"' },
          grams: { type: 'number' },
          kcal: { type: 'number' },
          protein: { type: 'number', description: 'grams' },
          carbs: { type: 'number', description: 'grams' },
          fat: { type: 'number', description: 'grams' },
          confidence: { type: 'number', minimum: 0, maximum: 1 },
        },
        required: ['name', 'portion', 'grams', 'kcal', 'protein', 'carbs', 'fat', 'confidence'],
      },
    },
  },
  required: ['isFood', 'items'],
};

const PHOTO_PROMPT = `Sen bir diyetisyen asistanısın. Fotoğraftaki her yiyecek ve içeceği ayrı ayrı belirle.
- Türk mutfağını iyi tanı (ör. mercimek çorbası, lahmacun, karnıyarık, simit, pilav, cacık).
- Tabak, kaşık ve ekmek gibi nesnelerden porsiyon büyüklüğünü tahmin et; görünmeyen yağ ve sosu da hesaba kat.
- Değerleri gerçekçi tut; emin değilsen yaygın porsiyonu kullan ve confidence değerini düşür.
- İsimleri ve porsiyonları Türkçe yaz. Yiyecek yoksa isFood=false ve boş items döndür.`;

function n(v: unknown, max = 5000): number {
  const x = typeof v === 'number' ? v : Number(v);
  return Number.isFinite(x) ? Math.min(max, Math.max(0, x)) : 0;
}

export function normalizePhotoResult(raw: unknown): PhotoAnalysis {
  const r = (raw ?? {}) as Record<string, unknown>;
  const items = Array.isArray(r.items) ? r.items : [];
  const parsed: DetectedFood[] = items
    .map((it) => it as Record<string, unknown>)
    .filter((it) => typeof it.name === 'string' && it.name.trim())
    .map((it) => ({
      name: String(it.name).trim(),
      portion: typeof it.portion === 'string' && it.portion.trim() ? it.portion.trim() : '1 porsiyon',
      grams: Math.round(n(it.grams, 3000)),
      kcal: Math.round(n(it.kcal)),
      protein: Math.round(n(it.protein, 500) * 10) / 10,
      carbs: Math.round(n(it.carbs, 1000) * 10) / 10,
      fat: Math.round(n(it.fat, 500) * 10) / 10,
      confidence: Math.min(1, n(it.confidence, 1)),
    }));
  return { isFood: r.isFood !== false && parsed.length > 0, items: parsed, note: typeof r.note === 'string' ? r.note : undefined };
}

export async function analyzeFoodPhoto(cfg: AiConfig, base64Jpeg: string, hint = '', fetchImpl: typeof fetch = fetch): Promise<PhotoAnalysis> {
  const parts: Part[] = [{ inlineData: { mimeType: 'image/jpeg', data: base64Jpeg } }, { text: PHOTO_PROMPT + (hint ? `\nKullanıcı notu: ${hint}` : '') }];
  const raw = await generate(cfg, parts, PHOTO_SCHEMA, fetchImpl);
  return normalizePhotoResult(raw);
}

// ---------- Meal plan ----------

const PLAN_SCHEMA = {
  type: 'object',
  properties: {
    note: { type: 'string' },
    days: {
      type: 'array',
      items: {
        type: 'object',
        properties: {
          meals: {
            type: 'array',
            items: {
              type: 'object',
              properties: {
                meal: { type: 'string', enum: ['breakfast', 'lunch', 'dinner', 'snack'] },
                title: { type: 'string' },
                items: {
                  type: 'array',
                  items: {
                    type: 'object',
                    properties: {
                      name: { type: 'string' },
                      portion: { type: 'string' },
                      kcal: { type: 'number' },
                      protein: { type: 'number' },
                      carbs: { type: 'number' },
                      fat: { type: 'number' },
                    },
                    required: ['name', 'portion', 'kcal', 'protein', 'carbs', 'fat'],
                  },
                },
              },
              required: ['meal', 'title', 'items'],
            },
          },
        },
        required: ['meals'],
      },
    },
  },
  required: ['days'],
};

export interface AiPlanRequest {
  targetKcal: number;
  proteinG: number;
  days: number;
  prefs: PlanPrefs;
  goal: 'lose' | 'maintain' | 'gain';
}

export function buildPlanPrompt(r: AiPlanRequest): string {
  const rules = [
    r.prefs.vegan ? 'vegan' : r.prefs.vegetarian ? 'vejetaryen' : null,
    r.prefs.glutenFree ? 'glutensiz' : null,
    r.prefs.lactoseFree ? 'laktozsuz' : null,
  ].filter(Boolean);
  const goalText = r.goal === 'lose' ? 'kilo vermek' : r.goal === 'gain' ? 'kilo almak' : 'kilosunu korumak';
  return `Türkiye'de yaşayan ve ${goalText} isteyen biri için ${r.days} günlük yemek planı hazırla.
- Günlük hedef: yaklaşık ${r.targetKcal} kcal (±%5), en az ${r.proteinG} g protein.
- Her gün 4 öğün: breakfast (~%25), lunch (~%35), dinner (~%30), snack (~%10).
- Ev yapımı, ulaşılabilir ve uygun fiyatlı Türk mutfağı yemekleri seç; günler arasında çeşitlilik olsun.
${rules.length ? `- Diyet: ${rules.join(', ')}.\n` : ''}${r.prefs.dislikes.trim() ? `- Kullanıcının notu (sevmedikleri / istekleri): ${r.prefs.dislikes.trim()}\n` : ''}- Her yiyecek için porsiyonu (ör. "1 kase", "150 g") ve kcal, protein, karbonhidrat, yağ (gram) değerlerini ver.
- Tüm metinler Türkçe olsun. "note" alanına bir cümlelik motive edici bir not yaz.`;
}

export function normalizePlan(raw: unknown, targetKcal: number): MealPlan {
  const r = (raw ?? {}) as Record<string, unknown>;
  const daysRaw = Array.isArray(r.days) ? r.days : [];
  const valid: MealType[] = MEALS.map((m) => m.id);
  const days: PlanDay[] = daysRaw
    .map((d) => {
      const mealsRaw = Array.isArray((d as Record<string, unknown>)?.meals) ? ((d as Record<string, unknown>).meals as unknown[]) : [];
      const meals: PlanMeal[] = mealsRaw
        .map((m) => m as Record<string, unknown>)
        .filter((m) => valid.includes(m.meal as MealType))
        .map((m) => {
          const items = (Array.isArray(m.items) ? m.items : [])
            .map((it) => it as Record<string, unknown>)
            .filter((it) => typeof it.name === 'string')
            .map((it) => ({
              name: String(it.name),
              portion: String(it.portion ?? '1 porsiyon'),
              kcal: Math.round(n(it.kcal)),
              protein: Math.round(n(it.protein, 500) * 10) / 10,
              carbs: Math.round(n(it.carbs, 1000) * 10) / 10,
              fat: Math.round(n(it.fat, 500) * 10) / 10,
            }));
          return { meal: m.meal as MealType, title: String(m.title ?? ''), items, ...sumNutrients(items) };
        })
        .filter((m) => m.items.length > 0)
        .sort((a, b) => valid.indexOf(a.meal) - valid.indexOf(b.meal));
      return { meals, total: sumNutrients(meals) };
    })
    .filter((d) => d.meals.length > 0);
  if (!days.length) throw new AiError('bad-response', 'Yapay zekâ geçerli bir plan üretemedi.');
  return { createdAt: new Date().toISOString(), source: 'ai', targetKcal, days, note: typeof r.note === 'string' ? r.note : undefined };
}

export async function generateAiPlan(cfg: AiConfig, req: AiPlanRequest, fetchImpl: typeof fetch = fetch): Promise<MealPlan> {
  const raw = await generate(cfg, [{ text: buildPlanPrompt(req) }], PLAN_SCHEMA, fetchImpl);
  return normalizePlan(raw, req.targetKcal);
}
