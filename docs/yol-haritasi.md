# Yol haritası

İkinci sürümde eklenenler; hepsi yapıldı. "Karar" sütunundakiler kesinleşti. "Varsayım" yazanlar yapım sırasında seçildi, değiştirilebilir. Özelliklerin özeti [README](../README.md) içinde, nelerin denendiği [tasarim.md](tasarim.md#ne-denendi) içindedir.

| Paket | Durum |
|---|---|
| 1. Anlık kilit ve komutlar | Yapıldı |
| Aktivite özeti ve açma sınırı (5. paketten öne alındı) | Yapıldı |
| 2. Konum ve güvenlik | Yapıldı |
| 3. İnternet ve içerik | Yapıldı |
| 4. Süre kazanma | Yapıldı |
| 5a. Yeni kurallar ve telefon ayarları | Yapıldı |
| 5b. Raporlar ve aile düzeni | Yapıldı |

## 1. Anlık kilit ve komutlar

| Özellik | Karar |
|---|---|
| Anlık kilit | Tek dokunuş, yönetici açana kadar kilitler. Basılı tutunca süre seçilir, süre dolunca kendiliğinden açılır. |
| Geliş şekli | İki düğme: "Hemen kilitle" ve "2 dakika sonra kilitle". İkincisinde kişi geri sayım görür. |
| Kilitliyken açık kalanlar | Süre dolunca açık kalanlardan ayrı, kişi başına bir liste. Acil arama her durumda açık. Varsayım: liste arama, SMS ve rehberle başlar. |
| Kilitli kişi ne yapabilir | Kimin, neden ve ne zamana kadar kilitlediğini görür, yöneticiye mesaj yazar. Kilidin açılmasını isteyemez, başkasını yönetemez. |
| Karşılıklı yönetim | Seni kilitleyen kişiyi sen kilitleyemezsin, ilk basan kazanır. |
| Diğer komutlar | Herkesi birden kilitleme, tek uygulamayı veya grubu kapatma, sessizdeki telefonu çaldırma, kilide not ekleme. |
| Bonus süre | Kişi istemeden yönetici süre verebilir. |
| İnternetsiz açma kodu | Yöneticinin telefonda söylediği kısa kod, internetsiz telefonu açar. |
| Süre bitmeden uyarı | Kaç dakika kala uyarılacağını yönetici belirler. |
| Kısa mesaj | Hazır cümleler ve serbest yazı, 7 gün sonra silinir. |

## Aktivite özeti ve açma sınırı

| Özellik | Karar |
|---|---|
| Dönemler | Gün, hafta, ay. Geriye gidilebilir. |
| Göstergeler | Süre, uygulama açma sayısı, kilit açma sayısı, günün saatleri, önceki döneme göre değişim. |
| Dikkat çekenler | En sık açılan, en çok artan ve gece kullanımı öne çıkar. |
| Özetten kural koyma | Uygulama ayrıntısından doğrudan süre veya açma sınırı konur. |
| Açma sınırı | Dolunca kilitlenir, sebep yazılarak ek açma istenebilir. |
| Şeffaflık | Denetlenen kişi yöneticinin gördüğü özetin aynısını görür (varsayım). |

## 2. Konum ve güvenlik

| Özellik | Karar |
|---|---|
| Konum | Son konum ve günlük rota. Rota 7 gün saklanır. Denetlenen kişi konumu kapatamaz. |
| Yer bildirimi | Belirlenen yerlere giriş ve çıkışta yöneticiye haber. |
| Yere göre kural | Alan haritada serbest şekil veya daire olarak çizilir. Okulun Wi-Fi'ına bağlanmak gerekmez, telefonun ağı görmesi yeter. Wi-Fi yalnızca aile sürümündedir. |
| Yerde ne olabilir | Uygulama veya grup kapanır, telefon kilitlenir, kamera kapanır, kurallar gevşer. |
| Acil durum düğmesi | Yalnızca yönetici açarsa görünür. Yöneticide yüksek ses (yönetici kapatabilir), 15 dakika canlı konum, internet yoksa konumlu SMS. Anlık kilidi açmaz. |
| Pil ve SIM uyarısı | Pil bitmek üzereyken, SIM değişince veya telefon kapanınca. |
| Yetişkinde | Eşleşirken neyin görüleceğini okur ve bir kez kabul eder. Daha önce eşleşmiş telefonda konum ancak yeni bir kabulle başlar (varsayım). |

Google haritası kart bağlı bir hesap istediği için harita OpenStreetMap'tir.

## 3. İnternet ve içerik

| Özellik | Karar |
|---|---|
| İnterneti durdurma | Arama ve SMS çalışır. İnternetsiz kalmayacak uygulamaları yönetici seçer. |
| Yetişkin siteleri | Aile filtreli DNS ile bütün uygulamalarda engellenir. |
| Güvenli arama | Google güvenli arama ve YouTube kısıtlı mod. |
| Site listesi | Kişiye göre: yalnızca izin verilenler veya engellenenler dışında her şey. |
| Uygulama ve sitesi | Süre sınırında uygulama başına "sitesi de kapansın" anahtarı, başlangıçta kapalı. |
| Diğer tarayıcılar | Site listesi açıkken Chrome dışındakiler kilitlenir, yönetici açabilir. |
| VPN | Kişiye göre açık veya kapalı. |

Site kuralları ve güvenli arama yalnızca Chrome'da geçerlidir; YouTube **uygulamasının** kısıtlı modunu dışarıdan açmanın yolu yoktur. Ayrıntı: [tasarim.md](tasarim.md#i̇nternet-ve-siteler).

## 4. Süre kazanma

| Özellik | Karar |
|---|---|
| Görevler | Kişi fotoğraf ekler, yönetici bakıp onaylar. |
| Kendiliğinden | Matematik soruları, İngilizce kelime, yöneticinin kendi soruları, adım sayısı. |
| Nerede kullanılır | Her görevde yönetici belirler: telefonun tamamı, bir grup veya bir uygulama. |
| Sınır | Günlük tavan. Kullanılmayan süre ertesi gün silinir. |

Cloud Storage kartlı plan istediği için fotoğraflar küçültülüp Firestore'da tutulur ve karar verilince silinir (varsayım).

## 5. Kurallar, raporlar ve aile düzeni

| Özellik | Karar |
|---|---|
| Zorunlu mola | Aralıksız kullanımdan sonra. Arama, harita ve banka sayılmaz. Molayı ek süre açmaz (varsayım). |
| Uygulamaya özel saat | Tek uygulama için saat aralığı. Dışında yalnızca o uygulamaya yöneticinin verdiği süre açar (varsayım). |
| Otomatik kategori | Yeni uygulama doğru gruba kendiliğinden düşer. |
| Deneme onayı | Birkaç günlük onay, süre bitince yeniden sorulur. |
| Simgeyi gizleme | Kapatılan uygulama ana ekrandan kaybolur. |
| Yükleme ve kamera | Yüklemeyi tümden kapatma, silmeyi ayrıca kapatma, kamerayı sürekli veya belirli saatlerde kapatma. |
| Gece siyah-beyaz ekran | Yatma saatine yakın. |
| Bildirim sessizliği | Saat kilidi sürerken açık kalan uygulamaların bildirimleri susar, aramalar çalar. |
| Tatil modu, hazır şablonlar | Kurallar silinmeden gevşer; "12 yaş altı", "ergen", "sınav haftası" gibi başlangıçlar. |
| Raporlar | Her hafta iki tarafa giden özet bildirimi, iki tarafın da gördüğü değişiklik geçmişi. |
| Tek kişi, birden çok cihaz | Süre cihazlar arasında ortak sayılır. |
| Geçici vekil yönetici | Yetkiler verilirken seçilir, süre bitince kalkar. |

## İstenmeyenler

Artan süreyi biriktirme, uygulama açılmadan bekletme, kişinin kendi odak modu, ana ekran kilit düğmesi, hedef ve seri, tanınmayan arama engeli, onaylı kişi listesi, herkesin birlikte kilitlendiği aile saati, internet paylaşımını kapatma, uzaktan ekran kilidi sıfırlama, yeni hesap eklemeyi kapatma.
