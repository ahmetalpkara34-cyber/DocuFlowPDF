import { router } from 'expo-router';
import { useMemo, useState } from 'react';
import { KeyboardAvoidingView, Platform, Text, View } from 'react-native';

import { WaterGoalInput } from '../components/water';
import { Banner, Button, Card, Chips, Input, Row, Screen, SwitchRow, T } from '../components/ui';
import { dayKey } from '../lib/date';
import { fmtDec, fmtInt, parseNum } from '../lib/format';
import {
  bmi,
  bmiLabel,
  computeTargets,
  longGoalProgress,
  makeMonthlyGoal,
  MAX_GAIN_KG_PER_MONTH,
  MAX_LOSS_KG_PER_MONTH,
  recommendedWaterMl,
  type LongGoal,
  type Sex,
} from '../lib/nutrition';
import { requestNotificationPermission, rescheduleReminders } from '../services/notifications';
import { useStore } from '../store';
import { useColors } from '../theme';

type GoalKind = 'lose' | 'keep' | 'gain';

const TIPS = [
  { e: '⭕', t: 'Kalan kalori halkası', d: 'Ana ekrandaki halka, bugün daha ne kadar yiyebileceğini gösterir: hedef + yaktığın − yediğin.' },
  { e: '📸', t: 'Yemek eklemenin 3 yolu', d: 'Tabağının fotoğrafını çek, paketli ürünün barkodunu tara ya da “Ara” ile listeden seç. Her öğünün yanındaki ➕ ile de ekleyebilirsin.' },
  { e: '💧', t: 'Su takibi', d: '+250 / +500 ile su ekle, yanlışlıkla eklediysen − ile azalt. Hatırlatma bildirimlerinden de tek dokunuşla eklenir.' },
  { e: '⌚', t: 'Saatini bağla', d: 'Profil › Akıllı saat bölümünden saatini veya sağlık uygulamanı bağla; yaktığın kalori otomatik gelsin. Yoksa sporunu elle eklersin.' },
  { e: '🔥', t: 'Seri ve ödüller', d: 'Her gün kayıt yaparak serini büyüt, bahçeni çiçeklendir, rozet topla. Rozetler profil avatarın için yeni aksesuarlar açar!' },
  { e: '👆', t: 'Küçük ipucu', d: 'Bir kaydı silmek için üzerine basılı tut. Geçmiş günlere ana ekrandaki ‹ okuyla bakabilirsin.' },
];

export default function Onboarding() {
  const c = useColors();
  const complete = useStore((s) => s.completeOnboarding);
  const [step, setStep] = useState(0);
  const [name, setName] = useState('');
  const [sex, setSex] = useState<Sex>('female');
  const [birth, setBirth] = useState('1995');
  const [height, setHeight] = useState('165');
  const [weight, setWeight] = useState('70');
  const [kind, setKind] = useState<GoalKind>('lose');
  const [change, setChange] = useState('2');
  const [useLong, setUseLong] = useState(false);
  const [longTarget, setLongTarget] = useState('');
  const [water, setWater] = useState<number | null>(null);
  const [tip, setTip] = useState(0);

  const profile = useMemo(
    () => ({ name: name.trim(), sex, birthYear: parseNum(birth) || 1995, heightCm: parseNum(height) || 165, weightKg: parseNum(weight) || 70 }),
    [name, sex, birth, height, weight],
  );
  const year = new Date().getFullYear();
  const valid1 = profile.birthYear > year - 100 && profile.birthYear < year - 12 && profile.heightCm > 120 && profile.heightCm < 230 && profile.weightKg > 30 && profile.weightKg < 300;
  const delta = kind === 'keep' ? 0 : (kind === 'lose' ? -1 : 1) * Math.abs(parseNum(change) || 0);
  const goal = kind === 'keep' ? null : makeMonthlyGoal(dayKey(), profile.weightKg, Math.round((profile.weightKg + delta) * 10) / 10);
  const longKg = parseNum(longTarget);
  const longGoal: LongGoal | null =
    useLong && longKg > 30 && longKg < 300 && Math.abs(longKg - profile.weightKg) >= 1 ? { startDay: dayKey(), startWeight: profile.weightKg, targetWeight: longKg } : null;
  const longInfo = longGoal ? longGoalProgress(longGoal, profile.weightKg) : null;
  const recWater = recommendedWaterMl(profile.weightKg);
  const targets = computeTargets(profile, goal, water ?? undefined);
  const b = bmi(profile.weightKg, profile.heightCm);

  const finish = async () => {
    complete(profile, goal, water, longGoal);
    await requestNotificationPermission().catch(() => false);
    await rescheduleReminders();
    router.replace('/(tabs)');
  };

  const steps = [
    <View key="0" style={{ gap: 18, alignItems: 'center', paddingTop: 40 }}>
      <Text style={{ fontSize: 80 }}>🌿</Text>
      <T size={30} weight="800" center>
        Denge’ye hoş geldin
      </T>
      <T dim center style={{ lineHeight: 22 }}>
        Fotoğrafla kalori, barkod tarama, su hatırlatıcı, kişisel yemek planı, akıllı saat ve sağlık uygulaması bağlantısı. Hepsi ücretsiz, reklamsız ve verilerin sadece senin
        telefonunda.
      </T>
      <View style={{ gap: 8, alignSelf: 'stretch' }}>
        {['📸 Tabağının fotoğrafını çek, kalorisini öğren', '⌚ Saatinden yakılan kaloriyi otomatik al', '🔥 Serini koru, bahçeni büyüt, rozet topla'].map((t) => (
          <Card key={t} style={{ padding: 12 }}>
            <T weight="600">{t}</T>
          </Card>
        ))}
      </View>
      <Button title="Başlayalım" onPress={() => setStep(1)} style={{ alignSelf: 'stretch' }} />
    </View>,

    <View key="1" style={{ gap: 14 }}>
      <T size={24} weight="800">
        Seni tanıyalım
      </T>
      <T dim>Günlük kalori ihtiyacını hesaplamak için gerekli. Bu bilgiler cihazından çıkmaz.</T>
      <Input label="Adın (isteğe bağlı)" value={name} onChangeText={setName} placeholder="Ör. Ayşe" autoCapitalize="words" />
      <T size={13} dim weight="600">
        Cinsiyet (metabolizma hesabı için)
      </T>
      <Chips options={[{ label: 'Kadın', value: 'female' as Sex }, { label: 'Erkek', value: 'male' as Sex }]} value={sex} onChange={setSex} />
      <Row>
        <Input label="Doğum yılı" value={birth} onChangeText={setBirth} keyboardType="number-pad" maxLength={4} />
        <Input label="Boy" value={height} onChangeText={setHeight} keyboardType="decimal-pad" suffix="cm" />
      </Row>
      <Input label="Şu anki kilon" value={weight} onChangeText={setWeight} keyboardType="decimal-pad" suffix="kg" />
      {valid1 ? <Banner text={`Vücut kitle indeksin ${fmtDec(b)} (${bmiLabel(b)}).`} /> : <Banner tone="warning" text="Lütfen bilgileri kontrol et." />}
      <Button title="Devam" disabled={!valid1} onPress={() => setStep(2)} />
      <Button title="Geri" variant="ghost" onPress={() => setStep(0)} />
    </View>,

    <View key="2" style={{ gap: 14 }}>
      <T size={24} weight="800">
        Hedeflerin
      </T>
      <T weight="700">Bu ayki hedefin</T>
      <T dim>Sağlıklı tempo: ayda en fazla {MAX_LOSS_KG_PER_MONTH} kg vermek veya {MAX_GAIN_KG_PER_MONTH} kg almak.</T>
      <Chips
        options={[
          { label: '⬇️ Kilo vermek', value: 'lose' as GoalKind },
          { label: '⚖️ Korumak', value: 'keep' as GoalKind },
          { label: '⬆️ Kilo almak', value: 'gain' as GoalKind },
        ]}
        value={kind}
        onChange={(k) => {
          setKind(k);
          setChange(k === 'gain' ? '1' : '2');
        }}
      />
      {kind !== 'keep' ? (
        <Chips
          options={(kind === 'lose' ? [1, 2, 3, 4] : [0.5, 1, 1.5, 2]).map((v) => ({ label: `${fmtDec(v)} kg`, value: String(v) }))}
          value={change}
          onChange={setChange}
        />
      ) : null}
      <Card>
        <SwitchRow title="🏔️ Genel hedef de ekle" subtitle="Ulaşmak istediğin asıl kilo; aylık hedeflerle adım adım ilerlersin." value={useLong} onChange={setUseLong} />
        {useLong ? (
          <>
            <Input label="Ulaşmak istediğin kilo" value={longTarget} onChangeText={setLongTarget} keyboardType="decimal-pad" suffix="kg" placeholder="Ör. 62" />
            {longInfo ? (
              <T dim>
                {fmtDec(longInfo.remainingKg)} kg · sağlıklı tempoyla yaklaşık {longInfo.monthsLeft} ay. Her ay küçük bir adım! 🌱
              </T>
            ) : null}
          </>
        ) : null}
      </Card>
      <Button title="Devam" onPress={() => { if (!water) setWater(recWater); setStep(3); }} />
      <Button title="Geri" variant="ghost" onPress={() => setStep(1)} />
    </View>,

    <View key="3" style={{ gap: 14 }}>
      <T size={24} weight="800">
        Günde ne kadar su? 💧
      </T>
      <T dim>
        Kilona göre önerimiz {fmtDec(recWater / 1000)} L (⭐). İstediğin miktarı seç veya yaz; 1,5 ile 5 litre arasında olmalı.
      </T>
      <WaterGoalInput initialMl={water} recommendedMl={recWater} onChange={setWater} />
      <Button title="Devam" disabled={!water} onPress={() => setStep(4)} />
      <Button title="Geri" variant="ghost" onPress={() => setStep(2)} />
    </View>,

    <View key="4" style={{ gap: 14 }}>
      <T size={24} weight="800">
        Planın hazır{profile.name ? `, ${profile.name}` : ''} 🎉
      </T>
      <Card>
        {[
          ['🔥', 'Kalori', `${fmtInt(targets.calories)} kcal`],
          ['🥩', 'Protein', `${targets.proteinG} g`],
          ['🍞', 'Karbonhidrat', `${targets.carbsG} g`],
          ['🥑', 'Yağ', `${targets.fatG} g`],
          ['💧', 'Su', `${fmtDec(targets.waterMl / 1000)} L`],
          ['📅', 'Bu ay', goal ? `${fmtDec(goal.targetWeight)} kg` : 'Korumak'],
          ...(longGoal ? [['🏔️', 'Genel hedef', `${fmtDec(longGoal.targetWeight)} kg`]] : []),
        ].map(([e, l, v]) => (
          <Row key={l}>
            <Text style={{ fontSize: 20 }}>{e}</Text>
            <T style={{ flex: 1 }}>{l}</T>
            <T weight="700">{v}</T>
          </Row>
        ))}
      </Card>
      {targets.capped ? <Banner tone="warning" text="Hedefin sağlıklı sınırların üzerinde; günlük kalorini güvenli seviyede tuttuk." /> : null}
      <Button title="Devam" onPress={() => setStep(5)} />
      <Button title="Geri" variant="ghost" onPress={() => setStep(3)} />
    </View>,

    <View key="5" style={{ gap: 16 }}>
      <T size={24} weight="800">
        Nasıl kullanılır?
      </T>
      <Card style={{ alignItems: 'center', minHeight: 230, justifyContent: 'center' }}>
        <Text style={{ fontSize: 56 }}>{TIPS[tip].e}</Text>
        <T size={19} weight="800" center>
          {TIPS[tip].t}
        </T>
        <T dim center style={{ lineHeight: 22 }}>
          {TIPS[tip].d}
        </T>
      </Card>
      <Row gap={6} style={{ justifyContent: 'center' }}>
        {TIPS.map((_, i) => (
          <View key={i} style={{ width: i === tip ? 18 : 7, height: 7, borderRadius: 4, backgroundColor: i === tip ? c.accent : c.border }} />
        ))}
      </Row>
      {tip < TIPS.length - 1 ? (
        <>
          <Button title="İleri" icon="arrow-forward" onPress={() => setTip(tip + 1)} />
          <Button title="Atla ve başla" variant="ghost" onPress={finish} />
        </>
      ) : (
        <>
          <Banner
            icon="notifications"
            text="Şimdi bildirim izni isteyeceğiz: su, öğün ve seri hatırlatmaları için. Saatin varsa hatırlatmalar saatine de gelir."
          />
          <Button title="Başla" icon="checkmark" onPress={finish} />
        </>
      )}
      {tip > 0 ? <Button title="Geri" variant="ghost" onPress={() => setTip(tip - 1)} /> : <Button title="Geri" variant="ghost" onPress={() => setStep(4)} />}
    </View>,
  ];

  return (
    <KeyboardAvoidingView style={{ flex: 1 }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <Screen edges={['top', 'bottom']}>
        <Row gap={6} style={{ justifyContent: 'center' }}>
          {steps.map((_, i) => (
            <View key={i} style={{ width: i === step ? 22 : 8, height: 8, borderRadius: 4, backgroundColor: i <= step ? c.primary : c.border }} />
          ))}
        </Row>
        {steps[step]}
      </Screen>
    </KeyboardAvoidingView>
  );
}
