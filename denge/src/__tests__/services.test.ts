import { describe, expect, it, jest } from '@jest/globals';
import { AiError, analyzeFoodPhoto, normalizePhotoResult, parseJsonText } from '../lib/ai';
import { LookupError, lookupBarcode, nutrientsForGrams, parseOffProduct } from '../lib/openFoodFacts';

const json = (status: number, body: unknown) =>
  ({ ok: status >= 200 && status < 300, status, json: async () => body, text: async () => JSON.stringify(body) }) as unknown as Response;

describe('Open Food Facts', () => {
  const sample = {
    code: '3017620422003',
    status: 1,
    product: {
      product_name: 'Nutella',
      brands: 'Ferrero, Nutella',
      product_quantity: 400,
      serving_quantity: '15',
      serving_size: '15 g',
      nutriments: { 'energy-kcal_100g': 539, proteins_100g: 6.3, carbohydrates_100g: 57.5, fat_100g: 30.9 },
    },
  };

  it('parses products', () => {
    const p = parseOffProduct('3017620422003', sample)!;
    expect(p.name).toBe('Nutella');
    expect(p.brand).toBe('Ferrero');
    expect(p.per100.kcal).toBe(539);
    expect(p.servingGrams).toBe(15);
    expect(nutrientsForGrams(p, 15).kcal).toBe(81);
  });

  it('converts kJ when kcal is missing', () => {
    const p = parseOffProduct('1', { status: 1, product: { product_name: 'x', nutriments: { 'energy-kj_100g': 418.4 } } })!;
    expect(p.per100.kcal).toBe(100);
  });

  it('reports not found', async () => {
    const f = jest.fn(async () => json(200, { status: 0 }));
    await expect(lookupBarcode('8690000000001', f as unknown as typeof fetch)).rejects.toBeInstanceOf(LookupError);
  });

  it('looks up a barcode', async () => {
    const f = jest.fn(async () => json(200, sample));
    const p = await lookupBarcode('3017620422003', f as unknown as typeof fetch);
    expect(p.per100.fat).toBe(30.9);
    expect((f.mock.calls[0] as unknown[])[0]).toContain('/api/v2/product/3017620422003.json');
  });
});

const geminiReply = (obj: unknown) => json(200, { candidates: [{ content: { parts: [{ text: JSON.stringify(obj) }] } }] });

describe('AI', () => {
  it('parses fenced JSON', () => {
    expect(parseJsonText('```json\n{"a":1}\n```')).toEqual({ a: 1 });
    expect(parseJsonText('Sure! {"a":2} ok')).toEqual({ a: 2 });
    expect(() => parseJsonText('nope')).toThrow(AiError);
  });

  it('normalizes photo results', () => {
    const r = normalizePhotoResult({ isFood: true, items: [{ name: 'Lahmacun', portion: '1 adet', grams: '150', kcal: 320.4, protein: 14, carbs: 42, fat: 11, confidence: 2 }, { name: '' }] });
    expect(r.items).toHaveLength(1);
    expect(r.items[0].kcal).toBe(320);
    expect(r.items[0].grams).toBe(150);
    expect(r.items[0].confidence).toBe(1);
    expect(normalizePhotoResult({ isFood: false, items: [] }).isFood).toBe(false);
  });

  it('requires a key', async () => {
    await expect(analyzeFoodPhoto({}, 'abc')).rejects.toMatchObject({ kind: 'no-key' });
  });

  it('falls back to the next model on quota errors', async () => {
    const f = jest
      .fn<(url: string, init: any) => Promise<Response>>()
      .mockResolvedValueOnce(json(429, { error: 'quota' }))
      .mockResolvedValueOnce(geminiReply({ isFood: true, items: [{ name: 'Simit', portion: '1 adet', grams: 110, kcal: 320, protein: 10, carbs: 55, fat: 7, confidence: 0.9 }] }));
    const r = await analyzeFoodPhoto({ apiKey: 'k', models: ['m1', 'm2'] }, 'abc', '', f as unknown as typeof fetch);
    expect(r.items[0].name).toBe('Simit');
    expect(f.mock.calls[1][0]).toContain('/models/m2:generateContent');
    const body = JSON.parse(f.mock.calls[0][1].body);
    expect(body.contents[0].parts[0].inlineData.mimeType).toBe('image/jpeg');
    expect(body.generationConfig.responseMimeType).toBe('application/json');
    expect(f.mock.calls[0][1].headers['x-goog-api-key']).toBe('k');
  });

  it('reports quota exhaustion when all models are out', async () => {
    const f = jest.fn(async () => json(429, {}));
    await expect(analyzeFoodPhoto({ apiKey: 'k', models: ['a', 'b'] }, 'x', '', f as unknown as typeof fetch)).rejects.toMatchObject({ kind: 'quota' });
  });

  it('retries without schema on a 400 and detects bad keys', async () => {
    const f = jest
      .fn<(url: string, init: any) => Promise<Response>>()
      .mockResolvedValueOnce(json(400, { error: { message: 'Unknown name responseJsonSchema' } }))
      .mockResolvedValueOnce(geminiReply({ isFood: true, items: [] }));
    await analyzeFoodPhoto({ apiKey: 'k', models: ['m1'] }, 'x', '', f as unknown as typeof fetch);
    expect(JSON.parse(f.mock.calls[1][1].body).generationConfig.responseJsonSchema).toBeUndefined();
    const bad = jest.fn(async () => json(400, { error: { message: 'API key not valid' } }));
    await expect(analyzeFoodPhoto({ apiKey: 'k' }, 'x', '', bad as unknown as typeof fetch)).rejects.toMatchObject({ kind: 'invalid-key' });
  });

  it('uses a proxy without sending a key', async () => {
    const f = jest.fn(async () => geminiReply({ isFood: true, items: [] }));
    await analyzeFoodPhoto({ proxyUrl: 'https://proxy.example.com/', models: ['m'] }, 'x', '', f as unknown as typeof fetch);
    expect((f.mock.calls[0] as unknown[])[0]).toBe('https://proxy.example.com/v1beta/models/m:generateContent');
  });
});
