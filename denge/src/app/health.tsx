import { useEffect, useState } from 'react';
import { Linking, Platform, Text, View } from 'react-native';

import { info } from '../components/confirm';
import { Banner, Button, Card, H, Row, Screen, SwitchRow, T } from '../components/ui';
import { getProviders, type Availability, type HealthProvider } from '../health';
import { dayKey } from '../lib/date';
import { fmtInt } from '../lib/format';
import { syncHealth } from '../services/sync';
import { useStore } from '../store';
import { useColors } from '../theme';

export default function Health() {
  const c = useColors();
  const providers = getProviders();
  const health = useStore((s) => s.health);
  const setHealth = useStore((s) => s.setHealth);
  const todayHealth = useStore((s) => s.days[dayKey()]?.health);
  const [avail, setAvail] = useState<Record<string, Availability>>({});
  const [busy, setBusy] = useState<string | null>(null);

  useEffect(() => {
    providers.forEach((p) => p.availability().then((a) => setAvail((x) => ({ ...x, [p.id]: a }))).catch(() => {}));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const connect = async (p: HealthProvider) => {
    setBusy(p.id);
    try {
      const ok = await p.connect();
      if (ok) {
        setHealth({ provider: p.id, connected: true });
        await syncHealth();
        info('Bağlandı 🎉', `${p.name} bağlantısı kuruldu. Yakılan kalori, adımlar ve antrenmanlar artık otomatik gelecek.`);
      } else info('İzin verilmedi', `${p.name} için okuma izni verilmedi. İstediğin zaman tekrar deneyebilirsin.`);
    } catch (e) {
      info('Bağlanamadı', String((e as Error)?.message ?? e));
    } finally {
      setBusy(null);
    }
  };

  return (
    <Screen title="Akıllı saat ve sağlık">
      <Card>
        <H>Yakılan kalori nasıl hesaplanır?</H>
        {[
          ['⌚', '1. Akıllı saat', 'Saatin varsa, onun ölçtüğü aktif kalori kullanılır (en doğru kaynak).'],
          ['📱', '2. Sağlık uygulaması', 'Saat yoksa telefonun sağlık uygulamasındaki aktif kalori veya adımlar kullanılır.'],
          ['✍️', '3. Elle giriş', 'İkisi de yoksa “Aktivite ekle” ile basketbol, yüzme, yürüyüş gibi sporları süresiyle girersin.'],
        ].map(([e, t, d]) => (
          <Row key={t} style={{ alignItems: 'flex-start' }}>
            <Text style={{ fontSize: 22 }}>{e}</Text>
            <View style={{ flex: 1 }}>
              <T weight="700">{t}</T>
              <T size={13} dim>
                {d}
              </T>
            </View>
          </Row>
        ))}
      </Card>

      {Platform.OS === 'web' ? (
        <Banner tone="warning" text="Sağlık bağlantıları telefon uygulamasında çalışır (iPhone: Apple Sağlık, Android: Health Connect / Huawei Health). Web sürümünde sporlarını elle ekleyebilirsin." />
      ) : null}

      {providers.map((p) => {
        const a = avail[p.id];
        const connected = health.connected && health.provider === p.id;
        return (
          <Card key={p.id}>
            <Row>
              <Text style={{ fontSize: 30 }}>{p.id === 'apple' ? '❤️' : p.id === 'huawei' ? '🌸' : '💚'}</Text>
              <View style={{ flex: 1 }}>
                <T size={17} weight="800">
                  {p.name}
                </T>
                <T size={12} color={connected ? c.success : c.textDim} weight="700">
                  {connected ? '● Bağlı' : a && !a.available ? '● Kullanılamıyor' : '○ Bağlı değil'}
                </T>
              </View>
            </Row>
            <T size={13} dim>
              Kapsar: {p.covers}
            </T>
            {a && !a.available ? <Banner tone="warning" text={a.reason ?? 'Kullanılamıyor'} /> : null}
            {a && !a.available && a.installable && p.installUrl ? (
              <Button title="Health Connect’i yükle" icon="download" onPress={() => Linking.openURL(p.installUrl!)} />
            ) : (
              <Button title={connected ? 'İzinleri yenile' : 'Bağlan'} icon="link" loading={busy === p.id} disabled={a && !a.available} onPress={() => connect(p)} variant={connected ? 'secondary' : 'primary'} />
            )}
            {connected && p.openSettings ? <Button title="Health Connect ayarları" variant="ghost" onPress={p.openSettings} /> : null}
          </Card>
        );
      })}

      {health.connected ? (
        <Card>
          <H>Senkronizasyon</H>
          {todayHealth ? (
            <T dim>
              Bugün: {fmtInt(todayHealth.activeKcal)} kcal · {fmtInt(todayHealth.steps)} adım · kaynak: {todayHealth.sourceName ?? '—'}
            </T>
          ) : null}
          <T size={13} dim>
            Son eşitleme: {health.lastSync ? new Date(health.lastSync).toLocaleString('tr-TR') : 'henüz yok'}
          </T>
          <SwitchRow
            title="Su, yemek ve kiloyu sağlık uygulamasına yaz"
            subtitle="Saat kadranında ve diğer uygulamalarda da görünür."
            value={health.writeEnabled}
            onChange={(v) => setHealth({ writeEnabled: v })}
          />
          <Button title="Şimdi eşitle" icon="sync" variant="secondary" onPress={() => syncHealth()} />
          <Button title="Bağlantıyı kes" variant="ghost" onPress={() => setHealth({ connected: false, provider: null })} />
        </Card>
      ) : null}

      <Card>
        <H>Markana göre kurulum</H>
        {(Platform.OS === 'ios'
          ? [
              ['Apple Watch', 'Otomatik. Apple Sağlık’a bağlanman yeterli.'],
              ['Samsung Galaxy Watch', 'iPhone ile resmi olarak eşleşmez; Android telefon kullanıyorsan Health Connect’i seç.'],
              ['Huawei / Honor saat', 'Huawei Health uygulamasında Ben > Ayarlar > Veri paylaşımı > Sağlık’ı aç.'],
              ['Xiaomi / Redmi / Amazfit', 'Mi Fitness veya Zepp uygulamasında “Apple Sağlık” eşitlemesini aç.'],
              ['Garmin, Fitbit, Polar…', 'Kendi uygulamalarında Apple Sağlık bağlantısını aç.'],
            ]
          : [
              ['Samsung Galaxy Watch', 'Samsung Health > Ayarlar > Health Connect’te veri paylaşımını aç.'],
              ['Google Pixel Watch / Fitbit', 'Fitbit uygulamasında Health Connect eşitlemesini aç.'],
              ['Xiaomi / Redmi (Mi Fitness)', 'Mi Fitness > Profil > Health Connect’i aç.'],
              ['Amazfit (Zepp)', 'Zepp > Profil > Hesaplarım > Health Connect’i aç.'],
              ['Huawei / Honor', 'Huawei Health, Health Connect’e veri göndermez; listede “Huawei Health” görünüyorsa onu seç.'],
              ['Garmin, Oura, Withings…', 'Kendi uygulamalarında Health Connect bağlantısını aç.'],
            ]
        ).map(([b, d]) => (
          <View key={b}>
            <T weight="700">{b}</T>
            <T size={13} dim>
              {d}
            </T>
          </View>
        ))}
      </Card>

      <Banner
        icon="watch"
        text="Hatırlatmalar telefonuna geldiğinde eşleşmiş saatine de gelir (Apple Watch, Galaxy Watch, Huawei, Xiaomi, Amazfit…). Su hatırlatmasındaki “+250 ml” düğmesine saatinden basarak su ekleyebilirsin."
      />
    </Screen>
  );
}
