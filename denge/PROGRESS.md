# Denge – geliştirme durumu

- [x] Expo SDK 58 iskeleti, bağımlılıklar
- [x] Çekirdek mantık + testler (kalori/BMR, MET aktiviteleri, yemek veritabanı, seri/rozet/bahçe/seviye, yerel yemek planlayıcı, yakılan kalori kaynağı önceliği, bildirim planı, Open Food Facts, Gemini AI)
- [x] Veri deposu (zustand) + ekranlar (web'de uçtan uca test edildi)
- [x] Yerel entegrasyon kodu (HealthKit, Health Connect, Huawei, bildirimler, kamera/barkod)
- [x] Android prebuild + APK derlemesi (assembleRelease başarılı)
- [x] Doğrulama: tsc, eslint, jest (44 test), expo-doctor (20/20)
- [x] README

## Doğrulanamayanlar
- iOS derlemesi (Mac/Xcode gerekir)
- Gerçek cihazda Health Connect / Apple Sağlık / Huawei Health ve saat bildirimleri (emülatör yok)
- Huawei derlemesi (AppGallery Connect dosyası gerekir)
