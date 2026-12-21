import { ImageManipulator, SaveFormat } from 'expo-image-manipulator';
import * as ImagePicker from 'expo-image-picker';
import { Image } from 'expo-image';
import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { View } from 'react-native';

import { Banner, Button, Card, Chips, IconButton, Input, Row, Screen, Spacer, Stepper, T } from '../components/ui';
import { AiError, analyzeFoodPhoto, type DetectedFood } from '../lib/ai';
import { dayKey } from '../lib/date';
import { fmtDec, fmtInt } from '../lib/format';
import { bestMatch } from '../lib/foodSearch';
import { MEALS, scaleNutrients, type MealType } from '../lib/types';
import { logFood } from '../services/actions';
import { getAiConfig } from '../services/aiConfig';
import { useColors } from '../theme';

type Item = DetectedFood & { mult: number; on: boolean };

export default function Photo() {
  const c = useColors();
  const params = useLocalSearchParams<{ meal?: MealType; day?: string }>();
  const day = params.day ?? dayKey();
  const [meal, setMeal] = useState<MealType>(params.meal ?? guessMeal());
  const [uri, setUri] = useState<string | null>(null);
  const [b64, setB64] = useState<string | null>(null);
  const [hint, setHint] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<{ text: string; key?: boolean } | null>(null);
  const [items, setItems] = useState<Item[] | null>(null);
  const [note, setNote] = useState<string | undefined>();

  const pick = async (camera: boolean) => {
    setError(null);
    if (camera) {
      const perm = await ImagePicker.requestCameraPermissionsAsync();
      if (!perm.granted) {
        setError({ text: 'Kamera izni verilmedi. Ayarlardan izin verebilir veya galeriden seçebilirsin.' });
        return;
      }
    }
    const opts: ImagePicker.ImagePickerOptions = { mediaTypes: ['images'], quality: 0.8, allowsEditing: false };
    const res = camera ? await ImagePicker.launchCameraAsync(opts) : await ImagePicker.launchImageLibraryAsync(opts);
    if (res.canceled || !res.assets[0]) return;
    const ctx = ImageManipulator.manipulate(res.assets[0].uri).resize({ width: 896 });
    const img = await (await ctx.renderAsync()).saveAsync({ format: SaveFormat.JPEG, compress: 0.7, base64: true });
    setUri(img.uri);
    setB64(img.base64 ?? null);
    setItems(null);
    if (img.base64) void analyze(img.base64);
  };

  const analyze = async (data = b64) => {
    if (!data) return;
    setBusy(true);
    setError(null);
    try {
      const cfg = await getAiConfig();
      const r = await analyzeFoodPhoto(cfg, data, hint);
      if (!r.isFood || !r.items.length) {
        setError({ text: r.note || 'Fotoğrafta yemek bulamadım. Daha yakından ve aydınlık bir fotoğraf dene.' });
        setItems([]);
      } else {
        setItems(r.items.map((i) => ({ ...i, mult: 1, on: true })));
        setNote(r.note);
      }
    } catch (e) {
      const err = e as AiError;
      setError({ text: err.message || 'Analiz başarısız oldu.', key: err.kind === 'no-key' || err.kind === 'invalid-key' });
    } finally {
      setBusy(false);
    }
  };

  const chosen = (items ?? []).filter((i) => i.on);
  const total = chosen.reduce((s, i) => s + i.kcal * i.mult, 0);

  const save = () => {
    for (const i of chosen) {
      const n = scaleNutrients(i, i.mult);
      logFood(day, {
        meal,
        name: i.name,
        portion: `${i.mult !== 1 ? `${fmtDec(i.mult, 2)} × ` : ''}${i.portion} (~${Math.round(i.grams * i.mult)} g)`,
        source: 'photo',
        foodId: bestMatch(i.name)?.id,
        ...n,
      });
    }
    router.back();
  };

  return (
    <Screen title="Fotoğrafla ekle" headerRight={() => <IconButton icon="close" onPress={() => router.back()} label="Kapat" />}>
      <Chips options={MEALS.map((m) => ({ label: `${m.emoji} ${m.label}`, value: m.id }))} value={meal} onChange={setMeal} />
      {uri ? (
        <Image source={{ uri }} style={{ width: '100%', aspectRatio: 4 / 3, borderRadius: 18, backgroundColor: c.cardAlt }} contentFit="cover" />
      ) : (
        <Card style={{ alignItems: 'center', paddingVertical: 32 }}>
          <T size={56}>📸</T>
          <T weight="700" center>
            Tabağının fotoğrafını çek
          </T>
          <T dim center>
            Yapay zekâ yemekleri tanır, porsiyonu ve kalorisini tahmin eder. Sonra istediğin gibi düzeltebilirsin.
          </T>
        </Card>
      )}
      <Row gap={8}>
        <Button title="Fotoğraf çek" icon="camera" onPress={() => pick(true)} style={{ flex: 1 }} />
        <Button title="Galeriden" icon="images" variant="secondary" onPress={() => pick(false)} style={{ flex: 1 }} />
      </Row>
      <Input value={hint} onChangeText={setHint} placeholder="İpucu (isteğe bağlı): ör. “yarım porsiyon, zeytinyağlı”" />
      {busy ? <Banner icon="sparkles" text="Yapay zekâ tabağını inceliyor…" /> : null}
      {error ? <Banner tone="warning" text={error.text} /> : null}
      {error?.key ? <Button title="Ücretsiz yapay zekâ anahtarı ekle" variant="secondary" icon="key" onPress={() => router.push('/ai-settings')} /> : null}
      {b64 && !busy && (error || items) ? <Button title="Tekrar analiz et" variant="ghost" icon="refresh" onPress={() => analyze()} /> : null}

      {items?.length ? (
        <Card>
          <Row>
            <T size={18} weight="800">
              Bulunanlar
            </T>
            <Spacer />
            <T size={18} weight="800" color={c.primary}>
              {fmtInt(total)} kcal
            </T>
          </Row>
          {items.map((it, idx) => (
            <View key={idx} style={{ gap: 6, opacity: it.on ? 1 : 0.4, borderTopWidth: idx ? 1 : 0, borderColor: c.border, paddingTop: idx ? 10 : 0 }}>
              <Row>
                <View style={{ flex: 1 }}>
                  <T weight="700">{it.name}</T>
                  <T size={13} dim>
                    {it.portion} · ~{Math.round(it.grams * it.mult)} g · {fmtInt(it.kcal * it.mult)} kcal
                    {it.confidence < 0.5 ? ' · emin değilim' : ''}
                  </T>
                </View>
                <IconButton
                  icon={it.on ? 'checkmark-circle' : 'ellipse-outline'}
                  color={c.primary}
                  onPress={() => setItems((l) => l!.map((x, i) => (i === idx ? { ...x, on: !x.on } : x)))}
                  label="Seç"
                />
              </Row>
              <Stepper
                value={it.mult}
                step={0.25}
                min={0.25}
                max={5}
                format={(v) => `${fmtDec(v, 2)}×`}
                onChange={(v) => setItems((l) => l!.map((x, i) => (i === idx ? { ...x, mult: v } : x)))}
              />
            </View>
          ))}
          {note ? <T size={13} dim>{note}</T> : null}
          <T size={12} dim>
            Değerler tahminidir; porsiyonu ayarlayarak düzeltebilirsin.
          </T>
          <Button title={`${chosen.length} yemeği ekle`} icon="add" disabled={!chosen.length} onPress={save} />
        </Card>
      ) : null}
    </Screen>
  );
}

function guessMeal(): MealType {
  const h = new Date().getHours();
  return h < 11 ? 'breakfast' : h < 16 ? 'lunch' : h < 22 ? 'dinner' : 'snack';
}
