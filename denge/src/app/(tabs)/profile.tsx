import { File, Paths } from 'expo-file-system';
import { router } from 'expo-router';
import * as Sharing from 'expo-sharing';
import { useState } from 'react';
import { Platform, Pressable, Text, View } from 'react-native';

import { AvatarView } from '../../components/Avatar';
import { confirm, info } from '../../components/confirm';
import { WaterGoalInput } from '../../components/water';
import { Button, Card, Chips, H, Input, ListItem, Row, Screen, T } from '../../components/ui';
import { useTargets } from '../../hooks/useDerived';
import { fmtDec, fmtInt, parseNum } from '../../lib/format';
import { bmi, bmiLabel, recommendedWaterMl, type Sex } from '../../lib/nutrition';
import { exportData, useStore, type ColorMode } from '../../store';
import { getProviders } from '../../health';
import { useColors } from '../../theme';

export default function Profile() {
  const profile = useStore((s) => s.profile);
  const update = useStore((s) => s.updateProfile);
  const waterGoal = useStore((s) => s.waterGoalMl);
  const setWaterGoal = useStore((s) => s.setWaterGoal);
  const eatBack = useStore((s) => s.eatBackPct);
  const setEatBack = useStore((s) => s.setEatBack);
  const colorMode = useStore((s) => s.colorMode);
  const setColorMode = useStore((s) => s.setColorMode);
  const health = useStore((s) => s.health);
  const importData = useStore((s) => s.importData);
  const resetAll = useStore((s) => s.resetAll);
  const t = useTargets();
  const avatar = useStore((s) => s.avatar);
  const c = useColors();
  const [edit, setEdit] = useState(false);
  const [name, setName] = useState(profile.name);
  const [birth, setBirth] = useState(String(profile.birthYear));
  const [height, setHeight] = useState(String(profile.heightCm));
  const [sex, setSex] = useState<Sex>(profile.sex);

  const b = bmi(profile.weightKg, profile.heightCm);
  const providerName = getProviders().find((p) => p.id === health.provider)?.name;

  const doExport = async () => {
    const json = exportData();
    if (Platform.OS === 'web') {
      const blob = new Blob([json], { type: 'application/json' });
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = 'denge-yedek.json';
      a.click();
      return;
    }
    const f = new File(Paths.cache, 'denge-yedek.json');
    f.write(json);
    await Sharing.shareAsync(f.uri, { mimeType: 'application/json', dialogTitle: 'Denge yedeği' });
  };

  const doImport = async () => {
    try {
      const res = await File.pickFileAsync({ mimeTypes: ['application/json', '*/*'] } as never);
      const file = (res as { result?: File; canceled?: boolean }).result;
      if (!file) return;
      const ok = importData(await file.text());
      info(ok ? 'Yedek yüklendi' : 'Olmadı', ok ? 'Verilerin geri yüklendi.' : 'Bu dosya bir Denge yedeği gibi görünmüyor.');
    } catch {
      info('Olmadı', 'Dosya açılamadı.');
    }
  };

  return (
    <Screen>
      <T size={26} weight="800">
        Profil
      </T>

      <Card>
        <Row>
          <Pressable onPress={() => router.push('/avatar')} accessibilityLabel="Avatarını düzenle">
            <AvatarView size={64} />
            <View style={{ position: 'absolute', right: -2, bottom: -2, backgroundColor: c.primary, borderRadius: 12, width: 24, height: 24, alignItems: 'center', justifyContent: 'center' }}>
              <Text style={{ fontSize: 12 }}>✏️</Text>
            </View>
          </Pressable>
          <View style={{ flex: 1 }}>
            <T size={18} weight="800">
              {profile.name || 'Sen'}
            </T>
            {avatar.motto ? (
              <T size={13} color={c.primary} weight="600">
                {avatar.motto}
              </T>
            ) : null}
            <T dim>
              {new Date().getFullYear() - profile.birthYear} yaş · {profile.heightCm} cm · {fmtDec(profile.weightKg)} kg
            </T>
            <T size={13} dim>
              VKİ {fmtDec(b)} ({bmiLabel(b)})
            </T>
          </View>
          <Button title={edit ? 'Kapat' : 'Düzenle'} small variant="secondary" onPress={() => setEdit((e) => !e)} />
        </Row>
        <Button title="🎨 Avatarını düzenle" small variant="secondary" onPress={() => router.push('/avatar')} />
        {edit ? (
          <View style={{ gap: 10 }}>
            <Input label="Ad" value={name} onChangeText={setName} />
            <Chips options={[{ label: 'Kadın', value: 'female' as Sex }, { label: 'Erkek', value: 'male' as Sex }]} value={sex} onChange={setSex} />
            <Row>
              <Input label="Doğum yılı" value={birth} onChangeText={setBirth} keyboardType="number-pad" maxLength={4} />
              <Input label="Boy" value={height} onChangeText={setHeight} keyboardType="decimal-pad" suffix="cm" />
            </Row>
            <T size={12} dim>
              Kilonu İlerleme sekmesinden güncelleyebilirsin.
            </T>
            <Button
              title="Kaydet"
              onPress={() => {
                update({ name: name.trim(), sex, birthYear: parseNum(birth) || profile.birthYear, heightCm: parseNum(height) || profile.heightCm });
                setEdit(false);
              }}
            />
          </View>
        ) : null}
      </Card>

      <Card>
        <H>Günlük hedeflerin</H>
        <Row>
          <T style={{ flex: 1 }}>🔥 Kalori</T>
          <T weight="700">{fmtInt(t.calories)} kcal</T>
        </Row>
        <Row>
          <T style={{ flex: 1 }}>🧬 Bazal metabolizma</T>
          <T weight="700">{fmtInt(t.bmr)} kcal</T>
        </Row>
        <Row>
          <T style={{ flex: 1 }}>🥩 Protein / 🍞 Karb. / 🥑 Yağ</T>
          <T weight="700">
            {t.proteinG} / {t.carbsG} / {t.fatG} g
          </T>
        </Row>
        <T size={13} dim weight="600">
          💧 Günlük su hedefi (şu an {fmtDec(t.waterMl / 1000, 2)} L)
        </T>
        <WaterGoalInput initialMl={waterGoal ?? recommendedWaterMl(profile.weightKg)} recommendedMl={recommendedWaterMl(profile.weightKg)} onChange={(ml) => ml && setWaterGoal(ml)} />
        <T size={13} dim weight="600">
          Yaktığın kalorinin ne kadarı yeme hakkına eklensin?
        </T>
        <Chips
          options={[
            { label: '%100', value: 100 },
            { label: '%75', value: 75 },
            { label: '%50', value: 50 },
            { label: 'Hiç', value: 0 },
          ]}
          value={eatBack}
          onChange={setEatBack}
        />
        <T size={12} dim>
          Saatler yakılan kaloriyi bazen yüksek tahmin eder; daha hızlı ilerlemek istersen %50–75 seçebilirsin.
        </T>
      </Card>

      <Card>
        <ListItem icon="watch" title="Akıllı saat ve sağlık uygulamaları" subtitle={health.connected ? `Bağlı: ${providerName ?? health.provider}` : 'Bağlı değil'} onPress={() => router.push('/health')} />
        <ListItem icon="notifications" title="Hatırlatmalar" subtitle="Su, öğün ve seri hatırlatmaları" onPress={() => router.push('/reminders')} />
        <ListItem icon="sparkles" title="Akıllı özellikler" subtitle="Fotoğraf analizi ve özel menü (ücretsiz)" onPress={() => router.push('/ai-settings')} />
        <ListItem icon="flag" title="Aylık hedef" subtitle="Hedefini değiştir" onPress={() => router.push('/goal')} />
      </Card>

      <Card>
        <H>Görünüm</H>
        <Chips
          options={[
            { label: 'Sistem', value: 'system' as ColorMode },
            { label: '☀️ Açık', value: 'light' as ColorMode },
            { label: '🌙 Koyu', value: 'dark' as ColorMode },
          ]}
          value={colorMode}
          onChange={setColorMode}
        />
        <T size={12} dim>
          Renk temaları Ödüller sekmesinde, seviye atladıkça açılır.
        </T>
      </Card>

      <Card>
        <H>Verilerin</H>
        <T size={13} dim>
          Hesap yok, sunucu yok: tüm veriler bu telefonda. Telefon değiştirirken yedeğini al.
        </T>
        <Row gap={8}>
          <Button title="Yedekle" icon="share-outline" variant="secondary" small onPress={doExport} style={{ flex: 1 }} />
          <Button title="Geri yükle" icon="download-outline" variant="secondary" small onPress={doImport} style={{ flex: 1 }} />
        </Row>
        <Button
          title="Tüm verileri sil"
          variant="ghost"
          small
          onPress={async () => {
            if (await confirm('Her şey silinsin mi?', 'Tüm kayıtların, serin ve rozetlerin silinecek. Bu geri alınamaz.')) {
              resetAll();
              router.replace('/onboarding');
            }
          }}
        />
      </Card>

      <T size={12} dim center>
        Denge · tamamen ücretsiz ve reklamsız · v1.0
      </T>
      <T size={11} dim center>
        Bu uygulama tıbbi tavsiye vermez. Sağlık sorunun varsa doktoruna danış.
      </T>
    </Screen>
  );
}
