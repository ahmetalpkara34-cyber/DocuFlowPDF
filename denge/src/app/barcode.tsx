import { CameraView, useCameraPermissions, type BarcodeScanningResult } from 'expo-camera';
import { Image } from 'expo-image';
import { router, useLocalSearchParams } from 'expo-router';
import { useRef, useState } from 'react';
import { Linking, Platform, View } from 'react-native';

import { Banner, Button, IconButton, Card, Chips, Input, Row, Screen, Spacer, T, haptic } from '../components/ui';
import { dayKey } from '../lib/date';
import { fmtDec, fmtInt, parseNum } from '../lib/format';
import { LookupError, lookupBarcode, nutrientsForGrams, type Product } from '../lib/openFoodFacts';
import { MEALS, type MealType } from '../lib/types';
import { logFood } from '../services/actions';
import { useStore } from '../store';
import { useColors } from '../theme';

export default function Barcode() {
  const c = useColors();
  const params = useLocalSearchParams<{ meal?: MealType; day?: string }>();
  const day = params.day ?? dayKey();
  const [meal, setMeal] = useState<MealType>(params.meal ?? 'snack');
  const [perm, requestPerm] = useCameraPermissions();
  const [code, setCode] = useState<string | null>(null);
  const [manual, setManual] = useState('');
  const [busy, setBusy] = useState(false);
  const [product, setProduct] = useState<Product | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [grams, setGrams] = useState('100');
  const cache = useStore((s) => s.products);
  const cacheProduct = useStore((s) => s.cacheProduct);
  const lock = useRef(false);

  const lookup = async (bc: string) => {
    const clean = bc.replace(/\D/g, '');
    if (clean.length < 8) return;
    setCode(clean);
    setError(null);
    setNotFound(false);
    setProduct(null);
    const cached = cache[clean];
    if (cached) return show(cached);
    setBusy(true);
    try {
      const p = await lookupBarcode(clean);
      cacheProduct(p);
      show(p);
    } catch (e) {
      if (e instanceof LookupError && e.kind === 'not-found') setNotFound(true);
      else setError('İnternet bağlantısı yok gibi görünüyor. Tekrar dene.');
    } finally {
      setBusy(false);
    }
  };

  const show = (p: Product) => {
    haptic('success');
    setProduct(p);
    setGrams(String(p.servingGrams ?? 100));
  };

  const onScan = (r: BarcodeScanningResult) => {
    if (lock.current || product || busy) return;
    lock.current = true;
    void lookup(r.data).finally(() => setTimeout(() => (lock.current = false), 1500));
  };

  const g = parseNum(grams);
  const n = product ? nutrientsForGrams(product, g || 0) : null;

  const add = () => {
    if (!product || !n) return;
    logFood(day, {
      meal,
      name: product.brand ? `${product.name} (${product.brand})` : product.name,
      portion: `${fmtInt(g)} g`,
      source: 'barcode',
      barcode: product.barcode,
      ...n,
    });
    router.back();
  };

  const reset = () => {
    setProduct(null);
    setCode(null);
    setNotFound(false);
    setError(null);
  };

  const cameraOk = Platform.OS !== 'web' && perm?.granted;

  return (
    <Screen title="Barkod tara" headerRight={() => <IconButton icon="close" onPress={() => router.back()} label="Kapat" />}>
      {!product && !notFound ? (
        cameraOk ? (
          <View style={{ borderRadius: 20, overflow: 'hidden', height: 260, backgroundColor: '#000' }}>
            <CameraView
              style={{ flex: 1 }}
              facing="back"
              barcodeScannerSettings={{ barcodeTypes: ['ean13', 'ean8', 'upc_a', 'upc_e'] }}
              onBarcodeScanned={onScan}
            />
            <View pointerEvents="none" style={{ position: 'absolute', left: '12%', right: '12%', top: '42%', height: 2, backgroundColor: c.danger, opacity: 0.8 }} />
          </View>
        ) : Platform.OS !== 'web' ? (
          <Card style={{ alignItems: 'center' }}>
            <T size={48}>🏷️</T>
            <T center>Ambalajdaki barkodu taramak için kamera iznine ihtiyacımız var.</T>
            <Button title="Kamerayı aç" icon="camera" onPress={requestPerm} />
          </Card>
        ) : (
          <Banner text="Web sürümünde kamera ile tarama yok; barkod numarasını aşağıya yazabilirsin." />
        )
      ) : null}

      {!product ? (
        <Row>
          <View style={{ flex: 1 }}>
            <Input value={manual} onChangeText={setManual} placeholder="Barkodu elle yaz (8-13 hane)" keyboardType="number-pad" maxLength={14} />
          </View>
          <Button title="Bul" small onPress={() => lookup(manual)} disabled={manual.replace(/\D/g, '').length < 8} />
        </Row>
      ) : null}

      {busy ? <Banner icon="search" text={`${code} aranıyor…`} /> : null}
      {error ? <Banner tone="warning" text={error} /> : null}

      {notFound && code ? <NotFound code={code} onSaved={(p) => { cacheProduct(p); setNotFound(false); show(p); }} onRetry={reset} /> : null}

      {product && n ? (
        <Card>
          <Row>
            {product.imageUrl ? <Image source={{ uri: product.imageUrl }} style={{ width: 64, height: 64, borderRadius: 12 }} contentFit="contain" /> : <T size={40}>📦</T>}
            <View style={{ flex: 1 }}>
              <T size={17} weight="800">
                {product.name}
              </T>
              {product.brand ? <T dim>{product.brand}</T> : null}
              <T size={12} dim>
                100 g: {fmtInt(product.per100.kcal)} kcal · P {fmtDec(product.per100.protein)} · K {fmtDec(product.per100.carbs)} · Y {fmtDec(product.per100.fat)}
              </T>
            </View>
          </Row>
          <Chips options={MEALS.map((m) => ({ label: `${m.emoji} ${m.label}`, value: m.id }))} value={meal} onChange={setMeal} />
          <Input label="Ne kadar yedin?" value={grams} onChangeText={setGrams} keyboardType="decimal-pad" suffix="g / ml" />
          <Row gap={8} style={{ flexWrap: 'wrap' }}>
            {[
              product.servingGrams ? { l: product.servingLabel || `1 porsiyon (${product.servingGrams} g)`, v: product.servingGrams } : null,
              { l: '100 g', v: 100 },
              product.packageGrams ? { l: `Tüm paket (${product.packageGrams} g)`, v: product.packageGrams } : null,
            ]
              .filter((x): x is { l: string; v: number } => !!x)
              .map((x) => (
                <Button key={x.l} title={x.l} small variant="secondary" onPress={() => setGrams(String(x.v))} />
              ))}
          </Row>
          <Row>
            <T size={22} weight="800" color={c.primary}>
              {fmtInt(n.kcal)} kcal
            </T>
            <Spacer />
            <T dim>
              P {fmtDec(n.protein)} · K {fmtDec(n.carbs)} · Y {fmtDec(n.fat)}
            </T>
          </Row>
          <Button title="Ekle" icon="add" disabled={!(g > 0)} onPress={add} />
          <Button title="Başka ürün tara" variant="ghost" onPress={reset} />
          <T size={11} dim center>
            Veriler: Open Food Facts (ücretsiz, açık veritabanı)
          </T>
        </Card>
      ) : null}
    </Screen>
  );
}

function NotFound({ code, onSaved, onRetry }: { code: string; onSaved: (p: Product) => void; onRetry: () => void }) {
  const [name, setName] = useState('');
  const [kcal, setKcal] = useState('');
  const [p, setP] = useState('');
  const [cb, setCb] = useState('');
  const [f, setF] = useState('');
  return (
    <Card>
      <T size={17} weight="800">
        Bu ürünü bulamadık 🤔
      </T>
      <T dim>Ambalajdaki “100 g için besin değerleri” tablosundan bir kez gir; bir dahaki taramada telefonun hatırlar.</T>
      <Input label="Ürün adı" value={name} onChangeText={setName} />
      <Input label="100 g için kalori" value={kcal} onChangeText={setKcal} keyboardType="decimal-pad" suffix="kcal" />
      <Row>
        <Input label="Protein" value={p} onChangeText={setP} keyboardType="decimal-pad" suffix="g" />
        <Input label="Karb." value={cb} onChangeText={setCb} keyboardType="decimal-pad" suffix="g" />
        <Input label="Yağ" value={f} onChangeText={setF} keyboardType="decimal-pad" suffix="g" />
      </Row>
      <Button
        title="Kaydet"
        disabled={!name.trim() || !(parseNum(kcal) > 0)}
        onPress={() =>
          onSaved({ barcode: code, name: name.trim(), per100: { kcal: parseNum(kcal), protein: parseNum(p) || 0, carbs: parseNum(cb) || 0, fat: parseNum(f) || 0 } })
        }
      />
      <Button title="Open Food Facts’e ekleyerek herkese yardım et" variant="ghost" icon="globe" onPress={() => Linking.openURL(`https://world.openfoodfacts.org/cgi/product.pl?code=${code}`)} />
      <Button title="Tekrar tara" variant="ghost" onPress={onRetry} />
    </Card>
  );
}
