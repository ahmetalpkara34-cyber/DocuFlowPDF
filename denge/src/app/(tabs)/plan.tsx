import { router } from 'expo-router';
import { useState } from 'react';
import { Text, View } from 'react-native';

import { info } from '../../components/confirm';
import { Banner, Button, Card, Chip, H, IconButton, Input, Row, Screen, Spacer, SwitchRow, T } from '../../components/ui';
import { useTargets, useToday } from '../../hooks/useDerived';
import { AiError, generateAiPlan } from '../../lib/ai';
import { WEEKDAYS_SHORT, weekdayMonFirst } from '../../lib/date';
import { fmtInt } from '../../lib/format';
import { generateLocalPlan, swapMeal, type PlanMeal } from '../../lib/mealPlanner';
import { MEALS } from '../../lib/types';
import { logFood } from '../../services/actions';
import { getAiConfig } from '../../services/aiConfig';
import { useStore } from '../../store';
import { useColors } from '../../theme';

export default function Plan() {
  const c = useColors();
  const today = useToday();
  const targets = useTargets();
  const plan = useStore((s) => s.plan);
  const setPlan = useStore((s) => s.setPlan);
  const prefs = useStore((s) => s.planPrefs);
  const setPrefs = useStore((s) => s.setPlanPrefs);
  const goal = useStore((s) => s.goal);
  const [dayIdx, setDayIdx] = useState(weekdayMonFirst(today));
  const [showPrefs, setShowPrefs] = useState(false);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);
  const [logged, setLogged] = useState<string[]>([]);

  const make = () => {
    setPlan(generateLocalPlan(targets.calories, prefs));
    setMsg(null);
    setLogged([]);
  };
  const stale = plan ? Math.abs(plan.targetKcal - targets.calories) > 150 : false;


  const makeAi = async () => {
    setBusy(true);
    setMsg(null);
    try {
      const cfg = await getAiConfig();
      const kind = !goal ? 'maintain' : goal.targetWeight < goal.startWeight ? 'lose' : goal.targetWeight > goal.startWeight ? 'gain' : 'maintain';
      const p = await generateAiPlan(cfg, { targetKcal: targets.calories, proteinG: targets.proteinG, days: 7, prefs, goal: kind });
      setPlan(p);
      setLogged([]);
      setMsg('Sana özel yeni bir haftalık menü hazır. ✨');
    } catch (e) {
      const err = e as AiError;
      if (err.kind === 'no-key' || err.kind === 'invalid-key') {
        setMsg('Sana özel menü için ücretsiz bir anahtar gerekiyor. O zamana kadar “Menü oluştur” ile hazır menü alabilirsin.');
        router.push('/ai-settings');
      } else setMsg(err.message || 'Menü oluşturulamadı.');
    } finally {
      setBusy(false);
    }
  };

  const logMeal = (m: PlanMeal) => {
    for (const it of m.items) {
      logFood(today, { meal: m.meal, name: it.name, portion: it.portion, source: 'plan', foodId: it.foodId, kcal: it.kcal, protein: it.protein, carbs: it.carbs, fat: it.fat });
    }
    setLogged((l) => [...l, `${dayIdx}-${m.meal}`]);
    info('Eklendi', `${m.title} bugünkü ${MEALS.find((x) => x.id === m.meal)?.label.toLowerCase()} öğününe eklendi.`);
  };

  const prefsCard = showPrefs ? (
    <Card>
      <H>Tercihlerin</H>
      <SwitchRow title="Vejetaryen" value={prefs.vegetarian} onChange={(v) => setPrefs({ ...prefs, vegetarian: v })} />
      <SwitchRow title="Vegan" value={prefs.vegan} onChange={(v) => setPrefs({ ...prefs, vegan: v })} />
      <SwitchRow title="Glutensiz" value={prefs.glutenFree} onChange={(v) => setPrefs({ ...prefs, glutenFree: v })} />
      <SwitchRow title="Laktozsuz" value={prefs.lactoseFree} onChange={(v) => setPrefs({ ...prefs, lactoseFree: v })} />
      <Input label="Sevmediklerin / alerjilerin" value={prefs.dislikes} onChangeText={(t) => setPrefs({ ...prefs, dislikes: t })} placeholder="Ör. balık, patlıcan, acı" />
    </Card>
  ) : null;

  const header = (
    <Row>
      <View style={{ flex: 1 }}>
        <T size={26} weight="800">
          Yemek planı
        </T>
        <T dim>{plan ? `Günlük ~${fmtInt(plan.targetKcal)} kcal` : 'İstediğin zaman haftalık menünü oluştur'}</T>
      </View>
      <IconButton icon="options" onPress={() => setShowPrefs((v) => !v)} label="Tercihler" />
    </Row>
  );

  if (!plan) {
    return (
      <Screen>
        {header}
        {prefsCard}
        <Card style={{ alignItems: 'center', gap: 12, paddingVertical: 28 }}>
          <Text style={{ fontSize: 56 }}>🍽️</Text>
          <T size={18} weight="800" center>
            Henüz bir menün yok
          </T>
          <T dim center>
            Günlük ~{fmtInt(targets.calories)} kcal hedefine uygun 7 günlük bir menü hazırlayalım. Önce sağ üstten tercihlerini (vejetaryen, alerji…) seçebilirsin.
          </T>
          <Button title="Menü oluştur" icon="restaurant" onPress={make} style={{ alignSelf: 'stretch' }} />
          <Button title="✨ Bana özel menü" variant="secondary" onPress={makeAi} loading={busy} style={{ alignSelf: 'stretch' }} />
        </Card>
        {msg ? <Banner text={msg} /> : null}
      </Screen>
    );
  }
  const d = plan.days[dayIdx % plan.days.length];

  return (
    <Screen>
      {header}
      {prefsCard}
      {stale ? (
        <Banner
          tone="warning"
          icon="refresh"
          text={`Kalori hedefin değişti (şimdi ~${fmtInt(targets.calories)} kcal). İstersen aşağıdan yeni menü oluşturabilirsin.`}
        />
      ) : null}
      <Row gap={8}>
        <Button title="Yeni menü" icon="shuffle" onPress={make} style={{ flex: 1 }} />
        <Button title="✨ Bana özel" variant="secondary" onPress={makeAi} loading={busy} style={{ flex: 1 }} />
        <IconButton icon="trash-outline" onPress={() => setPlan(null)} color={c.textDim} label="Menüyü sil" />
      </Row>
      {msg ? <Banner text={msg} /> : null}
      {plan.note ? <Banner icon="chatbubble-ellipses" text={plan.note} /> : null}

      <Row gap={6} style={{ flexWrap: 'wrap' }}>
        {plan.days.map((_, i) => (
          <Chip key={i} label={`${WEEKDAYS_SHORT[i % 7]}${i === weekdayMonFirst(today) ? ' •' : ''}`} selected={i === dayIdx} onPress={() => setDayIdx(i)} />
        ))}
      </Row>

      <Card style={{ backgroundColor: c.primarySoft, borderColor: 'transparent' }}>
        <Row>
          <T weight="700">Günün toplamı</T>
          <Spacer />
          <T weight="800">{fmtInt(d.total.kcal)} kcal</T>
        </Row>
        <T size={13} dim>
          Protein {fmtInt(d.total.protein)} g · Karbonhidrat {fmtInt(d.total.carbs)} g · Yağ {fmtInt(d.total.fat)} g
        </T>
      </Card>

      {d.meals.map((m) => {
        const meta = MEALS.find((x) => x.id === m.meal)!;
        const done = logged.includes(`${dayIdx}-${m.meal}`);
        return (
          <Card key={m.meal}>
            <Row>
              <Text style={{ fontSize: 22 }}>{meta.emoji}</Text>
              <View style={{ flex: 1 }}>
                <T size={12} dim weight="700">
                  {meta.label.toUpperCase()}
                </T>
                <T size={16} weight="800">
                  {m.title}
                </T>
              </View>
              <T weight="700">{fmtInt(m.kcal)} kcal</T>
            </Row>
            {m.items.map((it, i) => (
              <Row key={i}>
                <T dim>•</T>
                <T style={{ flex: 1 }}>
                  {it.name} <T dim>({it.portion})</T>
                </T>
                <T size={13} dim>
                  {fmtInt(it.kcal)}
                </T>
              </Row>
            ))}
            <Row gap={8}>
              <Button title={done ? 'Eklendi ✓' : 'Bugüne ekle'} small icon={done ? undefined : 'add'} disabled={done} onPress={() => logMeal(m)} style={{ flex: 1 }} />
              <Button title="Değiştir" small variant="secondary" icon="swap-horizontal" onPress={() => setPlan(swapMeal(plan, dayIdx, m.meal, prefs))} />
            </Row>
          </Card>
        );
      })}
      <T size={12} dim center>
        Plan bir öneridir; sağlık durumun varsa bir diyetisyene danış.
      </T>
    </Screen>
  );
}
