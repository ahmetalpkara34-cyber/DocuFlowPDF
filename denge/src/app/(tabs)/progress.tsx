import { router } from 'expo-router';
import { useMemo, useState } from 'react';
import { useWindowDimensions, View } from 'react-native';

import { BarChart, Legend, LineChart } from '../../components/charts';
import { confirm } from '../../components/confirm';
import { Banner, Bar, Button, Card, H, IconButton, Input, ListItem, Row, Screen, Spacer, T } from '../../components/ui';
import { useGamification, useTargets, useToday } from '../../hooks/useDerived';
import { addDays, formatShortDate, WEEKDAYS_SHORT, weekdayMonFirst } from '../../lib/date';
import { fmtDec, fmtInt, parseNum } from '../../lib/format';
import { habitProgress } from '../../lib/habits';
import { longGoalProgress } from '../../lib/nutrition';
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
  const long = useStore((s) => s.longGoal);
  const habitGoals = useStore((s) => s.habits);
  const lp = long ? longGoalProgress(long, current) : null;
  const habits = habitProgress(habitGoals, byDay, today);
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
            <Banner text="Hedefin biraz gerisindesin. Sorun değil; küçük adımlar büyük fark yaratır. Bugün bir öğünü biraz hafiflet ya da kısa bir yürüyüş ekle. 🚶" />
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

      {long && lp ? (
        <Card>
          <Row>
            <H>🏔️ Genel hedef</H>
            <Spacer />
            <IconButton icon="create-outline" onPress={() => router.push('/goals')} label="Genel hedefi düzenle" />
          </Row>
          <Row>
            <T weight="800">{fmtDec(long.startWeight)} kg</T>
            <Spacer />
            <T size={20} weight="800" color={c.primary}>
              %{fmtInt(lp.percent)}
            </T>
            <Spacer />
            <T weight="800">{fmtDec(long.targetWeight)} kg</T>
          </Row>
          <View>
            <Bar value={lp.percent} max={100} height={14} />
            <Row style={{ justifyContent: 'space-between', marginTop: 4 }}>
              {[0, 25, 50, 75, 100].map((m) => (
                <T key={m} size={12} dim={lp.percent < m}>
                  {m === 0 ? '🚩' : lp.percent >= m ? (m === 100 ? '🏆' : '⭐') : '○'}
                </T>
              ))}
            </Row>
          </View>
          {lp.achieved ? (
            <Banner tone="success" text="Genel hedefine ulaştın! Bu büyük bir başarı. 🏆 Yeni bir hedef belirleyebilir ya da kilonu korumaya odaklanabilirsin." />
          ) : (
            <>
              <T dim>
                {fmtDec(lp.remainingKg)} kg kaldı · sağlıklı tempoyla yaklaşık {lp.monthsLeft} ay.
              </T>
              {!goal ? (
                <Button
                  title={`Bu ay ${fmtDec(Math.abs(lp.nextMonthKg))} kg ${lp.nextMonthKg < 0 ? 'ver' : 'al'}`}
                  small
                  variant="secondary"
                  icon="flag"
                  onPress={() => router.push({ pathname: '/goal', params: { kg: String(lp.nextMonthKg) } })}
                />
              ) : null}
            </>
          )}
        </Card>
      ) : null}

      <Card>
        <Row>
          <H>✨ Bu haftaki hedeflerin</H>
          <Spacer />
          <IconButton icon="create-outline" onPress={() => router.push('/goals')} label="Hedefleri düzenle" />
        </Row>
        {habits.length ? (
          habits.map((h) => (
            <View key={h.id} style={{ gap: 4 }}>
              <Row>
                <T style={{ flex: 1 }}>
                  {h.emoji} {h.title}
                </T>
                <T weight="700" color={h.complete ? c.success : c.text}>
                  {h.complete ? '✅' : `${h.done}/${h.target} ${h.unit}`}
                </T>
              </Row>
              <Bar value={h.done} max={h.target} height={8} />
            </View>
          ))
        ) : (
          <>
            <T dim>Kilonun yanında küçük alışkanlıklar da edin: haftada 3 gün hareket, her gün su, 10.000 adım…</T>
            <Button title={long ? 'Alışkanlık hedefi ekle' : 'Genel hedef ve alışkanlık ekle'} variant="secondary" icon="add" onPress={() => router.push('/goals')} />
          </>
        )}
      </Card>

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
