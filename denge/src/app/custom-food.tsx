import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';

import { Banner, Button, Chips, Input, Row, Screen, T } from '../components/ui';
import { CATEGORY_LABEL, type FoodCategory } from '../data/foods';
import { dayKey } from '../lib/date';
import { parseNum } from '../lib/format';
import type { MealType } from '../lib/types';
import { logFood } from '../services/actions';
import { useStore } from '../store';

export default function CustomFood() {
  const params = useLocalSearchParams<{ meal?: MealType; day?: string }>();
  const addCustom = useStore((s) => s.addCustomFood);
  const [name, setName] = useState('');
  const [portion, setPortion] = useState('1 porsiyon');
  const [grams, setGrams] = useState('100');
  const [kcal, setKcal] = useState('');
  const [p, setP] = useState('');
  const [cb, setCb] = useState('');
  const [f, setF] = useState('');
  const [cat, setCat] = useState<FoodCategory>('ana');
  const ok = name.trim().length > 1 && parseNum(kcal) > 0;

  const save = (alsoLog: boolean) => {
    const food = addCustom({
      name: name.trim(),
      category: cat,
      portion: portion.trim() || '1 porsiyon',
      grams: parseNum(grams) || 100,
      kcal: Math.round(parseNum(kcal)),
      protein: parseNum(p) || 0,
      carbs: parseNum(cb) || 0,
      fat: parseNum(f) || 0,
      tags: [],
    });
    if (alsoLog)
      logFood(params.day ?? dayKey(), {
        meal: params.meal ?? 'snack',
        name: food.name,
        portion: `1 × ${food.portion} (${food.grams} g)`,
        source: 'custom',
        foodId: food.id,
        kcal: food.kcal,
        protein: food.protein,
        carbs: food.carbs,
        fat: food.fat,
      });
    router.back();
  };

  return (
    <Screen title="Yeni yemek">
      <T dim>Ev yapımı tariflerini veya listede olmayan yemekleri kaydet; sonra aramada çıkar.</T>
      <Input label="Yemek adı" value={name} onChangeText={setName} placeholder="Ör. Annemin kısırı" />
      <Row>
        <Input label="Porsiyon" value={portion} onChangeText={setPortion} />
        <Input label="Gram" value={grams} onChangeText={setGrams} keyboardType="decimal-pad" suffix="g" />
      </Row>
      <Input label="Bir porsiyonun kalorisi" value={kcal} onChangeText={setKcal} keyboardType="decimal-pad" suffix="kcal" />
      <Row>
        <Input label="Protein" value={p} onChangeText={setP} keyboardType="decimal-pad" suffix="g" />
        <Input label="Karb." value={cb} onChangeText={setCb} keyboardType="decimal-pad" suffix="g" />
        <Input label="Yağ" value={f} onChangeText={setF} keyboardType="decimal-pad" suffix="g" />
      </Row>
      <T size={13} dim weight="600">
        Kategori
      </T>
      <Chips options={(Object.keys(CATEGORY_LABEL) as FoodCategory[]).map((k) => ({ label: CATEGORY_LABEL[k], value: k }))} value={cat} onChange={setCat} />
      <Banner text="Kaloriyi bilmiyorsan fotoğraf çekerek yapay zekâya tahmin ettirebilirsin." />
      <Button title="Kaydet ve öğüne ekle" disabled={!ok} onPress={() => save(true)} />
      <Button title="Sadece kaydet" variant="secondary" disabled={!ok} onPress={() => save(false)} />
    </Screen>
  );
}
