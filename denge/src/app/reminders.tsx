import { useEffect, useState } from 'react';
import { Platform } from 'react-native';

import { Banner, Button, Card, Chips, H, Row, Screen, Stepper, SwitchRow, T } from '../components/ui';
import { minutesToHHMM } from '../lib/date';
import type { ReminderSettings } from '../lib/notificationPlan';
import { requestNotificationPermission, rescheduleReminders } from '../services/notifications';
import { useStore } from '../store';

export default function Reminders() {
  const saved = useStore((s) => s.reminders);
  const setReminders = useStore((s) => s.setReminders);
  const quick = useStore((s) => s.waterQuickMl);
  const setQuick = useStore((s) => s.setWaterQuick);
  const [r, setR] = useState<ReminderSettings>(saved);
  const [granted, setGranted] = useState<boolean | null>(null);

  useEffect(() => {
    requestNotificationPermission().then(setGranted).catch(() => setGranted(false));
  }, []);

  const update = (next: ReminderSettings) => {
    setR(next);
    setReminders(next);
    void rescheduleReminders();
  };

  const time = (v: number, on: (v: number) => void, label: string) => (
    <Row>
      <T style={{ flex: 1 }}>{label}</T>
      <Stepper value={v} step={30} min={5 * 60} max={23 * 60 + 30} onChange={on} format={minutesToHHMM} />
    </Row>
  );

  return (
    <Screen title="Hatırlatmalar">
      {Platform.OS === 'web' ? <Banner tone="warning" text="Hatırlatmalar telefon uygulamasında çalışır." /> : null}
      {granted === false ? <Banner tone="warning" text="Bildirim izni kapalı. Telefon ayarlarından Denge için bildirimlere izin ver." /> : null}

      <Card>
        <H>💧 Su</H>
        <SwitchRow title="Su hatırlatıcısı" subtitle="Hedefe ulaşınca o gün susar." value={r.water.enabled} onChange={(v) => update({ ...r, water: { ...r.water, enabled: v } })} />
        {r.water.enabled ? (
          <>
            <T size={13} dim weight="600">
              Ne sıklıkla?
            </T>
            <Chips
              options={[60, 90, 120, 180].map((m) => ({ label: m < 120 ? `${m} dk` : `${m / 60} saat`, value: m }))}
              value={r.water.intervalMin}
              onChange={(v) => update({ ...r, water: { ...r.water, intervalMin: v } })}
            />
            {time(r.water.startMin, (v) => update({ ...r, water: { ...r.water, startMin: v } }), 'Başlangıç')}
            {time(r.water.endMin, (v) => update({ ...r, water: { ...r.water, endMin: v } }), 'Bitiş')}
            <T size={13} dim weight="600">
              Bir bardak kaç ml?
            </T>
            <Chips options={[150, 200, 250, 300, 330].map((m) => ({ label: `${m} ml`, value: m }))} value={quick} onChange={setQuick} />
          </>
        ) : null}
      </Card>

      <Card>
        <H>🍽️ Öğünler</H>
        <SwitchRow title="Öğün hatırlatıcısı" subtitle="O öğünü zaten eklediysen gelmez." value={r.meals.enabled} onChange={(v) => update({ ...r, meals: { ...r.meals, enabled: v } })} />
        {r.meals.enabled ? (
          <>
            {time(r.meals.breakfast, (v) => update({ ...r, meals: { ...r.meals, breakfast: v } }), 'Kahvaltı')}
            {time(r.meals.lunch, (v) => update({ ...r, meals: { ...r.meals, lunch: v } }), 'Öğle')}
            {time(r.meals.dinner, (v) => update({ ...r, meals: { ...r.meals, dinner: v } }), 'Akşam')}
          </>
        ) : null}
      </Card>

      <Card>
        <H>🔥 Seri</H>
        <SwitchRow title="Seri koruyucu" subtitle="O gün hiç kayıt yoksa akşam nazikçe hatırlatır." value={r.streak.enabled} onChange={(v) => update({ ...r, streak: { ...r.streak, enabled: v } })} />
        {r.streak.enabled ? time(r.streak.timeMin, (v) => update({ ...r, streak: { ...r.streak, timeMin: v } }), 'Saat') : null}
      </Card>

      <Banner
        icon="watch"
        text="Akıllı saatin telefonuna bağlıysa bu bildirimler saatine de gelir. Su bildirimindeki “+250 ml” ve “+500 ml” düğmeleri saatten de çalışır."
      />
      <Button title="Deneme bildirimi gönder" variant="secondary" icon="notifications" onPress={() => testNotification()} />
    </Screen>
  );
}

async function testNotification() {
  if (Platform.OS === 'web') return;
  const N = await import('expo-notifications');
  await N.scheduleNotificationAsync({
    content: { title: 'Su molası! 💧', body: 'Bu bir deneme. Saatinden “+250 ml” düğmesini deneyebilirsin.', categoryIdentifier: 'water' },
    trigger: { type: N.SchedulableTriggerInputTypes.TIME_INTERVAL, seconds: 5, channelId: 'reminders' },
  });
}
