import { useState } from 'react';
import { Modal, Pressable, Text, View } from 'react-native';

import { Bar, Button, Card, H, Row, Screen, Spacer, T } from '../../components/ui';
import { useGamification, useToday } from '../../hooks/useDerived';
import { addDays, monthName, parseDayKey, WEEKDAYS_SHORT, weekdayMonFirst, dayKey } from '../../lib/date';
import { BADGES, FREEZE_EVERY, LEVELS, MAX_FREEZES, PLOT_EMOJI, plotFor, THEMES, type Badge } from '../../lib/gamification';
import { useStore } from '../../store';
import { useColors } from '../../theme';

export default function Rewards() {
  const c = useColors();
  const today = useToday();
  const { streak, earned, level, byDay, stats } = useGamification();
  const themeId = useStore((s) => s.themeId);
  const setTheme = useStore((s) => s.setTheme);
  const [open, setOpen] = useState<Badge | null>(null);
  const [monthOffset, setMonthOffset] = useState(0);

  const now = parseDayKey(today);
  const first = new Date(now.getFullYear(), now.getMonth() + monthOffset, 1);
  const firstKey = dayKey(first);
  const daysInMonth = new Date(first.getFullYear(), first.getMonth() + 1, 0).getDate();
  const lead = weekdayMonFirst(firstKey);
  const cells: (string | null)[] = [...Array(lead).fill(null), ...Array.from({ length: daysInMonth }, (_, i) => addDays(firstKey, i))];

  return (
    <Screen>
      <T size={26} weight="800">
        Ödüller
      </T>

      {/* Streak */}
      <Card style={{ alignItems: 'center' }}>
        <Text style={{ fontSize: 56 }}>{streak.current > 0 ? '🔥' : '🕯️'}</Text>
        <T size={32} weight="800">
          {streak.current} günlük seri
        </T>
        <T dim center>
          {streak.todayDone ? 'Bugün tamam! Yarın görüşmek üzere. 🌙' : streak.current > 0 ? 'Bugün bir öğün ekle, serin devam etsin!' : 'İlk öğününü ekleyerek serini başlat.'}
        </T>
        <Row gap={16}>
          <T dim>🏆 En iyi: {streak.best}</T>
          <T dim>
            ❄️ Mola kartı: {streak.freezes}/{MAX_FREEZES}
          </T>
        </Row>
        <T size={12} dim center>
          Her {FREEZE_EVERY} günde bir mola kartı kazanırsın; bir gün kaçırırsan serin otomatik korunur.
        </T>
      </Card>

      {/* Level */}
      <Card>
        <Row>
          <Text style={{ fontSize: 36 }}>{level.emoji}</Text>
          <View style={{ flex: 1 }}>
            <T size={12} dim weight="700">
              SEVİYE {level.level}
            </T>
            <T size={20} weight="800">
              {level.title}
            </T>
          </View>
          <T weight="700">{level.xp} XP</T>
        </Row>
        <Bar value={level.progress} max={1} height={10} />
        <T size={12} dim>
          {level.next ? `Sonraki seviye (${LEVELS[level.level].emoji} ${LEVELS[level.level].title}) için ${level.next - level.xp} XP` : 'En yüksek seviyedesin! 🌈'}
        </T>
        <T size={12} dim>
          Kayıtlı gün +10 · su hedefi +10 · aktivite +10 · mükemmel gün +20 · rozet +50
        </T>
      </Card>

      {/* Garden */}
      <Card>
        <Row>
          <H>Bahçem</H>
          <Spacer />
          <Pressable onPress={() => setMonthOffset((m) => m - 1)} hitSlop={8}>
            <T size={18}>‹</T>
          </Pressable>
          <T weight="700">
            {monthName(first.getMonth())} {first.getFullYear()}
          </T>
          <Pressable onPress={() => setMonthOffset((m) => Math.min(0, m + 1))} hitSlop={8}>
            <T size={18} dim={monthOffset === 0}>
              ›
            </T>
          </Pressable>
        </Row>
        <View style={{ flexDirection: 'row' }}>
          {WEEKDAYS_SHORT.map((w) => (
            <T key={w} size={11} dim center style={{ flex: 1 }}>
              {w}
            </T>
          ))}
        </View>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap' }}>
          {cells.map((d, i) => {
            const kind = d && (byDay[d] || d === today) ? plotFor(d, today, byDay[d], streak) : 'future';
            return (
              <View key={i} style={{ width: `${100 / 7}%`, aspectRatio: 1, alignItems: 'center', justifyContent: 'center' }}>
                {d ? (
                  <View style={{ alignItems: 'center', justifyContent: 'center', width: '88%', height: '88%', borderRadius: 10, backgroundColor: d === today ? c.primarySoft : c.cardAlt }}>
                    <Text style={{ fontSize: 18 }}>{PLOT_EMOJI[kind] || ' '}</Text>
                    <Text style={{ fontSize: 9, color: c.textDim }}>{Number(d.slice(8))}</Text>
                  </View>
                ) : null}
              </View>
            );
          })}
        </View>
        <T size={12} dim>
          🌱 kayıt · 🌷 su veya kalori hedefi · 🌻 mükemmel gün · 🌳 7 günlük seri · ❄️ mola kartı · 🟫 boş gün
        </T>
      </Card>

      {/* Badges */}
      <Card>
        <Row>
          <H>Rozetler</H>
          <Spacer />
          <T dim>
            {earned.length}/{BADGES.length}
          </T>
        </Row>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
          {BADGES.map((b) => {
            const has = earned.includes(b.id);
            return (
              <Pressable
                key={b.id}
                onPress={() => setOpen(b)}
                style={{ width: '31%', flexGrow: 1, alignItems: 'center', padding: 10, borderRadius: 14, backgroundColor: has ? c.primarySoft : c.cardAlt, opacity: has ? 1 : 0.55 }}
              >
                <Text style={{ fontSize: 30 }}>{has ? b.emoji : '🔒'}</Text>
                <T size={12} weight="700" center numberOfLines={2}>
                  {b.title}
                </T>
              </Pressable>
            );
          })}
        </View>
        <T size={12} dim>
          Her rozet, sana iyi gelecek küçük bir “mutluluk kartı” açar. Para yok, sadece iyi hisler. 💛
        </T>
      </Card>

      {/* Themes */}
      <Card>
        <H>Temalar</H>
        <T size={13} dim>
          Seviye atladıkça yeni renkler açılır.
        </T>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
          {THEMES.map((t) => {
            const unlocked = level.level >= t.minLevel;
            return (
              <Pressable
                key={t.id}
                disabled={!unlocked}
                onPress={() => setTheme(t.id)}
                style={{ width: '23%', flexGrow: 1, alignItems: 'center', gap: 4, padding: 8, borderRadius: 14, borderWidth: 2, borderColor: themeId === t.id ? t.primary : c.border, opacity: unlocked ? 1 : 0.45 }}
              >
                <View style={{ width: 34, height: 34, borderRadius: 17, backgroundColor: t.primary, alignItems: 'center', justifyContent: 'center' }}>
                  <Text>{unlocked ? t.emoji : '🔒'}</Text>
                </View>
                <T size={11} weight="600" center>
                  {t.name}
                </T>
                {!unlocked ? (
                  <T size={10} dim>
                    Sv. {t.minLevel}
                  </T>
                ) : null}
              </Pressable>
            );
          })}
        </View>
      </Card>

      <Card>
        <H>İstatistikler</H>
        {[
          ['📅', 'Kayıtlı gün', stats.daysLogged],
          ['🌻', 'Mükemmel gün', stats.perfectDays],
          ['💧', 'Su hedefi tutturulan gün', stats.waterGoalDays],
          ['📸', 'Fotoğrafla eklenen', stats.photos],
          ['🏷️', 'Taranan barkod', stats.barcodes],
          ['🏃', 'Aktif gün', stats.activityDays],
        ].map(([e, l, v]) => (
          <Row key={String(l)}>
            <Text>{e}</Text>
            <T style={{ flex: 1 }}>{l}</T>
            <T weight="700">{v}</T>
          </Row>
        ))}
      </Card>

      <Modal transparent visible={!!open} animationType="fade" onRequestClose={() => setOpen(null)}>
        <View style={{ flex: 1, backgroundColor: '#0008', justifyContent: 'center', padding: 24 }}>
          {open ? (
            <View style={{ backgroundColor: c.card, borderRadius: 24, padding: 24, gap: 12, alignItems: 'center' }}>
              <Text style={{ fontSize: 64 }}>{earned.includes(open.id) ? open.emoji : '🔒'}</Text>
              <T size={20} weight="800" center>
                {open.title}
              </T>
              <T dim center>
                {open.desc}
              </T>
              {earned.includes(open.id) ? (
                <View style={{ backgroundColor: c.primarySoft, borderRadius: 16, padding: 14 }}>
                  <T center style={{ lineHeight: 22 }}>
                    {open.card}
                  </T>
                </View>
              ) : (
                <T dim center>
                  Bu rozeti kazandığında sana özel bir mutluluk kartı açılacak.
                </T>
              )}
              <Button title="Kapat" onPress={() => setOpen(null)} style={{ alignSelf: 'stretch' }} />
            </View>
          ) : null}
        </View>
      </Modal>
    </Screen>
  );
}
