# Denge – geliştirme durumu

- [x] Expo SDK 58 iskeleti, bağımlılıklar
- [x] Çekirdek mantık + testler (kalori/BMR, MET aktiviteleri, yemek veritabanı, seri/rozet/bahçe/seviye, yerel yemek planlayıcı, yakılan kalori kaynağı önceliği, bildirim planı, Open Food Facts, Gemini AI)
- [x] Veri deposu (zustand) + ekranlar (web'de uçtan uca test edildi)
- [x] Yerel entegrasyon kodu (HealthKit, Health Connect, Huawei, bildirimler, kamera/barkod)
- [x] Android prebuild + APK derlemesi (assembleRelease başarılı)
- [x] Doğrulama: tsc, eslint, jest (46 test), expo-doctor (20/20)
- [x] README
- [x] 2. tur: su hedefi sınırları (1,5–5 L), su azaltma, mavi su bardakları, genel hedef + alışkanlıklar, avatar düzenleyici, kurulumda zorunlu su adımı + kullanım rehberi

## Doğrulanamayanlar
- iOS derlemesi (Mac/Xcode gerekir)
- Gerçek cihazda Health Connect / Apple Sağlık / Huawei Health ve saat bildirimleri (emülatör yok)
- Huawei derlemesi (AppGallery Connect dosyası gerekir)
- [x] 3. tur: yemek planı sekmesi kullanıcı isteğiyle kaldırıldı (rozet yerine "30 aktif gün" geldi)
