# Denge – ücretsiz kalori ve sağlık takibi 🌿

iPhone ve Android’de çalışan, tamamen ücretsiz ve reklamsız bir kalori uygulaması. Hesap ve sunucu yok: tüm veriler telefonda kalır.

## Özellikler

| Özellik | Nasıl çalışır |
| --- | --- |
| 📸 Fotoğraftan kalori | Tabağın fotoğrafını çek; yapay zekâ (Google Gemini, ücretsiz katman) yemekleri, porsiyonu ve kaloriyi tahmin eder. Porsiyonu kaydırarak düzeltebilirsin. |
| 🏷️ Barkod tarama | Kamera ile EAN/UPC barkodu okunur, besin değerleri Open Food Facts’ten (ücretsiz, açık veri) gelir. Bulunamayan ürün bir kez girilir, telefon hatırlar. |
| 🔍 Yemek arama | ~190 Türk yemeği hazır (mercimek çorbası, menemen, lahmacun…). Kendi tariflerini de ekleyebilirsin. Favoriler ve son yenenler var. |
| 🔥 Günlük kalori sayacı | Hedef + yakılan − alınan = kalan. Protein, karbonhidrat ve yağ çubukları. |
| ⚖️ Aylık kilo hedefi | 30 günlük hedef (ayda en fazla 4 kg vermek / 2 kg almak). Mifflin-St Jeor ile günlük kalori hesaplanır; kilo grafiği ve “planında mısın?” takibi. |
| 🏔️ Genel hedef ve alışkanlıklar | Ulaşmak istenen asıl kilo (yüzde, ⭐ kilometre taşları, kalan ay) ve bu ay için önerilen adım. Haftalık alışkanlık hedefleri: hareket günü, adım, su ve protein. |
| 💧 Su | Hedef 1,5–5 L arasında seçilir (30 L gibi uç değerler 😱 uyarısıyla 5 L'ye çekilir). İçilen su artırılır/azaltılır. Ayarlanabilir aralıklarla bildirim. Hedefe ulaşınca o gün susar. Bildirimdeki **+250 ml / +500 ml** düğmeleri akıllı saatten de çalışır. |
| 📋 Yemek planı | Menü kendiliğinden oluşmaz; kullanıcı “Menü oluştur” deyince hedef kaloriye göre 7 günlük Türk mutfağı menüsü kurulur (vejetaryen, vegan, glutensiz, laktozsuz, sevmediklerin). “✨ Bana özel menü” kişisel menü hazırlar. Öğünü tek dokunuşla güne ekle. |
| 🎨 Avatar | Yüz (insanlar + 5 ten rengi, hayvanlar), arka plan rengi, aksesuar, çerçeve ve motto. Bazı aksesuar/çerçeveler seviye ve rozetle açılır. |
| 🔥 Seri (streak) | Her gün kayıt yapınca seri büyür. Her 7 günde bir “mola kartı” kazanılır; bir gün kaçırınca seri korunur. Akşam nazik bir seri hatırlatması gelir. |
| 🏆 Rozet ve ödüller | 29 rozet. Her rozet para değil, “mutluluk kartı” açar (ör. “Sevdiğin bir şarkıyı aç ve iki dakika dans et”). Seviye atladıkça yeni renk temaları açılır; her gün bahçene bir bitki eklenir. |
| ⌚ Sağlık ve akıllı saat | iPhone: Apple Sağlık. Android: Health Connect (+ isteğe bağlı Huawei Health). Yakılan kalori, adım, antrenman ve kilo okunur; su, yemek ve kilo geri yazılır. |
| ✍️ Elle aktivite | Saat ve sağlık verisi yoksa 24 spor (basketbol, yüzme, yürüyüş, koşu, futbol…) 10/15/20/30… dakika ve hafif/orta/yoğun olarak girilir, MET formülüyle net kalori hesaplanır. |

### Yakılan kalori önceliği

1. **Akıllı saat** verisi varsa (Apple Watch, Galaxy Watch, Pixel Watch, Huawei, Xiaomi, Amazfit, Garmin…) o kullanılır.
2. Yoksa telefonun **sağlık uygulamasındaki** aktif kalori; o da yoksa adımlardan tahmin.
3. İkisi de yoksa **elle eklenen sporlar**. Saat verisi varken elle eklenen bir spor, “Saatim bunu kaydetmedi” seçilirse ayrıca eklenir (çift sayım olmaz).

Farklı uygulamalar aynı kaloriyi yazarsa en büyük kaynak alınır, toplanmaz.

## Markalara göre kurulum

**iPhone** – Uygulamada Profil › Akıllı saat › Apple Sağlık › Bağlan.

| Saat / uygulama | Yapılacak |
| --- | --- |
| Apple Watch | Otomatik |
| Huawei / Honor saat | Huawei Health › Ben › Ayarlar › Veri paylaşımı › Sağlık |
| Xiaomi Mi Band / Redmi Watch | Mi Fitness › Profil › Apple Sağlık |
| Amazfit | Zepp › Profil › Apple Sağlık |
| Garmin, Fitbit, Polar | Kendi uygulamalarında Apple Sağlık bağlantısı |

**Android** – Uygulamada Profil › Akıllı saat › Health Connect › Bağlan (Android 13 ve öncesinde Health Connect’in Play Store’dan yüklenmesi gerekir, uygulama yönlendirir).

| Saat / uygulama | Yapılacak |
| --- | --- |
| Samsung Galaxy Watch | Samsung Health › Ayarlar › Health Connect |
| Pixel Watch / Fitbit | Fitbit › Health Connect eşitlemesi |
| Xiaomi / Redmi | Mi Fitness › Profil › Health Connect |
| Amazfit | Zepp › Profil › Hesaplarım › Health Connect |
| Huawei / Honor | Huawei Health, Health Connect’e veri göndermez. Huawei sürümünü derle (aşağıda) ve “Huawei Health”i seç. |

**Saatte hatırlatma:** Bildirimler telefondan eşleşmiş saate otomatik iletilir (Apple Watch, Wear OS, Galaxy Watch, Huawei, Xiaomi, Amazfit). Su bildirimindeki “+250 ml” düğmesi saatten basıldığında su telefona eklenir ve sağlık uygulamasına yazılır.

## Ücretsiz yapay zekâ

Fotoğraf analizi ve yapay zekâ planı Google Gemini’nin ücretsiz katmanını kullanır. Üç seçenek var:

1. **Kullanıcı kendi anahtarını ekler:** Profil › Yapay zekâ › aistudio.google.com/apikey’den alınan anahtarı yapıştır (ücretsiz, kart gerekmez). Anahtar telefonda şifreli saklanır.
2. **Derlemeye anahtar gömmek:** `EXPO_PUBLIC_GEMINI_API_KEY=... npx expo run:android`. Kendi cihazların için uygundur; anahtar uygulama içinden okunabilir, mağazaya koyacaksan 3. seçeneği kullan.
3. **Ücretsiz ara sunucu:** `server/ai-proxy` Cloudflare Workers ücretsiz planında çalışır, anahtar sunucuda kalır:
   ```bash
   cd server/ai-proxy
   npx wrangler deploy
   npx wrangler secret put GEMINI_API_KEY
   ```
   Sonra uygulamayı `EXPO_PUBLIC_AI_PROXY_URL=https://denge-ai-proxy.<hesabın>.workers.dev` ile derle.

Modeller sırayla denenir (`gemini-3.5-flash-lite` → `gemini-3.1-flash-lite` → `gemini-flash-latest`); biri kotaya takılırsa bir sonrakine geçilir. Anahtar yoksa uygulamanın geri kalanı yine tamamen çalışır.

## Geliştirme

```bash
npm install
npm test            # 41 birim testi (kalori, MET, seri, rozet, plan, barkod, yapay zekâ)
npm run typecheck
npx expo start      # Expo Go yerine geliştirme derlemesi gerekir (sağlık modülleri yerel kod içerir)
```

### Android

```bash
npx expo prebuild -p android
cd android && ./gradlew assembleRelease
# APK: android/app/build/outputs/apk/release/app-release.apk
```

Huawei Health desteğiyle derlemek için AppGallery Connect’te uygulama oluşturup Health Kit’i aç, `agconnect-services.json` dosyasını `huawei/` klasörüne koy ve:

```bash
EXPO_PUBLIC_HUAWEI=1 npx expo prebuild -p android --clean
cd android && EXPO_PUBLIC_HUAWEI=1 ./gradlew assembleRelease
```

### iPhone

Mac + Xcode gerekir: `npx expo run:ios`, ya da bulutta `npx eas build -p ios` (Apple Developer hesabı gerekir). HealthKit yetkisi ve Türkçe izin metinleri `app.json` içinde tanımlı.

## Proje yapısı

```
src/app/          ekranlar (expo-router): (tabs)/ Bugün, Plan, İlerleme, Ödüller, Profil
src/lib/          saf mantık + testler: nutrition, activities, burned, summary, gamification, mealPlanner, ai, openFoodFacts
src/health/       index.ios.ts (HealthKit), index.android.ts (Health Connect), huawei.ts (HMS)
src/services/     bildirimler, sağlık eşitleme, yapay zekâ anahtarı
src/store/        zustand + AsyncStorage (cihazda kalıcı)
server/ai-proxy/  isteğe bağlı ücretsiz Gemini ara sunucusu
```

> Denge tıbbi tavsiye vermez. Sağlık sorunun varsa doktoruna veya diyetisyene danış.
