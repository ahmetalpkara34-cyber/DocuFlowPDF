/**
 * Built-in food list (approximate values per typical Turkish portion).
 * Sources: USDA FoodData Central for basic foods and typical recipes for Turkish dishes.
 * Values are estimates; portions can be scaled in the app.
 */

export type FoodCategory =
  | 'kahvalti'
  | 'corba'
  | 'ana'
  | 'baklagil'
  | 'sebze'
  | 'hamur'
  | 'fastfood'
  | 'salata'
  | 'meyve'
  | 'kuruyemis'
  | 'sut'
  | 'tatli'
  | 'icecek'
  | 'temel';

export const CATEGORY_LABEL: Record<FoodCategory, string> = {
  kahvalti: 'Kahvaltılık',
  corba: 'Çorbalar',
  ana: 'Et, tavuk, balık',
  baklagil: 'Baklagiller',
  sebze: 'Sebze yemekleri',
  hamur: 'Hamur işi, pilav, makarna',
  fastfood: 'Sokak lezzeti ve fast food',
  salata: 'Salata ve mezeler',
  meyve: 'Meyveler',
  kuruyemis: 'Kuruyemiş ve atıştırmalık',
  sut: 'Süt ürünleri',
  tatli: 'Tatlılar',
  icecek: 'İçecekler',
  temel: 'Temel gıdalar',
};

/** v = vegetarian, V = vegan, g = gluten-free, l = lactose-free */
export type Tag = 'v' | 'V' | 'g' | 'l';

export interface Food {
  id: string;
  name: string;
  category: FoodCategory;
  portion: string;
  grams: number;
  kcal: number;
  protein: number;
  carbs: number;
  fat: number;
  tags: Tag[];
}

type Row = [string, string, FoodCategory, string, number, number, number, number, number, string];

const ROWS: Row[] = [
  // Kahvaltılık
  ['haslanmis-yumurta', 'Haşlanmış yumurta', 'kahvalti', '1 adet', 50, 75, 6.5, 0.5, 5, 'vgl'],
  ['sahanda-yumurta', 'Sahanda yumurta', 'kahvalti', '2 yumurta', 110, 200, 13, 1, 16, 'vgl'],
  ['omlet', 'Sade omlet', 'kahvalti', '2 yumurtalı', 120, 190, 13, 1.5, 14, 'vg'],
  ['peynirli-omlet', 'Peynirli omlet', 'kahvalti', '2 yumurtalı', 150, 280, 19, 2, 21, 'vg'],
  ['menemen', 'Menemen', 'kahvalti', '1 porsiyon', 220, 230, 12, 9, 16, 'vgl'],
  ['sucuklu-yumurta', 'Sucuklu yumurta', 'kahvalti', '1 porsiyon', 150, 380, 22, 2, 31, 'gl'],
  ['beyaz-peynir', 'Beyaz peynir', 'kahvalti', '1 dilim', 30, 80, 5, 0.5, 6.5, 'vg'],
  ['kasar', 'Kaşar peyniri', 'kahvalti', '1 dilim', 25, 95, 6.5, 0.5, 7.5, 'vg'],
  ['lor', 'Lor peyniri', 'kahvalti', '2 yemek kaşığı', 50, 50, 6, 1.5, 2, 'vg'],
  ['siyah-zeytin', 'Siyah zeytin', 'kahvalti', '5 adet', 20, 55, 0.4, 1.2, 5.5, 'vVgl'],
  ['yesil-zeytin', 'Yeşil zeytin', 'kahvalti', '5 adet', 20, 30, 0.2, 0.8, 3, 'vVgl'],
  ['bal', 'Bal', 'kahvalti', '1 yemek kaşığı', 20, 62, 0, 17, 0, 'vgl'],
  ['recel', 'Reçel', 'kahvalti', '1 yemek kaşığı', 20, 50, 0, 13, 0, 'vVgl'],
  ['tereyagi', 'Tereyağı', 'kahvalti', '1 tatlı kaşığı', 5, 36, 0, 0, 4, 'vg'],
  ['kaymak', 'Kaymak', 'kahvalti', '1 yemek kaşığı', 15, 85, 0.5, 0.5, 9, 'vg'],
  ['tahin-pekmez', 'Tahin pekmez', 'kahvalti', '1+1 yemek kaşığı', 35, 165, 3, 18, 9, 'vVgl'],
  ['findik-ezmesi', 'Kakaolu fındık kreması', 'kahvalti', '1 yemek kaşığı', 20, 108, 1.2, 11.5, 6, 'vg'],
  ['fistik-ezmesi', 'Fıstık ezmesi', 'kahvalti', '1 yemek kaşığı', 16, 95, 4, 3, 8, 'vVgl'],
  ['yulaf-sutlu', 'Sütlü yulaf lapası', 'kahvalti', '1 kase', 250, 280, 11, 42, 7, 'v'],
  ['yulaf', 'Yulaf ezmesi (kuru)', 'kahvalti', '4 yemek kaşığı', 40, 150, 5, 26, 3, 'vVl'],
  ['granola', 'Granola', 'kahvalti', '1 kase', 50, 225, 5, 32, 9, 'vV'],
  ['misir-gevregi', 'Mısır gevreği', 'kahvalti', '1 kase', 30, 115, 2, 25, 0.5, 'vVl'],
  ['domates-salatalik', 'Domates ve salatalık', 'kahvalti', '1 tabak', 200, 35, 1.5, 7, 0.3, 'vVgl'],
  ['avokado', 'Avokado', 'kahvalti', 'Yarım adet', 70, 112, 1.4, 6, 10, 'vVgl'],

  // Çorbalar
  ['mercimek-corbasi', 'Mercimek çorbası', 'corba', '1 kase', 250, 150, 8, 22, 3.5, 'vVl'],
  ['ezogelin', 'Ezogelin çorbası', 'corba', '1 kase', 250, 160, 7, 24, 4, 'vVl'],
  ['tavuk-suyu-corba', 'Tavuk suyu çorba', 'corba', '1 kase', 250, 110, 8, 12, 3, ''],
  ['yayla-corbasi', 'Yayla çorbası', 'corba', '1 kase', 250, 150, 6, 18, 6, 'vg'],
  ['domates-corbasi', 'Domates çorbası', 'corba', '1 kase', 250, 120, 3, 15, 5, 'v'],
  ['tarhana', 'Tarhana çorbası', 'corba', '1 kase', 250, 140, 5, 22, 3.5, 'v'],
  ['sebze-corbasi', 'Sebze çorbası', 'corba', '1 kase', 250, 90, 2.5, 14, 2.5, 'vVgl'],
  ['iskembe', 'İşkembe çorbası', 'corba', '1 kase', 250, 190, 14, 10, 10, ''],
  ['mantar-corbasi', 'Kremalı mantar çorbası', 'corba', '1 kase', 250, 170, 4, 13, 11, 'v'],

  // Et, tavuk, balık
  ['izgara-tavuk', 'Izgara tavuk göğsü', 'ana', '1 porsiyon', 150, 250, 46, 0, 6, 'gl'],
  ['tavuk-sote', 'Tavuk sote', 'ana', '1 porsiyon', 250, 320, 32, 10, 16, 'gl'],
  ['tavuk-but', 'Fırın tavuk but', 'ana', '1 adet', 150, 330, 30, 0, 23, 'gl'],
  ['kofte', 'Izgara köfte', 'ana', '6 adet', 150, 380, 26, 8, 27, 'l'],
  ['adana', 'Adana kebap', 'ana', '1 porsiyon (lavaşsız)', 180, 520, 32, 3, 42, 'gl'],
  ['sis-kebap', 'Şiş kebap', 'ana', '1 porsiyon', 180, 380, 40, 2, 23, 'gl'],
  ['et-doner-porsiyon', 'Et döner (porsiyon)', 'ana', '1 porsiyon', 150, 420, 30, 4, 31, 'gl'],
  ['iskender', 'İskender kebap', 'ana', '1 porsiyon', 400, 900, 45, 55, 55, ''],
  ['tas-kebabi', 'Tas kebabı', 'ana', '1 porsiyon', 250, 360, 28, 14, 21, 'gl'],
  ['kuzu-pirzola', 'Kuzu pirzola', 'ana', '3 adet', 150, 430, 33, 0, 33, 'gl'],
  ['biftek', 'Izgara biftek', 'ana', '1 porsiyon', 150, 330, 40, 0, 18, 'gl'],
  ['levrek', 'Izgara levrek', 'ana', '1 porsiyon', 200, 260, 40, 0, 11, 'gl'],
  ['somon', 'Fırın somon', 'ana', '1 porsiyon', 150, 310, 33, 0, 19, 'gl'],
  ['hamsi', 'Hamsi tava', 'ana', '1 porsiyon', 150, 380, 26, 12, 25, 'l'],
  ['ton-baligi', 'Ton balığı (süzülmüş)', 'ana', '1 kutu', 80, 110, 24, 0, 1.5, 'gl'],
  ['karniyarik', 'Karnıyarık', 'ana', '1 porsiyon', 250, 380, 14, 18, 28, 'gl'],
  ['etli-turlu', 'Etli türlü', 'ana', '1 porsiyon', 300, 300, 18, 20, 16, 'gl'],
  ['hunkar-begendi', 'Hünkar beğendi', 'ana', '1 porsiyon', 300, 520, 28, 20, 36, 'g'],
  ['tavuk-haslama', 'Haşlanmış tavuk', 'ana', '1 porsiyon', 150, 220, 35, 0, 8, 'gl'],

  // Baklagiller
  ['kuru-fasulye', 'Kuru fasulye', 'baklagil', '1 porsiyon', 250, 290, 15, 38, 8, 'vVgl'],
  ['etli-kuru-fasulye', 'Etli kuru fasulye', 'baklagil', '1 porsiyon', 250, 340, 20, 36, 12, 'gl'],
  ['nohut', 'Nohut yemeği', 'baklagil', '1 porsiyon', 250, 300, 14, 40, 9, 'vVgl'],
  ['barbunya', 'Zeytinyağlı barbunya', 'baklagil', '1 porsiyon', 200, 230, 10, 30, 8, 'vVgl'],
  ['yesil-mercimek', 'Yeşil mercimek yemeği', 'baklagil', '1 porsiyon', 250, 260, 16, 38, 5, 'vVgl'],
  ['humus', 'Humus', 'baklagil', '3 yemek kaşığı', 50, 85, 4, 7, 5, 'vVgl'],
  ['falafel', 'Falafel', 'baklagil', '4 adet', 100, 330, 13, 32, 18, 'vVl'],

  // Sebze yemekleri
  ['taze-fasulye', 'Zeytinyağlı taze fasulye', 'sebze', '1 porsiyon', 200, 150, 4, 16, 8, 'vVgl'],
  ['imam-bayildi', 'İmam bayıldı', 'sebze', '1 porsiyon', 200, 260, 3.5, 18, 20, 'vVgl'],
  ['zy-dolma', 'Zeytinyağlı yaprak sarma', 'sebze', '6 adet', 120, 230, 3.5, 30, 11, 'vVl'],
  ['etli-dolma', 'Etli biber dolması', 'sebze', '2 adet', 250, 330, 15, 28, 17, 'l'],
  ['ispanak', 'Ispanak yemeği', 'sebze', '1 porsiyon', 200, 140, 6, 10, 9, 'vgl'],
  ['patlican-musakka', 'Patlıcan musakka', 'sebze', '1 porsiyon', 250, 350, 15, 16, 25, 'gl'],
  ['turlu', 'Zeytinyağlı türlü', 'sebze', '1 porsiyon', 250, 180, 4, 20, 9, 'vVgl'],
  ['kabak-mucver', 'Mücver', 'sebze', '3 adet', 120, 240, 8, 16, 16, 'v'],
  ['firin-sebze', 'Fırın sebze', 'sebze', '1 porsiyon', 200, 150, 3, 18, 7, 'vVgl'],
  ['enginar', 'Zeytinyağlı enginar', 'sebze', '1 adet', 150, 160, 4, 15, 9, 'vVgl'],

  // Hamur işi, pilav, makarna
  ['pirinc-pilavi', 'Pirinç pilavı', 'hamur', '1 porsiyon', 150, 250, 4, 42, 7, 'vgl'],
  ['bulgur-pilavi', 'Bulgur pilavı', 'hamur', '1 porsiyon', 150, 200, 5, 36, 4.5, 'vVl'],
  ['makarna', 'Domates soslu makarna', 'hamur', '1 porsiyon', 220, 330, 10, 58, 6, 'vVl'],
  ['kiymali-makarna', 'Kıymalı makarna', 'hamur', '1 porsiyon', 250, 450, 20, 58, 15, 'l'],
  ['manti', 'Mantı', 'hamur', '1 porsiyon', 250, 520, 22, 58, 22, ''],
  ['su-boregi', 'Su böreği', 'hamur', '1 dilim', 150, 380, 14, 35, 20, 'v'],
  ['sigara-boregi', 'Sigara böreği', 'hamur', '3 adet', 90, 290, 9, 22, 18, 'v'],
  ['gozleme', 'Peynirli gözleme', 'hamur', '1 adet', 200, 450, 16, 55, 18, 'v'],
  ['pogaca', 'Poğaça', 'hamur', '1 adet', 70, 250, 5.5, 28, 13, 'v'],
  ['simit', 'Simit', 'hamur', '1 adet', 110, 320, 10, 55, 7, 'vV'],
  ['acma', 'Açma', 'hamur', '1 adet', 90, 330, 6, 36, 18, 'v'],
  ['beyaz-ekmek', 'Beyaz ekmek', 'hamur', '1 dilim', 30, 80, 2.5, 15, 1, 'vVl'],
  ['tam-bugday-ekmek', 'Tam buğday ekmeği', 'hamur', '1 dilim', 30, 72, 3.5, 12, 1, 'vVl'],
  ['cavdar-ekmek', 'Çavdar ekmeği', 'hamur', '1 dilim', 30, 70, 2.5, 13, 1, 'vVl'],
  ['lavas', 'Lavaş', 'hamur', '1 adet', 60, 170, 5.5, 34, 1, 'vVl'],
  ['kisir', 'Kısır', 'hamur', '1 porsiyon', 150, 220, 5, 35, 7, 'vVl'],
  ['erişte', 'Erişte', 'hamur', '1 porsiyon', 200, 310, 11, 52, 6, 'v'],
  ['pide-ekmek', 'Ramazan pidesi', 'hamur', '1 dilim', 50, 135, 4.5, 26, 1.5, 'vVl'],

  // Sokak lezzeti ve fast food
  ['lahmacun', 'Lahmacun', 'fastfood', '1 adet', 150, 320, 14, 42, 11, 'l'],
  ['kiymali-pide', 'Kıymalı pide', 'fastfood', '1 adet', 300, 750, 34, 85, 30, 'l'],
  ['kasarli-pide', 'Kaşarlı pide', 'fastfood', '1 adet', 280, 800, 32, 82, 38, 'v'],
  ['tavuk-durum', 'Tavuk döner dürüm', 'fastfood', '1 adet', 300, 600, 35, 55, 26, ''],
  ['et-durum', 'Et döner dürüm', 'fastfood', '1 adet', 300, 680, 36, 55, 34, ''],
  ['doner-ekmek', 'Yarım ekmek döner', 'fastfood', '1 adet', 300, 700, 35, 70, 30, ''],
  ['hamburger', 'Hamburger', 'fastfood', '1 adet', 220, 540, 28, 42, 28, ''],
  ['pizza', 'Pizza (karışık)', 'fastfood', '1 dilim', 110, 290, 12, 33, 12, ''],
  ['patates-kizartmasi', 'Patates kızartması', 'fastfood', '1 orta porsiyon', 120, 365, 4, 48, 17, 'vVgl'],
  ['kasarli-tost', 'Kaşarlı tost', 'fastfood', '1 adet', 130, 330, 15, 33, 15, 'v'],
  ['karisik-tost', 'Karışık tost', 'fastfood', '1 adet', 150, 400, 18, 34, 21, ''],
  ['kumpir', 'Kumpir', 'fastfood', '1 adet', 450, 800, 22, 85, 40, 'vg'],
  ['midye-dolma', 'Midye dolma', 'fastfood', '5 adet', 100, 230, 8, 28, 9, 'l'],
  ['kokorec', 'Kokoreç', 'fastfood', 'Yarım ekmek', 250, 620, 28, 45, 36, 'l'],
  ['cig-kofte-durum', 'Çiğ köfte dürüm', 'fastfood', '1 adet', 220, 380, 9, 68, 8, 'vVl'],
  ['islak-hamburger', 'Islak hamburger', 'fastfood', '1 adet', 120, 320, 14, 30, 16, ''],
  ['balik-ekmek', 'Balık ekmek', 'fastfood', '1 adet', 280, 520, 30, 50, 22, 'l'],
  ['tantuni', 'Tantuni dürüm', 'fastfood', '1 adet', 220, 480, 28, 40, 22, 'l'],

  // Salata ve mezeler
  ['coban-salata', 'Çoban salata', 'salata', '1 kase', 200, 110, 2, 8, 8, 'vVgl'],
  ['mevsim-salata', 'Mevsim salata', 'salata', '1 kase', 200, 90, 2, 7, 6, 'vVgl'],
  ['sezar-salata', 'Tavuklu sezar salata', 'salata', '1 kase', 300, 450, 30, 18, 29, ''],
  ['ton-salata', 'Ton balıklı salata', 'salata', '1 kase', 300, 300, 26, 12, 16, 'gl'],
  ['cacik', 'Cacık', 'salata', '1 kase', 200, 110, 7, 8, 5, 'vg'],
  ['haydari', 'Haydari', 'salata', '3 yemek kaşığı', 60, 90, 4, 3, 7, 'vg'],
  ['acili-ezme', 'Acılı ezme', 'salata', '3 yemek kaşığı', 60, 50, 1, 6, 2.5, 'vVgl'],
  ['patlican-salatasi', 'Közlenmiş patlıcan salatası', 'salata', '1 porsiyon', 120, 110, 2, 9, 7.5, 'vVgl'],
  ['piyaz', 'Piyaz', 'salata', '1 porsiyon', 150, 200, 8, 22, 9, 'vVgl'],

  // Meyveler
  ['elma', 'Elma', 'meyve', '1 orta boy', 180, 95, 0.5, 25, 0.3, 'vVgl'],
  ['muz', 'Muz', 'meyve', '1 orta boy', 120, 105, 1.3, 27, 0.4, 'vVgl'],
  ['portakal', 'Portakal', 'meyve', '1 orta boy', 150, 70, 1.4, 18, 0.2, 'vVgl'],
  ['mandalina', 'Mandalina', 'meyve', '1 adet', 90, 48, 0.7, 12, 0.3, 'vVgl'],
  ['uzum', 'Üzüm', 'meyve', '1 kase', 150, 104, 1, 27, 0.2, 'vVgl'],
  ['karpuz', 'Karpuz', 'meyve', '1 dilim', 300, 90, 1.8, 23, 0.5, 'vVgl'],
  ['kavun', 'Kavun', 'meyve', '1 dilim', 250, 85, 2, 20, 0.5, 'vVgl'],
  ['cilek', 'Çilek', 'meyve', '1 kase', 150, 48, 1, 11.5, 0.5, 'vVgl'],
  ['armut', 'Armut', 'meyve', '1 orta boy', 180, 100, 0.6, 27, 0.2, 'vVgl'],
  ['seftali', 'Şeftali', 'meyve', '1 orta boy', 150, 60, 1.4, 14, 0.4, 'vVgl'],
  ['kiraz', 'Kiraz', 'meyve', '1 kase', 140, 88, 1.5, 22, 0.3, 'vVgl'],
  ['nar', 'Nar', 'meyve', 'Yarım adet', 140, 115, 2.3, 26, 1.6, 'vVgl'],
  ['incir', 'Taze incir', 'meyve', '2 adet', 100, 74, 0.8, 19, 0.3, 'vVgl'],
  ['kivi', 'Kivi', 'meyve', '1 adet', 75, 45, 0.8, 11, 0.4, 'vVgl'],
  ['kuru-kayisi', 'Kuru kayısı', 'meyve', '5 adet', 35, 84, 1.2, 22, 0.2, 'vVgl'],
  ['hurma', 'Hurma', 'meyve', '3 adet', 24, 67, 0.6, 18, 0, 'vVgl'],
  ['kuru-incir', 'Kuru incir', 'meyve', '2 adet', 40, 100, 1.3, 26, 0.4, 'vVgl'],

  // Kuruyemiş ve atıştırmalık
  ['ceviz', 'Ceviz', 'kuruyemis', '5 tam (10 yarım)', 25, 165, 3.8, 3.5, 16, 'vVgl'],
  ['findik', 'Fındık', 'kuruyemis', '1 avuç', 30, 190, 4.5, 5, 18, 'vVgl'],
  ['badem', 'Badem', 'kuruyemis', '1 avuç', 30, 175, 6.3, 6.5, 15, 'vVgl'],
  ['leblebi', 'Leblebi', 'kuruyemis', '1 avuç', 30, 110, 6, 18, 1.8, 'vVgl'],
  ['cekirdek', 'Ay çekirdeği (iç)', 'kuruyemis', '1 avuç', 30, 175, 6, 6, 15, 'vVgl'],
  ['antep-fistigi', 'Antep fıstığı', 'kuruyemis', '1 avuç', 30, 170, 6, 8, 13.5, 'vVgl'],
  ['cips', 'Patates cipsi', 'kuruyemis', '1 küçük paket', 40, 215, 2.5, 21, 14, 'vVgl'],
  ['cikolata-sutlu', 'Sütlü çikolata', 'kuruyemis', '3 kare', 25, 135, 2, 15, 7.5, 'vg'],
  ['bitter-cikolata', 'Bitter çikolata (%70)', 'kuruyemis', '3 kare', 25, 150, 2, 11, 10.5, 'vVg'],
  ['biskuvi', 'Bisküvi', 'kuruyemis', '4 adet', 30, 140, 2, 21, 5.5, 'v'],
  ['kraker', 'Kraker', 'kuruyemis', '1 küçük paket', 30, 135, 3, 20, 4.5, 'vV'],
  ['patlamis-misir', 'Patlamış mısır', 'kuruyemis', '1 kase', 25, 95, 3, 19, 1, 'vVgl'],
  ['protein-bar', 'Protein bar', 'kuruyemis', '1 adet', 50, 200, 20, 20, 7, 'v'],

  // Süt ürünleri
  ['yogurt', 'Yoğurt (tam yağlı)', 'sut', '1 kase', 200, 125, 7, 9, 6.5, 'vg'],
  ['yogurt-light', 'Yoğurt (yarım yağlı)', 'sut', '1 kase', 200, 90, 7.5, 9, 3, 'vg'],
  ['suzme-yogurt', 'Süzme yoğurt', 'sut', '1 kase', 150, 140, 13, 6, 7, 'vg'],
  ['ayran', 'Ayran', 'sut', '1 bardak', 200, 75, 3.5, 5, 4, 'vg'],
  ['sut', 'Süt (tam yağlı)', 'sut', '1 bardak', 200, 122, 6.5, 9.5, 6.5, 'vg'],
  ['sut-yarim', 'Süt (yarım yağlı)', 'sut', '1 bardak', 200, 95, 6.5, 9.5, 3.2, 'vg'],
  ['kefir', 'Kefir', 'sut', '1 bardak', 200, 110, 7, 9, 5, 'vg'],
  ['meyveli-yogurt', 'Meyveli yoğurt', 'sut', '1 kutu', 150, 145, 5.5, 21, 4, 'vg'],

  // Tatlılar
  ['baklava', 'Fıstıklı baklava', 'tatli', '1 dilim', 40, 170, 3, 20, 9, 'v'],
  ['kunefe', 'Künefe', 'tatli', '1 porsiyon', 150, 560, 12, 62, 30, 'v'],
  ['sutlac', 'Fırın sütlaç', 'tatli', '1 kase', 200, 260, 7, 45, 6, 'vg'],
  ['kazandibi', 'Kazandibi', 'tatli', '1 porsiyon', 150, 230, 6, 38, 6, 'v'],
  ['revani', 'Revani', 'tatli', '1 dilim', 100, 330, 5, 55, 10, 'v'],
  ['lokum', 'Lokum', 'tatli', '2 adet', 30, 110, 0, 27, 0.2, 'vVgl'],
  ['dondurma', 'Dondurma', 'tatli', '2 top', 100, 200, 3.5, 24, 10, 'vg'],
  ['asure', 'Aşure', 'tatli', '1 kase', 200, 280, 5, 58, 4, 'vVl'],
  ['kek', 'Kek', 'tatli', '1 dilim', 60, 230, 3.5, 32, 10, 'v'],
  ['pasta', 'Yaş pasta', 'tatli', '1 dilim', 120, 400, 5, 48, 21, 'v'],
  ['tiramisu', 'Tiramisu', 'tatli', '1 dilim', 120, 350, 6, 34, 21, 'v'],
  ['helva', 'Tahin helvası', 'tatli', '1 dilim', 50, 270, 6, 27, 16, 'vVgl'],
  ['puding', 'Çikolatalı puding', 'tatli', '1 kase', 150, 190, 5, 30, 5.5, 'vg'],

  // İçecekler
  ['su', 'Su', 'icecek', '1 bardak', 200, 0, 0, 0, 0, 'vVgl'],
  ['cay-sekersiz', 'Çay (şekersiz)', 'icecek', '1 ince belli', 100, 2, 0, 0.3, 0, 'vVgl'],
  ['cay-sekerli', 'Çay (1 şekerli)', 'icecek', '1 ince belli', 100, 22, 0, 5.3, 0, 'vVgl'],
  ['turk-kahvesi', 'Türk kahvesi (sade)', 'icecek', '1 fincan', 70, 7, 0.3, 1, 0.2, 'vVgl'],
  ['turk-kahvesi-orta', 'Türk kahvesi (orta)', 'icecek', '1 fincan', 75, 30, 0.3, 6, 0.2, 'vVgl'],
  ['filtre-kahve', 'Filtre kahve (sade)', 'icecek', '1 kupa', 250, 5, 0.3, 0, 0, 'vVgl'],
  ['latte', 'Latte', 'icecek', '1 orta boy', 350, 190, 10, 15, 10, 'vg'],
  ['cappuccino', 'Cappuccino', 'icecek', '1 orta boy', 300, 130, 7, 10, 7, 'vg'],
  ['kola', 'Kola', 'icecek', '1 kutu (330 ml)', 330, 140, 0, 35, 0, 'vVgl'],
  ['kola-sekersiz', 'Şekersiz kola', 'icecek', '1 kutu (330 ml)', 330, 1, 0, 0, 0, 'vVgl'],
  ['portakal-suyu', 'Portakal suyu', 'icecek', '1 bardak', 200, 90, 1.4, 21, 0.4, 'vVgl'],
  ['meyve-suyu', 'Meyve suyu (paket)', 'icecek', '1 kutu', 200, 100, 0.4, 24, 0, 'vVgl'],
  ['limonata', 'Limonata', 'icecek', '1 bardak', 250, 110, 0.2, 28, 0, 'vVgl'],
  ['salep', 'Salep', 'icecek', '1 kupa', 250, 220, 7, 38, 5, 'vg'],
  ['boza', 'Boza', 'icecek', '1 bardak', 200, 200, 2, 45, 0.5, 'vVl'],
  ['salgam', 'Şalgam suyu', 'icecek', '1 bardak', 200, 20, 0.5, 4, 0, 'vVgl'],
  ['maden-suyu', 'Maden suyu', 'icecek', '1 şişe', 200, 0, 0, 0, 0, 'vVgl'],
  ['bira', 'Bira', 'icecek', '1 şişe (500 ml)', 500, 215, 2.3, 18, 0, 'vVl'],
  ['sarap', 'Şarap', 'icecek', '1 kadeh', 150, 125, 0.1, 4, 0, 'vVgl'],
  ['raki', 'Rakı', 'icecek', '1 tek (50 ml)', 50, 120, 0, 0, 0, 'vVgl'],
  ['smoothie', 'Meyveli smoothie', 'icecek', '1 bardak', 300, 180, 3, 40, 1, 'vg'],
  ['protein-shake', 'Protein shake (sütlü)', 'icecek', '1 bardak', 300, 250, 30, 15, 6, 'vg'],

  // Temel gıdalar (100 g veya ölçü)
  ['haslanmis-patates', 'Haşlanmış patates', 'temel', '1 orta boy', 150, 130, 3, 30, 0.2, 'vVgl'],
  ['firin-patates', 'Fırın patates', 'temel', '1 porsiyon', 150, 190, 3.5, 30, 6.5, 'vVgl'],
  ['haslanmis-pirinc', 'Haşlanmış pirinç (sade)', 'temel', '1 kase', 150, 195, 4, 42, 0.5, 'vVgl'],
  ['kinoa', 'Kinoa (pişmiş)', 'temel', '1 kase', 150, 180, 6.5, 32, 3, 'vVgl'],
  ['haslanmis-sebze', 'Haşlanmış sebze', 'temel', '1 kase', 150, 60, 3, 11, 0.5, 'vVgl'],
  ['zeytinyagi', 'Zeytinyağı', 'temel', '1 yemek kaşığı', 13, 117, 0, 0, 13, 'vVgl'],
  ['seker', 'Şeker', 'temel', '1 tatlı kaşığı', 5, 20, 0, 5, 0, 'vVgl'],
  ['tavuk-gogus-100', 'Tavuk göğsü (çiğ, 100 g)', 'temel', '100 g', 100, 120, 22.5, 0, 2.6, 'gl'],
  ['kiyma-100', 'Dana kıyma (%20, 100 g)', 'temel', '100 g', 100, 250, 17, 0, 20, 'gl'],
  ['yumurta-beyazi', 'Yumurta beyazı', 'temel', '3 adet', 100, 52, 11, 0.7, 0.2, 'vgl'],
];

const parseTags = (s: string): Tag[] => s.split('').filter((c): c is Tag => c === 'v' || c === 'V' || c === 'g' || c === 'l');

export const FOODS: Food[] = ROWS.map(([id, name, category, portion, grams, kcal, protein, carbs, fat, tags]) => ({
  id,
  name,
  category,
  portion,
  grams,
  kcal,
  protein,
  carbs,
  fat,
  tags: parseTags(tags),
}));

export const FOOD_BY_ID: Record<string, Food> = Object.fromEntries(FOODS.map((f) => [f.id, f]));
