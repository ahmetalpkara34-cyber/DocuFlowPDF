import Ionicons from '@expo/vector-icons/Ionicons';
import { router } from 'expo-router';
import { useState } from 'react';
import { Pressable, Text, View } from 'react-native';

import { Ring } from '../../components/charts';
import { WaterGlasses } from '../../components/water';
import { confirm } from '../../components/confirm';
import { Banner, Bar, Card, H, IconButton, ListItem, Row, Screen, Spacer, T } from '../../components/ui';
import { useDaySummary, useGamification, useTargets, useToday } from '../../hooks/useDerived';
import { addDays, formatDayTitle } from '../../lib/date';
import { fmtDec, fmtInt } from '../../lib/format';
import { tipOfDay } from '../../lib/gamification';
import { MEALS, emptyDay, type MealType } from '../../lib/types';
import { deleteFood, logWater, reduceWater, undoWater } from '../../services/actions';
import { syncHealth } from '../../services/sync';
import { useStore } from '../../store';
import { useColors } from '../../theme';

export default function Today() {
  const c = useColors();
  const today = useToday();
  const [day, setDay] = useState(today);
  const isToday = day === today;
  const log = useStore((s) => s.days[day]) ?? emptyDay();
  const name = useStore((s) => s.profile.name);
  const health = useStore((s) => s.health);
  const quick = useStore((s) => s.waterQuickMl);
  const removeActivity = useStore((s) => s.removeActivity);
  const targets = useTargets();
  const sum = useDaySummary(day);
  const { streak } = useGamification();
  const [syncing, setSyncing] = useState(false);

  const over = sum.remaining < 0;
  const hour = new Date().getHours();
  const hello = hour < 6 ? 'İyi geceler' : hour < 12 ? 'Günaydın' : hour < 18 ? 'İyi günler' : 'İyi akşamlar';
  const addFor = (meal: MealType) => router.push({ pathname: '/add-food', params: { meal, day } });

  return (
    <Screen>
      <Row>
        <View style={{ flex: 1 }}>
          <T dim>{hello}{name ? `, ${name}` : ''} 👋</T>
          <Row gap={2}>
            <IconButton icon="chevron-back" onPress={() => setDay(addDays(day, -1))} label="Önceki gün" />
            <T size={22} weight="800">
              {formatDayTitle(day, today)}
            </T>
            {!isToday ? <IconButton icon="chevron-forward" onPress={() => setDay(addDays(day, 1))} label="Sonraki gün" /> : null}
          </Row>
        </View>
        <Pressable onPress={() => router.push('/rewards')}>
          <View style={{ alignItems: 'center', backgroundColor: c.card, borderRadius: 16, paddingHorizontal: 12, paddingVertical: 6, borderWidth: 1, borderColor: c.border }}>
            <Text style={{ fontSize: 22 }}>{streak.todayDone ? '🔥' : '🕯️'}</Text>
            <T size={13} weight="800">
              {streak.current} gün
            </T>
          </View>
        </Pressable>
      </Row>

      {isToday && !streak.todayDone && streak.current > 0 ? (
        <Banner tone="warning" icon="flame" text={`${streak.current} günlük serin seni bekliyor! Bugün bir öğün ekleyerek koru.`} />
      ) : null}

      {/* Calorie ring */}
      <Card style={{ alignItems: 'center' }}>
        <Ring size={200} stroke={18} progress={sum.budget > 0 ? sum.eaten.kcal / sum.budget : 0} color={over ? c.danger : c.primary}>
          <T size={34} weight="800" color={over ? c.danger : c.text}>
            {fmtInt(Math.abs(sum.remaining))}
          </T>
          <T dim>{over ? 'kcal fazla' : 'kcal kaldı'}</T>
        </Ring>
        <Row style={{ alignSelf: 'stretch', justifyContent: 'space-around' }}>
          <Stat label="Hedef" value={fmtInt(targets.calories)} icon="flag" color={c.textDim} />
          <T dim>+</T>
          <Stat label="Yakılan" value={fmtInt(sum.burned.total)} icon="flame" color={c.burn} />
          <T dim>−</T>
          <Stat label="Alınan" value={fmtInt(sum.eaten.kcal)} icon="restaurant" color={c.primary} />
        </Row>
        <View style={{ alignSelf: 'stretch', gap: 8 }}>
          <Macro label="Protein" value={sum.eaten.protein} goal={targets.proteinG} color={c.protein} />
          <Macro label="Karbonhidrat" value={sum.eaten.carbs} goal={targets.carbsG} color={c.carbs} />
          <Macro label="Yağ" value={sum.eaten.fat} goal={targets.fatG} color={c.fat} />
        </View>
      </Card>

      {/* Quick add */}
      <Row gap={8}>
        <QuickButton emoji="📸" label="Fotoğraf" onPress={() => router.push({ pathname: '/photo', params: { day } })} />
        <QuickButton emoji="🏷️" label="Barkod" onPress={() => router.push({ pathname: '/barcode', params: { day } })} />
        <QuickButton emoji="🔍" label="Ara" onPress={() => addFor(defaultMeal())} />
        <QuickButton emoji="🏃" label="Aktivite" onPress={() => router.push({ pathname: '/activity', params: { day } })} />
      </Row>

      {/* Water */}
      <Card>
        <Row>
          <Text style={{ fontSize: 22 }}>💧</Text>
          <H>Su</H>
          <Spacer />
          <T weight="700" color={c.water}>
            {fmtDec(sum.waterMl / 1000, 2)} / {fmtDec(targets.waterMl / 1000, 1)} L
          </T>
        </Row>
        <WaterGlasses ml={sum.waterMl} goalMl={targets.waterMl} />
        <Row gap={8} style={{ flexWrap: 'wrap' }}>
          <WaterBtn label={`−${quick} ml`} outline disabled={!sum.waterMl} onPress={() => reduceWater(quick, day)} />
          <WaterBtn label={`+${quick} ml`} onPress={() => logWater(quick, day)} />
          <WaterBtn label="+500 ml" onPress={() => logWater(500, day)} />
          <Spacer />
          {log.water.length ? <IconButton icon="arrow-undo" onPress={() => undoWater(day)} color={c.textDim} label="Son eklemeyi geri al" /> : null}
        </Row>
        {sum.waterGoal ? <T color={c.success} weight="600">Harika! Günlük su hedefine ulaştın. 🎉</T> : null}
      </Card>

      {/* Meals */}
      {MEALS.map((m) => {
        const items = log.foods.filter((f) => f.meal === m.id);
        const kcal = items.reduce((s, f) => s + f.kcal, 0);
        return (
          <Card key={m.id}>
            <Row>
              <Text style={{ fontSize: 22 }}>{m.emoji}</Text>
              <View style={{ flex: 1 }}>
                <H>{m.label}</H>
                <T size={12} dim>
                  Öneri: ~{fmtInt(Math.round((targets.calories * m.share) / 10) * 10)} kcal
                </T>
              </View>
              <T weight="700">{fmtInt(kcal)} kcal</T>
              <IconButton icon="add-circle" color={c.primary} size={30} onPress={() => addFor(m.id)} label={`${m.label} ekle`} />
            </Row>
            {items.map((f) => (
              <ListItem
                key={f.id}
                emoji={f.source === 'photo' ? '📸' : f.source === 'barcode' ? '🏷️' : f.source === 'plan' ? '📋' : '🍽️'}
                title={f.name}
                subtitle={`${f.portion} · P ${fmtDec(f.protein)} · K ${fmtDec(f.carbs)} · Y ${fmtDec(f.fat)}`}
                right={<T weight="600">{fmtInt(f.kcal)}</T>}
                onLongPress={async () => (await confirm('Silinsin mi?', f.name)) && deleteFood(day, f.id)}
              />
            ))}
          </Card>
        );
      })}

      {/* Burned */}
      <Card>
        <Row>
          <Text style={{ fontSize: 22 }}>🔥</Text>
          <H>Yakılan kalori</H>
          <Spacer />
          <T weight="800" color={c.burn}>
            {fmtInt(sum.burned.total)} kcal
          </T>
        </Row>
        {sum.burned.source === 'watch' || sum.burned.source === 'phone' ? (
          <>
            <T dim>
              Kaynak: {sum.burned.label}
              {log.health?.fromSteps ? ' (adımlardan tahmini)' : ''}
            </T>
            {log.health?.steps ? <T dim>👣 {fmtInt(log.health.steps)} adım</T> : null}
            {log.health?.workouts.map((w, i) => (
              <ListItem key={i} emoji={w.emoji} title={w.name} subtitle={`${w.minutes} dk${w.sourceName ? ` · ${w.sourceName}` : ''}`} right={w.kcal ? <T>{fmtInt(w.kcal)} kcal</T> : undefined} />
            ))}
          </>
        ) : (
          <T dim>
            {health.connected ? 'Saat veya sağlık uygulamasından henüz veri gelmedi. ' : 'Akıllı saat / sağlık uygulaması bağlı değil. '}
            Yaptığın sporu aşağıdan ekleyebilirsin.
          </T>
        )}
        {log.activities.map((a) => (
          <ListItem
            key={a.id}
            emoji={a.emoji}
            title={a.name}
            subtitle={`${a.minutes} dk · elle eklendi${sum.burned.source !== 'manual' && sum.burned.source !== 'none' && !a.countWithDevice ? ' · saat verisine dahil' : ''}`}
            right={<T>{fmtInt(a.kcal)} kcal</T>}
            onLongPress={async () => (await confirm('Silinsin mi?', a.name)) && removeActivity(day, a.id)}
          />
        ))}
        <Row gap={8}>
          <QuickButton emoji="➕" label="Aktivite ekle" onPress={() => router.push({ pathname: '/activity', params: { day } })} />
          {health.connected ? (
            <QuickButton
              emoji={syncing ? '⏳' : '🔄'}
              label="Senkronize et"
              onPress={async () => {
                setSyncing(true);
                await syncHealth();
                setSyncing(false);
              }}
            />
          ) : (
            <QuickButton emoji="⌚" label="Saat bağla" onPress={() => router.push('/health')} />
          )}
        </Row>
      </Card>

      <Card style={{ backgroundColor: c.primarySoft, borderColor: 'transparent' }}>
        <T weight="700">Günün ipucu</T>
        <T>{tipOfDay(day)}</T>
      </Card>
      <T size={12} dim center>
        Silmek için bir kaydın üzerine basılı tut.
      </T>
    </Screen>
  );
}

function defaultMeal(): MealType {
  const h = new Date().getHours();
  return h < 11 ? 'breakfast' : h < 16 ? 'lunch' : h < 22 ? 'dinner' : 'snack';
}

function Stat({ label, value, icon, color }: { label: string; value: string; icon: React.ComponentProps<typeof Ionicons>['name']; color: string }) {
  return (
    <View style={{ alignItems: 'center', gap: 2 }}>
      <Ionicons name={icon} size={18} color={color} />
      <T weight="800">{value}</T>
      <T size={12} dim>
        {label}
      </T>
    </View>
  );
}

function Macro({ label, value, goal, color }: { label: string; value: number; goal: number; color: string }) {
  return (
    <View style={{ gap: 4 }}>
      <Row>
        <T size={13} weight="600">
          {label}
        </T>
        <Spacer />
        <T size={13} dim>
          {fmtInt(value)} / {fmtInt(goal)} g
        </T>
      </Row>
      <Bar value={value} max={goal} color={color} />
    </View>
  );
}

function QuickButton({ emoji, label, onPress }: { emoji: string; label: string; onPress: () => void }) {
  const c = useColors();
  return (
    <Pressable
      onPress={onPress}
      style={({ pressed }) => ({
        flex: 1,
        alignItems: 'center',
        gap: 4,
        paddingVertical: 12,
        borderRadius: 16,
        backgroundColor: c.card,
        borderWidth: 1,
        borderColor: c.border,
        opacity: pressed ? 0.7 : 1,
      })}
    >
      <Text style={{ fontSize: 24 }}>{emoji}</Text>
      <T size={12} weight="600" center>
        {label}
      </T>
    </Pressable>
  );
}

function WaterBtn({ label, onPress, outline, disabled }: { label: string; onPress: () => void; outline?: boolean; disabled?: boolean }) {
  const c = useColors();
  return (
    <Pressable
      onPress={onPress}
      disabled={disabled}
      accessibilityRole="button"
      accessibilityLabel={label}
      style={({ pressed }) => ({
        backgroundColor: outline ? 'transparent' : c.water,
        borderWidth: 2,
        borderColor: c.water,
        borderRadius: 12,
        paddingVertical: 8,
        paddingHorizontal: 14,
        opacity: disabled ? 0.35 : pressed ? 0.7 : 1,
      })}
    >
      <Text style={{ color: outline ? c.water : '#fff', fontWeight: '800' }}>{label}</Text>
    </Pressable>
  );
}
