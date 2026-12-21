import { router } from 'expo-router';
import { useMemo, useState } from 'react';
import { KeyboardAvoidingView, Platform, Text, View } from 'react-native';

import { Banner, Button, Card, Chips, Input, Row, Screen, T } from '../components/ui';
import { dayKey } from '../lib/date';
import { fmtDec, fmtInt, parseNum } from '../lib/format';
import { bmi, bmiLabel, computeTargets, makeMonthlyGoal, MAX_GAIN_KG_PER_MONTH, MAX_LOSS_KG_PER_MONTH, type Sex } from '../lib/nutrition';
import { requestNotificationPermission, rescheduleReminders } from '../services/notifications';
import { useStore } from '../store';
import { useColors } from '../theme';

type GoalKind = 'lose' | 'keep' | 'gain';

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

  const profile = useMemo(
    () => ({ name: name.trim(), sex, birthYear: parseNum(birth) || 1995, heightCm: parseNum(height) || 165, weightKg: parseNum(weight) || 70 }),
    [name, sex, birth, height, weight],
  );
  const year = new Date().getFullYear();
  const valid1 = profile.birthYear > year - 100 && profile.birthYear < year - 12 && profile.heightCm > 120 && profile.heightCm < 230 && profile.weightKg > 30 && profile.weightKg < 300;
  const delta = kind === 'keep' ? 0 : (kind === 'lose' ? -1 : 1) * Math.abs(parseNum(change) || 0);
  const goal = kind === 'keep' ? null : makeMonthlyGoal(dayKey(), profile.weightKg, Math.round((profile.weightKg + delta) * 10) / 10);
  const targets = computeTargets(profile, goal);
  const b = bmi(profile.weightKg, profile.heightCm);

  const finish = async () => {
    complete(profile, goal, null);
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
        Fotoğrafla kalori, barkod tarama, su hatırlatıcı, yapay zekâ destekli yemek planı, akıllı saat ve sağlık uygulaması bağlantısı. Hepsi ücretsiz, reklamsız ve verilerin
        sadece senin telefonunda.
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
        Bu ayki hedefin
      </T>
      <T dim>30 günlük bir hedef belirle. Sağlıklı tempo: ayda en fazla {MAX_LOSS_KG_PER_MONTH} kg vermek veya {MAX_GAIN_KG_PER_MONTH} kg almak.</T>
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
        <>
          <Input label={kind === 'lose' ? 'Bu ay kaç kilo vermek istiyorsun?' : 'Bu ay kaç kilo almak istiyorsun?'} value={change} onChangeText={setChange} keyboardType="decimal-pad" suffix="kg" />
          <Chips
            options={(kind === 'lose' ? [1, 2, 3, 4] : [0.5, 1, 1.5, 2]).map((v) => ({ label: `${fmtDec(v)} kg`, value: String(v) }))}
            value={change}
            onChange={setChange}
          />
        </>
      ) : null}
      <Card>
        <T dim>30 gün sonra hedef kilon</T>
        <T size={28} weight="800" color={c.primary}>
          {fmtDec(goal?.targetWeight ?? profile.weightKg)} kg
        </T>
        <T dim>Günlük kalori hedefin</T>
        <T size={28} weight="800">
          {fmtInt(targets.calories)} kcal
        </T>
        <T size={13} dim>
          Spor ve hareketle yaktığın kaloriler bu hedefe ayrıca eklenir.
        </T>
      </Card>
      {targets.capped ? <Banner tone="warning" text="Bu hedef sağlıklı sınırların üzerinde; günlük hedefini güvenli seviyede tuttuk." /> : null}
      <Button title="Devam" onPress={() => setStep(3)} />
      <Button title="Geri" variant="ghost" onPress={() => setStep(1)} />
    </View>,

    <View key="3" style={{ gap: 14 }}>
      <T size={24} weight="800">
        Planın hazır {profile.name ? `, ${profile.name}` : ''} 🎉
      </T>
      <Card>
        {[
          ['🔥', 'Kalori', `${fmtInt(targets.calories)} kcal`],
          ['🥩', 'Protein', `${targets.proteinG} g`],
          ['🍞', 'Karbonhidrat', `${targets.carbsG} g`],
          ['🥑', 'Yağ', `${targets.fatG} g`],
          ['💧', 'Su', `${fmtDec(targets.waterMl / 1000)} L`],
        ].map(([e, l, v]) => (
          <Row key={l}>
            <Text style={{ fontSize: 20 }}>{e}</Text>
            <T style={{ flex: 1 }}>{l}</T>
            <T weight="700">{v}</T>
          </Row>
        ))}
      </Card>
      <Banner
        icon="notifications"
        text="Bir sonraki adımda bildirim izni isteyeceğiz: su, öğün ve seri hatırlatmaları için. Akıllı saatin varsa hatırlatmalar saatine de gelir ve “+250 ml” düğmesiyle bileğinden su ekleyebilirsin."
      />
      <Button title="Başla" icon="checkmark" onPress={finish} />
      <Button title="Geri" variant="ghost" onPress={() => setStep(2)} />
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
