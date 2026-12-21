import { router } from 'expo-router';
import { useMemo, useState } from 'react';
import { useWindowDimensions, View } from 'react-native';

import { BarChart, Legend, LineChart } from '../../components/charts';
import { confirm } from '../../components/confirm';
import { Banner, Bar, Button, Card, H, Input, ListItem, Row, Screen, Spacer, T } from '../../components/ui';
import { useGamification, useTargets, useToday } from '../../hooks/useDerived';
import { addDays, formatShortDate, WEEKDAYS_SHORT, weekdayMonFirst } from '../../lib/date';
import { fmtDec, fmtInt, parseNum } from '../../lib/format';
import { logWeight } from '../../services/actions';
import { useStore } from '../../store';
import { useColors } from '../../theme';

export default function Progress() {
  const c = useColors();
  const { width } = useWindowDimensions();
  const chartW = Math.min(width, 600) - 64;
  const today = useToday();
  const targets = useTargets();
  const { byDay, goal: gp } = useGamification();
  const goal = useStore((s) => s.goal);
  const weights = useStore((s) => s.weights);
  const removeWeight = useStore((s) => s.removeWeight);
  const history = useStore((s) => s.goalHistory);
  const current = useStore((s) => s.profile.weightKg);
  const [w, setW] = useState('');

  const week = useMemo(
    () =>
      Array.from({ length: 7 }, (_, i) => {
        const d = addDays(today, i - 6);
        const s = byDay[d];
        return { day: d, label: WEEKDAYS_SHORT[weekdayMonFirst(d)], eaten: s?.eaten.kcal ?? 0, burned: s?.burned.total ?? 0, logged: !!s?.logged };
      }),
    [byDay, today],
  );
  const loggedDays = week.filter((d) => d.logged);
  const avgEaten = loggedDays.length ? loggedDays.reduce((a, d) => a + d.eaten, 0) / loggedDays.length : 0;
  const avgBurned = week.reduce((a, d) => a + d.burned, 0) / 7;

  const recent = weights.slice(-30);
  const points = recent.map((x) => ({ label: formatShortDate(x.day), value: x.kg }));

  return (
    <Screen>
      <T size={26} weight="800">
        İlerleme
      </T>

      {goal && gp ? (
        <Card>
          <Row>
            <H>Aylık hedef</H>
            <Spacer />
            <T dim>{gp.done ? 'Süre doldu' : `${gp.daysLeft} gün kaldı`}</T>
          </Row>
          <Row>
            <View style={{ alignItems: 'center' }}>
              <T size={12} dim>
                Başlangıç
              </T>
              <T weight="800">{fmtDec(goal.startWeight)} kg</T>
            </View>
            <Spacer />
            <View style={{ alignItems: 'center' }}>
              <T size={12} dim>
                Şu an
              </T>
              <T size={22} weight="800" color={c.primary}>
                {fmtDec(current)} kg
              </T>
            </View>
            <Spacer />
            <View style={{ alignItems: 'center' }}>
              <T size={12} dim>
                Hedef
              </T>
              <T weight="800">{fmtDec(goal.targetWeight)} kg</T>
            </View>
          </Row>
          <Bar value={gp.percent} max={100} height={12} />
          <T dim>
            %{fmtInt(gp.percent)} tamamlandı · bugün beklenen: {fmtDec(gp.expectedToday)} kg
          </T>
          {gp.achieved ? (
            <Banner tone="success" text="Hedefine ulaştın! 🎉 Yeni bir aylık hedef belirleyebilirsin." />
          ) : gp.onTrack ? (
            <Banner tone="success" text="Harika gidiyorsun, tam planında ilerliyorsun. 💪" />
          ) : (
            <Banner text="Hedefin biraz gerisindesin. Sorun değil; küçük adımlar büyük fark yaratır. Plan sekmesinde sana uygun menüler var." />
          )}
          <Button title={gp.done || gp.achieved ? 'Yeni aylık hedef' : 'Hedefi düzenle'} variant="secondary" onPress={() => router.push('/goal')} />
        </Card>
      ) : (
        <Card>
          <H>Aylık hedef yok</H>
          <T dim>Şu an kilonu koruyorsun. Bu ay için bir hedef belirlemek ister misin?</T>
          <Button title="Aylık hedef belirle" onPress={() => router.push('/goal')} />
        </Card>
      )}

      <Card>
        <H>Kilo</H>
        <Row>
          <View style={{ flex: 1 }}>
            <Input value={w} onChangeText={setW} placeholder={`Bugünkü kilon (ör. ${fmtDec(current)})`} keyboardType="decimal-pad" suffix="kg" />
          </View>
          <Button
            title="Kaydet"
            small
            disabled={!(parseNum(w) > 30)}
            onPress={() => {
              logWeight(Math.round(parseNum(w) * 10) / 10, today);
              setW('');
            }}
          />
        </Row>
        {points.length >= 2 ? (
          <LineChart points={points} goal={goal?.targetWeight} width={chartW} />
        ) : (
          <T dim>Grafiği görmek için birkaç gün kilonu kaydet. Akıllı tartın Apple Sağlık / Health Connect’e bağlıysa otomatik gelir.</T>
        )}
        {weights
          .slice(-5)
          .reverse()
          .map((x) => (
            <ListItem
              key={x.day}
              emoji={x.source === 'health' ? '⌚' : '⚖️'}
              title={`${fmtDec(x.kg)} kg`}
              subtitle={formatShortDate(x.day)}
              onLongPress={async () => (await confirm('Silinsin mi?', `${formatShortDate(x.day)}: ${fmtDec(x.kg)} kg`)) && removeWeight(x.day)}
            />
          ))}
      </Card>

      <Card>
        <H>Son 7 gün</H>
        <BarChart data={week} target={targets.calories} width={chartW} />
        <Legend
          items={[
            { color: c.primary, label: 'Alınan' },
            { color: c.burn, label: 'Yakılan' },
            { color: c.accent, label: 'Hedef' },
          ]}
        />
        <Row>
          <View style={{ flex: 1 }}>
            <T size={12} dim>
              Ort. alınan
            </T>
            <T weight="800">{fmtInt(avgEaten)} kcal</T>
          </View>
          <View style={{ flex: 1 }}>
            <T size={12} dim>
              Ort. yakılan
            </T>
            <T weight="800">{fmtInt(avgBurned)} kcal</T>
          </View>
          <View style={{ flex: 1 }}>
            <T size={12} dim>
              Kayıtlı gün
            </T>
            <T weight="800">{loggedDays.length}/7</T>
          </View>
        </Row>
      </Card>

      {history.length ? (
        <Card>
          <H>Geçmiş hedefler</H>
          {history
            .slice()
            .reverse()
            .map((h, i) => (
              <ListItem
                key={i}
                emoji={h.achieved ? '🏆' : '🌱'}
                title={`${fmtDec(h.goal.startWeight)} → ${fmtDec(h.goal.targetWeight)} kg`}
                subtitle={`${formatShortDate(h.goal.startDay)} – ${formatShortDate(h.goal.endDay)} · bitiş: ${fmtDec(h.finalWeight)} kg`}
              />
            ))}
        </Card>
      ) : null}
    </Screen>
  );
}
