import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { Pressable, Text, View } from 'react-native';

import { Banner, Button, Card, Chips, Input, Row, Screen, SwitchRow, T, haptic } from '../components/ui';
import { ACTIVITIES, DURATION_CHIPS, INTENSITY_LABEL, kcalFor, type Intensity } from '../lib/activities';
import { dayKey } from '../lib/date';
import { fmtInt, parseNum } from '../lib/format';
import { notifyChanged } from '../services/actions';
import { useStore } from '../store';
import { useColors } from '../theme';

export default function Activity() {
  const c = useColors();
  const params = useLocalSearchParams<{ day?: string }>();
  const day = params.day ?? dayKey();
  const weight = useStore((s) => s.profile.weightKg);
  const health = useStore((s) => s.days[day]?.health);
  const addActivity = useStore((s) => s.addActivity);
  const [id, setId] = useState('walking');
  const [minutes, setMinutes] = useState(30);
  const [custom, setCustom] = useState('');
  const [intensity, setIntensity] = useState<Intensity>('moderate');
  const hasDevice = !!health && health.activeSource !== 'none' && health.activeKcal > 0;
  const [countWithDevice, setCountWithDevice] = useState(false);

  const mins = custom ? parseNum(custom) : minutes;
  const act = ACTIVITIES.find((a) => a.id === id)!;
  const kcal = kcalFor(id, intensity, weight, mins || 0);

  const save = () => {
    addActivity(day, { activityId: id, name: act.name, emoji: act.emoji, minutes: Math.round(mins), intensity, kcal, countWithDevice: hasDevice ? countWithDevice : true });
    haptic('success');
    notifyChanged();
    router.back();
  };

  return (
    <Screen title="Aktivite ekle">
      {hasDevice ? (
        <Banner
          icon="watch"
          text={`Bugün ${health?.sourceName ?? 'saatinden'} ${fmtInt(health!.activeKcal)} kcal yakılan kalori geldi. Saatini takarak yaptığın sporlar zaten bu sayıya dahil.`}
        />
      ) : (
        <Banner text="Akıllı saat veya sağlık uygulaması verisi yok; buraya eklediğin sporlar yakılan kaloriye eklenir." />
      )}
      <T weight="700">Ne yaptın?</T>
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
        {ACTIVITIES.map((a) => (
          <Pressable
            key={a.id}
            onPress={() => {
              haptic();
              setId(a.id);
            }}
            style={{
              width: '23%',
              flexGrow: 1,
              alignItems: 'center',
              paddingVertical: 10,
              borderRadius: 14,
              backgroundColor: a.id === id ? c.primarySoft : c.card,
              borderWidth: 2,
              borderColor: a.id === id ? c.primary : c.border,
            }}
          >
            <Text style={{ fontSize: 26 }}>{a.emoji}</Text>
            <T size={11} weight="600" center numberOfLines={1}>
              {a.name}
            </T>
          </Pressable>
        ))}
      </View>
      <T weight="700">Ne kadar sürdü?</T>
      <Chips
        options={DURATION_CHIPS.map((d) => ({ label: `${d} dk`, value: d }))}
        value={custom ? -1 : minutes}
        onChange={(v) => {
          setMinutes(v);
          setCustom('');
        }}
      />
      <Input value={custom} onChangeText={setCustom} placeholder="Başka bir süre" keyboardType="number-pad" suffix="dakika" />
      <T weight="700">Ne kadar yoğundu?</T>
      <Chips options={(Object.keys(INTENSITY_LABEL) as Intensity[]).map((k) => ({ label: INTENSITY_LABEL[k], value: k }))} value={intensity} onChange={setIntensity} />
      {hasDevice ? (
        <SwitchRow
          title="Saatim bunu kaydetmedi"
          subtitle="Saati takmadan yaptıysan aç; böylece iki kez sayılmaz."
          value={countWithDevice}
          onChange={setCountWithDevice}
        />
      ) : null}
      <Card style={{ alignItems: 'center' }}>
        <Text style={{ fontSize: 40 }}>{act.emoji}</Text>
        <T size={28} weight="800" color={c.burn}>
          ~{fmtInt(kcal)} kcal
        </T>
        <T dim center>
          {act.name} · {fmtInt(mins || 0)} dk · {INTENSITY_LABEL[intensity].toLowerCase()} · {fmtInt(weight)} kg
        </T>
        <T size={12} dim center>
          Hesap: MET değeri × kilo × süre (dinlenme enerjisi hariç net yakım).
        </T>
      </Card>
      <Button title="Kaydet" icon="checkmark" disabled={!(mins > 0)} onPress={save} />
    </Screen>
  );
}
