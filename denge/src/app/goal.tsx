import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';

import { Banner, Button, Card, Chips, Input, Screen, T } from '../components/ui';
import { useGamification, useToday } from '../hooks/useDerived';
import { fmtDec, fmtInt, parseNum } from '../lib/format';
import { computeTargets, makeMonthlyGoal, MAX_GAIN_KG_PER_MONTH, MAX_LOSS_KG_PER_MONTH } from '../lib/nutrition';
import { useStore } from '../store';
import { useColors } from '../theme';

type Kind = 'lose' | 'keep' | 'gain';

export default function GoalScreen() {
  const c = useColors();
  const today = useToday();
  const profile = useStore((s) => s.profile);
  const existing = useStore((s) => s.goal);
  const setGoal = useStore((s) => s.setGoal);
  const closeGoal = useStore((s) => s.closeGoal);
  const addWeight = useStore((s) => s.addWeight);
  const { goal: gp } = useGamification();
  const [weight, setWeight] = useState(fmtDec(profile.weightKg).replace(',', '.'));
  const params = useLocalSearchParams<{ kg?: string }>();
  const suggested = params.kg ? Number(params.kg) : NaN;
  const [kind, setKind] = useState<Kind>(Number.isFinite(suggested) && suggested > 0 ? 'gain' : 'lose');
  const [change, setChange] = useState(Number.isFinite(suggested) && suggested !== 0 ? String(Math.abs(suggested)) : '2');

  const w = parseNum(weight) || profile.weightKg;
  const delta = kind === 'keep' ? 0 : (kind === 'lose' ? -1 : 1) * Math.abs(parseNum(change) || 0);
  const goal = kind === 'keep' ? null : makeMonthlyGoal(today, w, Math.round((w + delta) * 10) / 10);
  const t = computeTargets({ ...profile, weightKg: w }, goal);

  const save = () => {
    if (existing) closeGoal({ goal: existing, finalWeight: profile.weightKg, achieved: !!gp?.achieved });
    if (Math.abs(w - profile.weightKg) >= 0.05) addWeight(w, today, 'manual');
    setGoal(goal);
    router.back();
  };

  return (
    <Screen title="Aylık hedef">
      <T dim>Önümüzdeki 30 gün için hedefini seç. Günlük kalori hedefin buna göre ayarlanır.</T>
      {Number.isFinite(suggested) ? <Banner icon="trail-sign" text="Genel hedefine göre bu ay için sağlıklı bir adım önerdik." /> : null}
      <Input label="Şu anki kilon" value={weight} onChangeText={setWeight} keyboardType="decimal-pad" suffix="kg" />
      <Chips
        options={[
          { label: '⬇️ Vermek', value: 'lose' as Kind },
          { label: '⚖️ Korumak', value: 'keep' as Kind },
          { label: '⬆️ Almak', value: 'gain' as Kind },
        ]}
        value={kind}
        onChange={(k) => {
          setKind(k);
          setChange(k === 'gain' ? '1' : '2');
        }}
      />
      {kind !== 'keep' ? (
        <>
          <Input label="Bu ay kaç kilo?" value={change} onChangeText={setChange} keyboardType="decimal-pad" suffix="kg" />
          <Chips
            options={(kind === 'lose' ? [1, 2, 3, 4] : [0.5, 1, 1.5, 2]).map((v) => ({ label: `${fmtDec(v)} kg`, value: String(v) }))}
            value={change}
            onChange={setChange}
          />
        </>
      ) : null}
      <Card>
        <T dim>30 gün sonraki hedef</T>
        <T size={26} weight="800" color={c.primary}>
          {fmtDec(goal?.targetWeight ?? w)} kg
        </T>
        <T dim>Günlük kalori hedefi</T>
        <T size={26} weight="800">
          {fmtInt(t.calories)} kcal
        </T>
        <T size={13} dim>
          Günde ~{fmtInt(Math.abs(t.dailyDelta))} kcal {t.dailyDelta >= 0 ? 'açık' : 'fazla'} · yaktığın kaloriler ayrıca eklenir.
        </T>
      </Card>
      {t.capped ? (
        <Banner
          tone="warning"
          text={`Sağlığın için ayda en fazla ${MAX_LOSS_KG_PER_MONTH} kg vermeni / ${MAX_GAIN_KG_PER_MONTH} kg almanı öneriyoruz; hedef kalorini güvenli sınırda tuttuk.`}
        />
      ) : null}
      {existing ? <Banner text="Mevcut hedefin geçmişe kaydedilip yenisi başlayacak." /> : null}
      <Button title="Hedefi kaydet" icon="flag" onPress={save} />
      <Button title="Genel hedef ve alışkanlıklar" variant="ghost" icon="trophy-outline" onPress={() => router.replace('/goals')} />
    </Screen>
  );
}
