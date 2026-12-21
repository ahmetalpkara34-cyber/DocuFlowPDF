import { useEffect, useState } from 'react';
import { Linking } from 'react-native';

import { Banner, Button, Card, H, Input, Screen, T } from '../components/ui';
import { getSavedKey, saveAiKey } from '../services/aiConfig';

export default function AiSettings() {
  const [key, setKey] = useState('');
  const [proxy, setProxy] = useState('');
  const [builtIn, setBuiltIn] = useState(false);
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    getSavedKey().then((s) => {
      setKey(s.key ?? '');
      setProxy(s.proxy ?? '');
      setBuiltIn(s.builtIn);
    });
  }, []);

  return (
    <Screen title="Akıllı özellikler">
      <Card>
        <H>Fotoğraf analizi ve özel menü</H>
        <T dim style={{ lineHeight: 21 }}>
          Fotoğraftan kalori hesaplama ve kişisel yemek planı Google Gemini ile çalışır. Google AI Studio’dan alınan anahtar ücretsizdir; kredi kartı gerekmez. Anahtar
          yalnızca bu telefonda, şifreli olarak saklanır.
        </T>
        {builtIn ? <Banner tone="success" text="Bu uygulama sürümünde akıllı özellikler hazır geliyor; anahtar eklemene gerek yok." /> : null}
      </Card>

      <Card>
        <H>Anahtarı nasıl alırım? (1 dakika)</H>
        <T>1. aistudio.google.com/apikey adresini aç ve Google hesabınla giriş yap.</T>
        <T>2. “Create API key” düğmesine bas.</T>
        <T>3. Oluşan anahtarı kopyala ve aşağıya yapıştır.</T>
        <Button title="Google AI Studio’yu aç" icon="open-outline" variant="secondary" onPress={() => Linking.openURL('https://aistudio.google.com/apikey')} />
      </Card>

      <Card>
        <Input label="Gemini API anahtarı" value={key} onChangeText={(t) => { setKey(t); setSaved(false); }} placeholder="AIza…" autoCapitalize="none" autoCorrect={false} secureTextEntry />
        <Input
          label="Ya da ara sunucu adresi (isteğe bağlı)"
          value={proxy}
          onChangeText={(t) => { setProxy(t); setSaved(false); }}
          placeholder="https://…workers.dev"
          autoCapitalize="none"
          autoCorrect={false}
        />
        <Button
          title={saved ? 'Kaydedildi ✓' : 'Kaydet'}
          onPress={async () => {
            await saveAiKey(key, proxy);
            setSaved(true);
          }}
        />
        {key ? <Button title="Anahtarı sil" variant="ghost" onPress={async () => { await saveAiKey(null, null); setKey(''); setProxy(''); }} /> : null}
      </Card>
      <Banner text="Anahtar olmadan da uygulamanın geri kalanı (arama, barkod, hazır yemek menüsü, hatırlatmalar, saat bağlantısı) tamamen çalışır." />
      <T size={12} dim>
        Ücretsiz katmanda Google, gönderilen fotoğrafları hizmetini geliştirmek için kullanabilir. Bunu istemiyorsan yüzünün veya kişisel bilgilerin görünmediği fotoğraflar
        çek.
      </T>
    </Screen>
  );
}
