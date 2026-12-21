import { router } from 'expo-router';
import { useEffect, useState } from 'react';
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

  useEffect(() => {
    if (!plan || Math.abs(plan.targetKcal - targets.calories) > 150) setPlan(generateLocalPlan(targets.calories, prefs));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [targets.calories]);

  if (!plan) return null;
  const d = plan.days[dayIdx % plan.days.length];

  const makeAi = async () => {
    setBusy(true);
    setMsg(null);
    try {
      const cfg = await getAiConfig();
      const kind = !goal ? 'maintain' : goal.targetWeight < goal.startWeight ? 'lose' : goal.targetWeight > goal.startWeight ? 'gain' : 'maintain';
      const p = await generateAiPlan(cfg, { targetKcal: targets.calories, proteinG: targets.proteinG, days: 7, prefs, goal: kind });
      setPlan(p);
      setMsg('Yapay zekâ sana özel yeni bir haftalık plan hazırladı. ✨');
    } catch (e) {
      const err = e as AiError;
      if (err.kind === 'no-key' || err.kind === 'invalid-key') {
        setMsg('Yapay zekâ planı için ücretsiz bir anahtar gerekiyor. O zamana kadar çevrimdışı planlayıcı çalışmaya devam eder.');
        router.push('/ai-settings');
      } else setMsg(err.message || 'Plan oluşturulamadı.');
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

  return (
    <Screen>
      <Row>
        <View style={{ flex: 1 }}>
          <T size={26} weight="800">
            Yemek planı
          </T>
          <T dim>
            Günlük ~{fmtInt(plan.targetKcal)} kcal · {plan.source === 'ai' ? '✨ Yapay zekâ' : '📋 Çevrimdışı planlayıcı'}
          </T>
        </View>
        <IconButton icon="options" onPress={() => setShowPrefs((v) => !v)} label="Tercihler" />
      </Row>

      {showPrefs ? (
        <Card>
          <H>Tercihlerin</H>
          <SwitchRow title="Vejetaryen" value={prefs.vegetarian} onChange={(v) => setPrefs({ ...prefs, vegetarian: v })} />
          <SwitchRow title="Vegan" value={prefs.vegan} onChange={(v) => setPrefs({ ...prefs, vegan: v })} />
          <SwitchRow title="Glutensiz" value={prefs.glutenFree} onChange={(v) => setPrefs({ ...prefs, glutenFree: v })} />
          <SwitchRow title="Laktozsuz" value={prefs.lactoseFree} onChange={(v) => setPrefs({ ...prefs, lactoseFree: v })} />
          <Input label="Sevmediklerin / alerjilerin" value={prefs.dislikes} onChangeText={(t) => setPrefs({ ...prefs, dislikes: t })} placeholder="Ör. balık, patlıcan, acı" />
          <Button title="Bu tercihlerle yeni plan" variant="secondary" onPress={() => setPlan(generateLocalPlan(targets.calories, prefs))} />
        </Card>
      ) : null}

      <Row gap={8}>
        <Button title="✨ Yapay zekâ ile oluştur" onPress={makeAi} loading={busy} style={{ flex: 1 }} />
        <Button title="Karıştır" icon="shuffle" variant="secondary" onPress={() => setPlan(generateLocalPlan(targets.calories, prefs))} />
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
