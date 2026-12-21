import { router } from 'expo-router';
import { useState } from 'react';

import { Banner, Button, Card, Chips, H, IconButton, Input, Screen, SwitchRow, T } from '../components/ui';
import { useToday } from '../hooks/useDerived';
import { fmtDec, parseNum } from '../lib/format';
import { DEFAULT_HABITS, HABIT_META, type HabitGoals } from '../lib/habits';
import { longGoalProgress } from '../lib/nutrition';
import { useStore } from '../store';
import { useColors } from '../theme';

/** General (long-term) weight goal + weekly habit goals. */
export default function GoalsScreen() {
  const c = useColors();
  const today = useToday();
  const current = useStore((s) => s.profile.weightKg);
  const long = useStore((s) => s.longGoal);
  const setLong = useStore((s) => s.setLongGoal);
  const habitsStored = useStore((s) => s.habits);
  const setHabits = useStore((s) => s.setHabits);
  const [useLong, setUseLong] = useState(!!long);
  const [target, setTarget] = useState(long ? String(long.targetWeight).replace('.', ',') : '');
  const [habits, setH] = useState<HabitGoals>({ ...DEFAULT_HABITS, ...habitsStored });

  const kg = parseNum(target);
  const validLong = kg > 30 && kg < 300 && Math.abs(kg - current) >= 1;
  const preview = validLong ? longGoalProgress({ startDay: today, startWeight: current, targetWeight: kg }, current) : null;

  const save = () => {
    if (!useLong) setLong(null);
    else if (validLong) {
      const same = long && long.targetWeight === kg;
      setLong(same ? long : { startDay: today, startWeight: current, targetWeight: kg });
    }
    setHabits(habits);
    router.back();
  };

  return (
    <Screen title="Hedeflerim" headerRight={() => <IconButton icon="close" onPress={() => router.back()} label="Kapat" />}>
      <Card>
        <H>🏔️ Genel hedef</H>
        <T dim>Ulaşmak istediğin asıl kilo. Aylık hedeflerin bu büyük hedefe giden basamaklardır.</T>
        <SwitchRow title="Genel hedefim var" value={useLong} onChange={setUseLong} />
        {useLong ? (
          <>
            <Input label="Hedef kilon" value={target} onChangeText={setTarget} keyboardType="decimal-pad" suffix="kg" placeholder={`Şu an ${fmtDec(current)} kg`} />
            {preview ? (
              <T dim>
                {fmtDec(preview.remainingKg)} kg {kg < current ? 'vermen' : 'alman'} gerekiyor · sağlıklı tempoyla ~{preview.monthsLeft} ay. 🌱
              </T>
            ) : target ? (
              <Banner tone="warning" text="Şu anki kilondan en az 1 kg farklı, geçerli bir hedef yaz." />
            ) : null}
          </>
        ) : null}
      </Card>

      <Card>
        <H>✨ Alışkanlık hedefleri</H>
        <T dim>Sadece kilo değil! Her hafta yeniden başlar; tamamladıkça İlerleme sekmesinde yıldız toplarsın.</T>
        {(Object.keys(HABIT_META) as (keyof HabitGoals)[]).map((id) => {
          const m = HABIT_META[id];
          const v = habits[id];
          return (
            <Card key={id} style={{ backgroundColor: c.cardAlt, borderColor: 'transparent', gap: 8 }}>
              <SwitchRow
                title={`${m.emoji} ${m.title(v ?? m.options[1])}`}
                subtitle={id === 'steps' ? 'Telefonun veya saatin bağlıysa adımlar otomatik sayılır.' : undefined}
                value={!!v}
                onChange={(on) => setH((h) => ({ ...h, [id]: on ? m.options[1] : null }))}
              />
              {v ? (
                <Chips options={m.options.map((o) => ({ label: id === 'steps' ? o.toLocaleString('tr-TR') : `${o} gün`, value: o }))} value={v} onChange={(o) => setH((h) => ({ ...h, [id]: o }))} />
              ) : null}
            </Card>
          );
        })}
      </Card>

      <Button title="Kaydet" icon="checkmark" disabled={useLong && !validLong} onPress={save} />
      <Button title="Aylık hedefi düzenle" variant="ghost" onPress={() => router.replace('/goal')} />
    </Screen>
  );
}
