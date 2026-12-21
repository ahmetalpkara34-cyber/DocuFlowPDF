/**
 * Barcode lookup with Open Food Facts: a free, open database (no API key needed).
 * https://openfoodfacts.github.io/openfoodfacts-server/api/
 */
import type { Nutrients } from './types';

/** Open Food Facts asks apps to identify themselves. Put your own contact here before publishing. */
export const OFF_USER_AGENT = 'DengeKalori/1.0 (open-source calorie app)';

export interface Product {
  barcode: string;
  name: string;
  brand?: string;
  imageUrl?: string;
  /** Nutrients per 100 g/ml */
  per100: Nutrients;
  servingGrams?: number;
  servingLabel?: string;
  packageGrams?: number;
}

const num = (v: unknown): number | undefined => {
  const n = typeof v === 'string' ? Number(v.replace(',', '.')) : typeof v === 'number' ? v : NaN;
  return Number.isFinite(n) ? n : undefined;
};

export function parseOffProduct(barcode: string, json: unknown): Product | null {
  const root = json as { status?: number; product?: Record<string, unknown> };
  const p = root?.product;
  if (!p || root.status === 0) return null;
  const n = (p.nutriments ?? {}) as Record<string, unknown>;
  let kcal = num(n['energy-kcal_100g']);
  if (kcal === undefined) {
    const kj = num(n['energy-kj_100g']) ?? num(n['energy_100g']);
    if (kj !== undefined) kcal = kj / 4.184;
  }
  const name = String(p.product_name_tr || p.product_name || p.generic_name || '').trim();
  if (kcal === undefined && !name) return null;
  const brand = String(p.brands || '').split(',')[0].trim() || undefined;
  const servingGrams = num(p.serving_quantity);
  const packageGrams = num(p.product_quantity);
  return {
    barcode,
    name: name || 'İsimsiz ürün',
    brand,
    imageUrl: typeof p.image_front_small_url === 'string' ? p.image_front_small_url : undefined,
    per100: {
      kcal: Math.round(kcal ?? 0),
      protein: round1(num(n.proteins_100g) ?? 0),
      carbs: round1(num(n.carbohydrates_100g) ?? 0),
      fat: round1(num(n.fat_100g) ?? 0),
    },
    servingGrams: servingGrams && servingGrams > 0 ? servingGrams : undefined,
    servingLabel: typeof p.serving_size === 'string' && p.serving_size ? p.serving_size : undefined,
    packageGrams: packageGrams && packageGrams > 0 ? packageGrams : undefined,
  };
}

const round1 = (v: number) => Math.round(v * 10) / 10;

export function nutrientsForGrams(p: Product, grams: number): Nutrients {
  const f = grams / 100;
  return {
    kcal: Math.round(p.per100.kcal * f),
    protein: round1(p.per100.protein * f),
    carbs: round1(p.per100.carbs * f),
    fat: round1(p.per100.fat * f),
  };
}

export class LookupError extends Error {
  constructor(public kind: 'not-found' | 'network', message: string) {
    super(message);
  }
}

export async function lookupBarcode(barcode: string, fetchImpl: typeof fetch = fetch): Promise<Product> {
  const code = barcode.replace(/\D/g, '');
  if (code.length < 6) throw new LookupError('not-found', 'Barkod geçersiz görünüyor.');
  const fields = 'product_name,product_name_tr,generic_name,brands,serving_size,serving_quantity,product_quantity,nutriments,image_front_small_url';
  let res: Response;
  try {
    res = await fetchImpl(`https://world.openfoodfacts.org/api/v2/product/${code}.json?fields=${fields}`, {
      headers: { 'User-Agent': OFF_USER_AGENT, Accept: 'application/json' },
    });
  } catch {
    throw new LookupError('network', 'İnternet bağlantısı kurulamadı.');
  }
  if (res.status === 404) throw new LookupError('not-found', 'Ürün veritabanında bulunamadı.');
  if (!res.ok) throw new LookupError('network', `Sunucu yanıt vermedi (${res.status}).`);
  const product = parseOffProduct(code, await res.json());
  if (!product) throw new LookupError('not-found', 'Ürün veritabanında bulunamadı.');
  return product;
}
