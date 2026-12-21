import { router, useLocalSearchParams } from 'expo-router';
import { useMemo, useState } from 'react';
import { FlatList, KeyboardAvoidingView, Platform, Pressable, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Stack } from 'expo-router';

import { Button, Card, Chip, Chips, IconButton, Input, ListItem, Row, Spacer, Stepper, T, haptic } from '../components/ui';
import { CATEGORY_LABEL, FOOD_BY_ID, FOODS, type Food } from '../data/foods';
import { dayKey } from '../lib/date';
import { fmtDec, fmtInt, parseNum } from '../lib/format';
import { searchFoods } from '../lib/foodSearch';
import { MEALS, scaleNutrients, type MealType } from '../lib/types';
import { logFood } from '../services/actions';
import { useStore } from '../store';
import { useColors } from '../theme';

type Tab = 'recent' | 'fav' | 'all' | 'quick';

export default function AddFood() {
  const c = useColors();
  const params = useLocalSearchParams<{ meal?: MealType; day?: string }>();
  const day = params.day ?? dayKey();
  const [meal, setMeal] = useState<MealType>(params.meal ?? 'snack');
  const [q, setQ] = useState('');
  const [tab, setTab] = useState<Tab>('recent');
  const [picked, setPicked] = useState<Food | null>(null);
  const custom = useStore((s) => s.customFoods);
  const recentIds = useStore((s) => s.recentFoodIds);
  const favIds = useStore((s) => s.favoriteFoodIds);
  const toggleFav = useStore((s) => s.toggleFavorite);
  const [added, setAdded] = useState(0);

  const byId = useMemo(() => ({ ...FOOD_BY_ID, ...Object.fromEntries(custom.map((f) => [f.id, f])) }), [custom]);
  const list = useMemo(() => {
    if (q.trim()) return searchFoods(q, custom, 60);
    if (tab === 'recent') return recentIds.map((id) => byId[id]).filter(Boolean);
    if (tab === 'fav') return favIds.map((id) => byId[id]).filter(Boolean);
    return [...custom, ...FOODS];
  }, [q, tab, custom, recentIds, favIds, byId]);

  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: c.bg }} edges={['bottom']}>
      <Stack.Screen options={{ title: 'Yemek ekle' }} />
      <KeyboardAvoidingView style={{ flex: 1 }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <View style={{ padding: 16, gap: 10 }}>
          <Chips options={MEALS.map((m) => ({ label: `${m.emoji} ${m.label}`, value: m.id }))} value={meal} onChange={setMeal} />
          <Input placeholder="Yemek ara: mercimek, pilav, elma…" value={q} onChangeText={setQ} autoFocus={false} returnKeyType="search" />
          <Row gap={8}>
            <MiniAction emoji="📸" label="Fotoğraf" onPress={() => router.push({ pathname: '/photo', params: { day, meal } })} />
            <MiniAction emoji="🏷️" label="Barkod" onPress={() => router.push({ pathname: '/barcode', params: { day, meal } })} />
            <MiniAction emoji="✏️" label="Yeni yemek" onPress={() => router.push({ pathname: '/custom-food', params: { day, meal } })} />
          </Row>
          {!q ? (
            <Row gap={8}>
              <Chip label="Son" selected={tab === 'recent'} onPress={() => setTab('recent')} />
              <Chip label="⭐ Favori" selected={tab === 'fav'} onPress={() => setTab('fav')} />
              <Chip label="Tümü" selected={tab === 'all'} onPress={() => setTab('all')} />
              <Chip label="⚡ Hızlı" selected={tab === 'quick'} onPress={() => setTab('quick')} />
            </Row>
          ) : null}
          {added ? (
            <T color={c.success} weight="600">
              ✓ {added} yemek eklendi
            </T>
          ) : null}
        </View>
        {tab === 'quick' && !q ? (
          <QuickAdd
            onAdd={(name, kcal) => {
              logFood(day, { meal, name, portion: 'hızlı ekleme', source: 'quick', kcal, protein: 0, carbs: 0, fat: 0 });
              setAdded((n) => n + 1);
            }}
          />
        ) : (
          <FlatList
            data={list}
            keyExtractor={(f) => f.id}
            contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: picked ? 320 : 40 }}
            keyboardShouldPersistTaps="handled"
            ListEmptyComponent={
              <T dim center style={{ padding: 20 }}>
                {q ? 'Bulunamadı. “Yeni yemek” ile kendi yemeğini ekleyebilir ya da fotoğraf çekebilirsin.' : tab === 'fav' ? 'Henüz favori yok. Bir yemeği seçip ⭐ simgesine dokun.' : 'Henüz yemek eklemedin. Aramaya başla!'}
              </T>
            }
            renderItem={({ item }) => (
              <ListItem
                title={item.name}
                subtitle={`${item.portion} (${item.grams} g) · ${CATEGORY_LABEL[item.category]}`}
                right={<T weight="700">{fmtInt(item.kcal)}</T>}
                onPress={() => {
                  haptic();
                  setPicked(item);
                }}
              />
            )}
          />
        )}
        <View style={{ padding: 16, paddingTop: 0 }}>{added && !picked ? <Button title="Bitti" onPress={() => router.back()} /> : null}</View>
        {picked ? (
          <PortionSheet
            food={picked}
            fav={favIds.includes(picked.id)}
            onFav={() => toggleFav(picked.id)}
            onClose={() => setPicked(null)}
            onAdd={(mult) => {
              const n = scaleNutrients(picked, mult);
              logFood(day, {
                meal,
                name: picked.name,
                portion: `${fmtDec(mult, 2)} × ${picked.portion} (${Math.round(picked.grams * mult)} g)`,
                source: picked.id.startsWith('custom-') ? 'custom' : 'search',
                foodId: picked.id,
                ...n,
              });
              haptic('success');
              setPicked(null);
              setAdded((x) => x + 1);
            }}
          />
        ) : null}
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}

function MiniAction({ emoji, label, onPress }: { emoji: string; label: string; onPress: () => void }) {
  const c = useColors();
  return (
    <Pressable
      onPress={onPress}
      style={({ pressed }) => ({ flex: 1, flexDirection: 'row', gap: 6, alignItems: 'center', justifyContent: 'center', padding: 10, borderRadius: 12, backgroundColor: c.card, borderWidth: 1, borderColor: c.border, opacity: pressed ? 0.7 : 1 })}
    >
      <Text>{emoji}</Text>
      <T size={13} weight="600">
        {label}
      </T>
    </Pressable>
  );
}

export function PortionSheet({ food, onAdd, onClose, fav, onFav }: { food: Food; onAdd: (mult: number) => void; onClose: () => void; fav?: boolean; onFav?: () => void }) {
  const c = useColors();
  const [mult, setMult] = useState(1);
  const [grams, setGrams] = useState('');
  const effective = grams ? parseNum(grams) / food.grams : mult;
  const n = scaleNutrients(food, effective || 0);
  return (
    <View style={{ position: 'absolute', left: 0, right: 0, bottom: 0, padding: 12 }}>
      <Card style={{ gap: 12, shadowColor: '#000', shadowOpacity: 0.2, shadowRadius: 20, elevation: 12 }}>
        <Row>
          <View style={{ flex: 1 }}>
            <T size={18} weight="800">
              {food.name}
            </T>
            <T dim>
              1 porsiyon = {food.portion} ({food.grams} g)
            </T>
          </View>
          {onFav ? <IconButton icon={fav ? 'star' : 'star-outline'} color={c.warning} onPress={onFav} label="Favori" /> : null}
          <IconButton icon="close" onPress={onClose} label="Kapat" />
        </Row>
        <Row>
          <Stepper value={mult} step={0.25} min={0.25} max={10} onChange={(v) => { setMult(v); setGrams(''); }} format={(v) => `${fmtDec(v, 2)}×`} />
          <Spacer />
          <View style={{ width: 110 }}>
            <Input value={grams} onChangeText={setGrams} placeholder={`${Math.round(food.grams * mult)}`} keyboardType="decimal-pad" suffix="g" />
          </View>
        </Row>
        <Row style={{ justifyContent: 'space-between' }}>
          <Nut label="kcal" v={fmtInt(n.kcal)} color={c.primary} />
          <Nut label="Protein" v={`${fmtDec(n.protein)} g`} color={c.protein} />
          <Nut label="Karb." v={`${fmtDec(n.carbs)} g`} color={c.carbs} />
          <Nut label="Yağ" v={`${fmtDec(n.fat)} g`} color={c.fat} />
        </Row>
        <Button title="Ekle" icon="add" disabled={!(effective > 0)} onPress={() => onAdd(effective)} />
      </Card>
    </View>
  );
}

function Nut({ label, v, color }: { label: string; v: string; color: string }) {
  return (
    <View style={{ alignItems: 'center' }}>
      <T weight="800" color={color}>
        {v}
      </T>
      <T size={12} dim>
        {label}
      </T>
    </View>
  );
}

function QuickAdd({ onAdd }: { onAdd: (name: string, kcal: number) => void }) {
  const [name, setName] = useState('');
  const [kcal, setKcal] = useState('');
  const v = parseNum(kcal);
  return (
    <View style={{ padding: 16, gap: 12 }}>
      <T dim>Kalorisini bildiğin bir şeyi hızlıca ekle.</T>
      <Input label="Ne yedin?" value={name} onChangeText={setName} placeholder="Ör. Kafede kurabiye" />
      <Input label="Kalori" value={kcal} onChangeText={setKcal} keyboardType="number-pad" suffix="kcal" />
      <Button
        title="Ekle"
        disabled={!(v > 0)}
        onPress={() => {
          onAdd(name.trim() || 'Hızlı ekleme', Math.round(v));
          setName('');
          setKcal('');
        }}
      />
    </View>
  );
}
