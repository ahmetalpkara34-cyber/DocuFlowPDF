# AAPL Trading Bot (Alpaca, sadece kağıt para)

Videodaki bot: **AAPL üzerinde 20/50 günlük hareketli ortalama kesişimi.**

| Kural | Ne yapar |
|---|---|
| 20 günlük ortalama 50 günlüğün **üstüne** çıkarsa ve AAPL'niz yoksa | **10 hisse AL** |
| 20 günlük ortalama 50 günlüğün **altına** inerse | **Tüm AAPL pozisyonunu SAT** |
| Diğer her durumda | **BEKLE** (hiçbir şey yapma) |

- Her işlem günü **kapanıştan 15 dakika önce** piyasaya bakar.
- Her kararı `trades.log` dosyasına yazar.
- **Sadece paper (kağıt para) hesap.** Kodda `paper=True` sabit; gerçek hesaba geçiş anahtarı yok.

> Bu yatırım tavsiyesi değildir. Bot öğrenme amaçlıdır.

---

## Videodaki adımlar: sizin yapmanız gerekenler

Bu adımlar sizin hesabınızı ve bilgisayarınızı gerektiriyor, o yüzden bunları ben yapamam:

1. **Claude Desktop uygulamasını kurun** (Mac/Windows) → üstteki **Code** sekmesine tıklayın.
2. **Klasör**: Bu `trading-bot` klasörünü bilgisayarınıza indirip Claude Code'da açın.
3. **Alpaca hesabı**: alpaca.markets → *Trading API* hesabı açın → sol üstten **paper trading** hesabı oluşturun (videoda 50.000 $).
4. **Anahtarlar**: Alpaca panelinde **Generate New Keys** → *Key* ve *Secret*'ı kopyalayın.
   ⚠️ Secret bir daha gösterilmez, hemen bir yere kaydedin.
5. **Alpaca MCP'yi Claude'a bağlayın** (Claude ile sohbet ederek işlem yapmak için):
   Claude Desktop → hesabınız (sol alt) → **Settings → Developer → Edit Config**.
   `claude_desktop_config.example.json` dosyasındaki içeriği yapıştırın, anahtarlarınızı tırnakların içine yazın.
   (Başka bir MCP zaten varsa önceki bloğun kapanan `}` işaretinden sonra virgül koyup `"alpaca": {...}` bloğunu ekleyin.)
   `uv` kurulu olmalı: https://docs.astral.sh/uv/
   Claude'u **tamamen kapatıp yeniden açın** → Settings → Developer'da *alpaca* "running" görünmeli.
6. **Bağlantıyı test edin**: Claude Code'a şunu yazın:
   *"I want to test the connection to my Alpaca account. Can you please tell me how much money I have and whether I own any stocks?"*

## Botu çalıştırma

```bash
cd trading-bot
python3 -m venv .venv && source .venv/bin/activate   # Windows: .venv\Scripts\activate
pip install -r requirements.txt
cp .env.example .env        # sonra .env içine paper anahtarlarınızı yazın

python bot.py --once --dry-run   # şimdi kontrol et, emir GÖNDERME (ilk deneme için)
python bot.py --once             # şimdi kontrol et ve gerekirse emir gönder
python bot.py                    # sürekli çalış: her işlem günü kapanıştan 15 dk önce
python backtest.py --years 5     # kuralları geçmiş 5 yıllık veride dene
python -m pytest -q tests        # testler (anahtar gerekmez)
```

`python bot.py` açık kaldığı sürece çalışır. Bilgisayar kapanırsa veya uykuya geçerse bot da durur.
Tatilleri ve erken kapanışları Alpaca'nın piyasa saatinden (`clock`) okuyarak kendisi ayarlar.

## MCP ile bot arasındaki fark

- **Alpaca MCP**: Claude ile sohbette "1 Apple hissesi al" gibi işlemler yapmanızı sağlar.
- **`bot.py`**: Aynı Alpaca hesabını Alpaca'nın resmi Python kütüphanesiyle kullanır. Böylece Claude açık olmadan da her gün kendiliğinden çalışır.
  Her ikisi de **aynı anahtarları** ve **aynı paper hesabı** kullanır.

## Dosyalar

| Dosya | Açıklama |
|---|---|
| `strategy.py` | Kesişim kuralları (saf mantık) |
| `bot.py` | Alpaca'ya bağlanır, karar verir, emir gönderir, `trades.log`'a yazar, zamanlar |
| `backtest.py` | Geçmiş veride basit test |
| `tests/` | Anahtar gerektirmeyen birim testleri |
| `.env.example` | Anahtar şablonu (`.env` asla paylaşılmamalı) |
| `claude_desktop_config.example.json` | Claude Desktop için Alpaca MCP ayarı |

## Notlar

- Kapanıştan 15 dk önce günün mumu henüz bitmemiştir; bot bugünün kapanışı yerine **son işlem fiyatını** kullanır.
- Veri ücretsiz **IEX** akışından gelir (ücretsiz Alpaca hesaplarıyla çalışır).
- Emirler piyasa emridir (`market`, `day`). Piyasa kapalıyken gönderilirse açılışta gerçekleşir.
