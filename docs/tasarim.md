# Tasarım

Bu belge neyin neden böyle yapıldığını anlatır. Kurulum için [README](../README.md) yeterlidir.

## Kararlar

### Kapsam

- Yalnızca aile içinde. Denetlenen ve yönetici telefonlar Android 15 veya üstü. iPhone ve web paneli yok, root yok.
- Kuralları denetlenen kişinin kendisi değil, başka biri kendi telefonundan yönetir. Karşılıklı yönetim mümkündür.
- Hedef: standart bir kullanıcı aşamasın. ADB ile aşılabilmesi sorun değildir, bir ADB çıkışı **bilerek** vardır ve yöneticiye bildirilir.

### Kurallar

| Kural | Davranış |
|---|---|
| Uygulama süresi, grup süresi, toplam süre | Haftanın her günü ayrı. Dolunca tam kilit. |
| Saat kilidi | Tüm telefona veya seçilen gruplara. Ertesi güne sarkabilir ve başladığı güne aittir. |
| Sıfırlanma saati | Yönetici belirler. Sıfırlama 04.00 ise cumartesi 01.30, cuma gününe sayılır. |
| Yeni uygulama | Yönetici onaylayana kadar kilitli. |
| Her zaman açık | Arama, SMS, rehber, saat (alarm çalabilsin), ayarlar, klavye. Harita ve banka da varsayılan olarak açıktır, yönetici çıkarabilir. WhatsApp varsayılan olarak açık değildir. |
| Anlık kilit | Yönetici açana veya seçtiği süre dolana kadar. Hiçbir ek süre açmaz. Açık kalacakların listesi ayrıdır. |
| Açma sınırı | Uygulama başına günlük açma sayısı, her gün ayrı. Son açılış çıkana kadar sürer. 30 saniye içinde geri dönmek yeni açma sayılmaz, 2 saniyeden kısa süren açma da sayılmaz. |
| Uygulamaya özel saat | Uygulama yalnızca seçilen saatlerde açılır. Dışında ancak yöneticinin o uygulamaya verdiği süre açar. |
| Zorunlu mola | Aralıksız kullanım dolunca her zaman açık olanlar dışında her şey kısa süre kapanır. Mola kadar süren bir ara, molanın yerine geçer. Ek süre molayı açmaz. |
| Tatil | Seçilen günlerde süre ve saat kuralları durur ya da süreler uzar. Gece kilidi başladığı günün kuralına uyar. Anlık kilit, kapalı uygulamalar, yer kuralları ve yeni uygulama onayı tatilde de geçerlidir. |
| Yer | Haritada çizilen alan veya görünen Wi-Fi ağı. Oradayken uygulama ve grup kapanır, telefon kilitlenir, kamera kapanır ya da süreler gevşer. |
| Tarayıcı | Kilitli uygulamanın sitesi tarayıcıdan açılabilir. Bunu yalnızca toplam süre ve saat kilidi durdurur. |

### Ek süre

- Kişi süreyi ve sebebini yazar, ne kadar verileceğine yönetici karar verir.
- Ek süre verildiği düzeyi ve ondan geniş olanları aşar. Uygulamaya verilen süre o uygulamanın, grubunun ve telefonun sınırını; gruba verilen süre grubun ve telefonun sınırını; telefona verilen süre yalnızca toplam sınırı aşar.
- Erken verilen süre, asıl sınır dolana kadar harcanmaz.
- Saat kilidi içinde verilen süre saat olarak işler, sabaha saklanamaz.
- Cevap gelmezse günde bir kez 5 dakika açılır. Saat kilidini aşmaz.
- Açma hakkı bitince ek açma istenir. Uygulamaya verilen ek süre açma sınırını da aşar.

### Süre kazanma

- Fotoğraflı görevi yönetici onaylar. Matematik, İngilizce kelime, yöneticinin kendi soruları ve adımlar kendiliğinden sayılır.
- Bir soru turu 10 sorudur, en az 8 doğru gerekir. Görev günde bir kez yapılır. Yöneticinin soruları, listedeki her soru bir kez sorulacak kadar; matematik ve kelime tavan dolana kadar çözülebilir.
- Kazanılan süre ek süre gibi çalışır ve nerede kullanılacağını yönetici seçer. Saat ve yer kilidini, anlık kilidi açmaz.
- Günlük tavanı aşan kısım eklenmez, kullanılmayan süre ertesi güne kalmaz. Görevin süresi, yöneticinin **onayladığı** güne yazılır.

### Yoruma açık bırakılmış, seçilen değerler

Bunlar varsayımdır, değiştirilebilir.

| Konu | Değer | Nerede değişir |
|---|---|---|
| Paket adı | `io.github.mrcan321.dijitalsaglik` | `app/build.gradle.kts`. İlk kurulumdan sonra değişirse baştan kurmak gerekir. |
| Cevapsız sayılma süresi | 20 dakika | Yönetici, kurallar ekranı |
| "Haber alınamıyor" uyarısı | 12 saat | Yönetici, Yönettiklerim ekranı |
| Arama, SMS, harita ve banka | Toplam süreye sayılmaz | `RuleEngine.kt` |
| Kilit açık listesinin başlangıcı | Arama, SMS, rehber | Yönetici, kurallar ekranı |
| Yeni açma sayılması için geçmesi gereken süre | 30 saniye | `Openings.kt` |
| Açma sayılması için ekranda kalınacak en kısa süre | 2 saniye | `Openings.kt` |
| Özette "dikkat çeken" sayılma | Günde 15 açma, %30 artış ve 15 dk, gece 15 dk | `Activity.kt` |
| Açma kodunun geçerliliği | En az 5 dakika, bir kez. 5 yanlıştan sonra 5 dakika bekleme | `OfflineCode.kt`, `Supervisor.kt` |
| 5 dakikanın saat ve yer kilidinde açılmaması | Evet | `AutoGrant.kt` |
| Yerden ayrılmış sayılma | Alanın 60 metre dışı; Wi-Fi 6 dakika görülmezse | `Places.kt` |
| Konumun yenilenmesi | 3 dakikada bir, acil durumda 10 saniyede bir. Duran telefon aynı yeri 15 dakikada bir gönderir | `Whereabouts.kt`, `Traffic.kt` |
| Kullanım özetinin gönderilmesi | Kullanılırken 5 dakikada bir; değişmediyse yalnızca "buradayım" bilgisi, 15 dakikada bir | `Traffic.kt` |
| Play sürümünde elle ayarlanmış saatin yeniden kabulü | Eski haline dönünce hemen, yoksa internet varken 1 dakika sonra | `ClockWatch.kt` |
| Yetişkin filtresinin sunucusu | `family.cloudflare-dns.com` | `Protection.kt` |
| YouTube sitesinde kısıtlı mod | En sıkı seviye | `Protection.kt` |
| İnternet durunca bağlı kalanlar | Başlangıçta yok, yönetici ekler | Yönetici, kurallar ekranı |
| Günde kazanılabilecek en çok süre | 45 dakika | Yönetici, kurallar ekranı |
| Soru turunu geçme | 10 soruda 8 doğru | `core/Quiz.kt` |
| Zorunlu molanın başlangıç değeri | 45 dakika kullanınca 5 dakika | Yönetici, kurallar ekranı |
| Şablonların içeriği | Bkz. dosya | `core/Templates.kt` |
| Görev fotoğrafı | En uzun kenarı 1280 piksel, en çok 700 KB | `EarnScreens.kt` |
| Pil uyarısı | %10 | `core/Safety.kt` |
| Acil durum SMS'i | Çağrı sunucuya 15 saniyede ulaşmazsa veya 2 dakikada görülmezse | `core/Safety.kt` |

## Nasıl çalışır

### Neden Device Owner

Erişilebilirlik servisi, ekran üstü pencere veya sıradan cihaz yöneticisi kullanan uygulamalar izin kapatılarak, güvenli modla veya kaldırılarak aşılabilir. Device Owner yetkisinde bunları sistem engeller.

| İhtiyaç | Android API |
|---|---|
| Süre ölçümü | `UsageStatsManager` olayları. Android bir olayı geç yazabilir; son 30 saniye her okumada yeniden karşılaştırılır |
| Kilitleme | `setPackagesSuspended()` |
| Kaldırma, zorla durdurma, veri silme engeli | `setUninstallBlocked()`, `setUserControlDisabledPackages()` |
| Güvenli mod, sıfırlama, saat değiştirme | `DISALLOW_SAFE_BOOT`, `DISALLOW_FACTORY_RESET`, `DISALLOW_CONFIG_DATE_TIME` |
| Konumu açık tutma, kamerayı kapatma | `setLocationEnabled()`, `DISALLOW_CONFIG_LOCATION`, `setCameraDisabled()` |
| İnterneti durdurma, VPN engeli | `setAlwaysOnVpnPackage()` ile boş bir `VpnService`, `DISALLOW_CONFIG_VPN` |
| Yetişkin filtresi | `setGlobalPrivateDnsModeSpecifiedHost()`, `DISALLOW_CONFIG_PRIVATE_DNS` |
| Chrome kuralları | `setApplicationRestrictions()` |
| Simge gizleme, yüklemeyi ve silmeyi kapatma | `setApplicationHidden()`, `DISALLOW_INSTALL_APPS`, `DISALLOW_UNINSTALL_APPS` |
| Bildirim sessizliği, renksiz ekran | `AutomaticZenRule`, `ZenDeviceEffects` |
| Kuralların geçmediği ikinci bir alan açma | `DISALLOW_ADD_USER`, `DISALLOW_ADD_PRIVATE_PROFILE`, `no_add_clone_profile` |

**Toplam süre dolunca kiosk modu kullanılmaz.** İlk tasarımda Lock Task (kiosk) düşünülmüştü. Bunun yerine açık kalması gerekenler dışındaki her uygulama askıya alınır ve bir bilgi ekranı gösterilir. Sonuç aynıdır, ama kiosk modunda uygulama çökerse telefon tek ekranda takılır, gelen arama ve acil arama ekranlarının üreticiye göre değişen paketlerini tek tek izin listesine koymak gerekirdi.

**Bilerek kullanılmayanlar:** `DISALLOW_DEBUGGING_FEATURES` (ADB kapanırdı), `setFactoryResetProtectionPolicy()`, erişilebilirlik servisi, ekran üstü pencere.

### Süre hesabı

`core/` modülü Android'den bağımsızdır ve durum tutmaz: kullanım olayları, kurallar ve saat girer, "hangi uygulama kapalı olmalı" kararı çıkar. Ekran açıkken en geç 10 saniyede bir hesaplanır; bir sınırın dolmasına daha az kaldıysa tam o anda.

Günün kullanımı telefonda ayrıca saklanır. Android, kaldırılan bir uygulamanın geçmişini en geç 20 dakika içinde siler; yalnızca sistem kaydına bakılsaydı süresi dolan uygulamayı silip yeniden yüklemek süreyi geri verirdi. `LostUsage.kt` eksileni geri koyar.

Kullanım erişimi kapatılırsa süre ölçülemez. Bu durumda yalnızca her zaman açık olanlar çalışır ve yöneticiye haber gider; erişim açılınca her şey normale döner.

### Aktivite özeti

Telefon her gün için bir rapor gönderir: uygulama başına süre, açma sayısı ve saat dağılımı, bir de kilit açma sayısı. Özet yöneticinin telefonunda hesaplanır (`Activity.kt`).

- Hafta son 7, ay son 30 gündür. Bugün henüz bitmediği için ortalamaya ve karşılaştırmaya girmez; girseydi her sabah "kullanım azaldı" görünürdü.
- Karşılaştırma ancak önceki dönemin en az yarısında veri varsa gösterilir.
- Eşleşmeden önceki günler gönderilmez. Android o kayıtları birkaç gün tutar, ama kişi henüz kabul etmemişken toplanmış veridir.

Haftalık özet bildirimi pazar 19.00'dan sonraki ilk denetimde gider (telefonlar yaklaşık 15 dakikada bir denetler). Telefon o akşam kapalıysa çarşambaya kadar gönderilir, sonra atlanır. Metni her telefon kendisi hesaplar; sunucuda çalışan bir şey yoktur.

### Birden çok cihaz

Yönetici, aynı kişinin cihazlarını birbirine bağlar (en çok altı cihaz). Her cihaz kendi kullanımını yazar, diğerlerininkini okur ve sınırları toplam üzerinden uygular.

- Bağlı ve ekranı açık cihaz kullanımını dakikada bir gönderir. İnternet yoksa diğer cihazın son bilinen süresi sayılır.
- Kurallar, kilit, uygulama kapatma ve interneti durdurma bütün cihazlara tek işlemde yazılır; biri yazılamazsa hiçbiri yazılmaz.
- Açma sayısı, mola, ek süre ve cevapsız istekte açılan 5 dakika her cihazda ayrı sayılır. Kazanılan sürenin günlük tavanı ortaktır.
- Bağlanan cihaz ilk cihazın kurallarını alır. Eski kuralları değişiklik geçmişinde kalır.

### Geçici vekil

Yönetici yetkileri ve bitişi seçip bir kod üretir; vekil kodu kendi telefonunda girer. Yetkiler: isteklere cevap, anlık komutlar, kurallar, özetler, konum.

- Yetkiyi ve süreyi Firestore kuralları denetler. Süre bitince sunucu isteği reddeder, vekilin telefonunun buna uyması beklenmez.
- Vekil mesajları, uyarıları ve açma kodunu görmez, denetimi bitiremez, başkasını vekil yapamaz.
- Kuralları her vekil okuyabilir, çünkü istekler ve komutlar onlara göre gösterilir. Yönetici haritada yer tanımladıysa kuralların içinde o yerlerin koordinatları da vardır; kişinin konumu ve rotası ayrıca yetki ister.
- Denetlenen kişi vekilin adını, yetkilerini ve bitişini ana ekranında görür.

### Değişiklik geçmişi

Kural değişikliği, kilit, uygulama kapatma, internet, ek süre, istek kararı, vekillik ve cihaz bağlama kaydedilir. Kayıt, değişikliğin kendisiyle aynı işlemde yazılır; yalnızca vekilin katılması ayrı yazılır. Kimse düzenleyemez, 30 gün sonra silinir. Kural kayıtları eski kuralları da tutar; geri dönerken sonradan verilmiş uygulama onayları korunur.

### Anlık komutlar

Kilit, uygulama kapatma ve çaldırma kurallardan ayrı bir belgededir (`state/control`). Telefon aldığı komutu geri bildirir; yönetici "gönderildi" ile "kilitlendi"yi ayırt eder. Komutlar kuyruğa girmez: yöneticinin interneti yoksa hata görür, saatler sonra kendiliğinden kilitleme olmaz.

İki kişi birbirini kilitlerse kimse açamazdı. Bu yüzden telefonu kilitli veya geri sayımda olan kişi başkasını kilitleyemez; bunu telefon değil Firestore kuralları denetler.

Açma kodu iki telefonun bildiği bir anahtardan ve saatten üretilir (HMAC-SHA256). Kod ne yapacağını da taşır: "30 dakika ver" kodu kilidi açmaz.

### Konum

Konumu Android'in kendi `LocationManager` hizmeti verir; Device Owner yetkisi izni otomatik verir ve konumun kapatılmasını engeller. Yönetici konumu açmadıkça izin alınmaz, hiçbir şey dinlenmez.

- **Onay.** Kişi eşleşirken konumun görülebileceğini okur ve kabul eder. Daha eski bir metni kabul etmiş telefonda konum ancak yeni bir onayla başlar; yönetici açsa bile o ana kadar toplanmaz.
- **Saklama.** Son konum ve gün gün rota ayrı belgelerdedir. Yedi günden eskiler silinir. Yönetici konumu kapatınca, denetim bitince veya ADB çıkışında telefondaki ve sunucudaki bütün konumlar silinir. Sonraki yönetici önceki dönemi göremez.
- **Wi-Fi.** Yalnızca aile sürümünde. Ağı görmek yeter. Ama ağ adı taklit edilebilir ve kişi Wi-Fi taramasını kapatabilir; önemli yerlerde alan da çizilmelidir.
- **Sahte konum** uygulamalarının verdiği konum yok sayılır. Konum alınamazsa son bilinen yer geçerli kalır.
- **Harita.** Google Haritalar kart bağlı hesap istediği için OpenStreetMap kullanılır. Karolar OpenStreetMap sunucusundan gelir: bakılan bölge o sunucuya görünür, kişinin adı veya işaretlenen nokta gönderilmez. Sunucu `-PkaroAdresi=...` ile değiştirilebilir. Karolar en az 7 gün telefonda saklanır, toplu indirme yapılmaz ([kullanım koşulları](https://operations.osmfoundation.org/policies/tiles/)).

### İnternet ve siteler

- **İnterneti durdurma.** Uygulama, hiçbir yere bağlanmayan bir VPN tüneli kurar ve bağlantısı kesilecek uygulamaları içine alır; sistem, arama, SMS ve bu uygulama dışında kalır. Android bunu VPN olarak gösterir. Kilitleme (lockdown) seçeneği bilerek kapalıdır: uygulama bozulursa telefon internetsiz kalmaz. Android aynı anda tek VPN'e izin verdiği için kişinin kendi VPN'i o sırada kapanır.
- **Yetişkin filtresi.** Android'in Özel DNS ayarı Cloudflare'ın aile DNS'ine çevrilir ve değiştirilmesi engellenir. Bütün uygulamalarda geçerlidir. Açılan sitelerin adları Cloudflare'a sorulur. Bu DNS'in kullandığı 853 numaralı bağlantı noktasını kapatan ağlarda internet açılmaz; yönetici filtreyi kapatana kadar o ağ kullanılamaz. Telefon sunucuya hiç ulaşamadıysa filtre açılmaz, yönetici "henüz çalışmıyor" notunu görür.
- **Site listesi ve güvenli arama.** Chrome'un kurumsal kurallarıyla yapılır (`URLBlocklist`, `URLAllowlist`, `ForceGoogleSafeSearch`, `ForceYouTubeRestrict`). Bu yüzden liste açıkken diğer tarayıcılar kilitlenir. Uygulamaların kendi içinde açtığı sayfalar kapsam dışıdır.
- **Uygulama ve sitesi.** "Sitesi de kapansın" seçilen uygulama kapanınca bilinen siteleri (`KnownSites`) Chrome'da kapanır. Süresi dolan uygulamayı kaldırmak siteyi açmaz.

### Telefon ayarları

- **Bildirim sessizliği ve renksiz ekran** Android'in "Rahatsız Etme" kurallarıyla yapılır. Android bu erişimi Device Owner'a kendiliğinden vermez; `telefon.sh` kurulumda ADB ile verir. Kişi erişimi ayarlardan kapatabilir. O zaman telefonunda bir kart çıkar, yönetici de "çalışmıyor" notunu görür. Sessizlikte aramalar, alarmlar ve müzik duyulur; renksiz ekran hiçbir bildirimi susturmaz. Google'ın Dijital Denge'si de aynı renk ayarını kullanır ve bizimkini kural açık görünürken bozabilir; bu yüzden ayar, ekran her kapandığında ve telefon açıldıktan iki dakika sonra yeniden uygulanır.
- **Uygulama türü** (oyun, sosyal, video) önce bilinen paketlerden, sonra uygulamanın kendi bildirdiği türden okunur. WhatsApp gibi mesajlaşma uygulamaları sosyal medya sayılmaz. Yanlış gruba düşen uygulama gruptan çıkarılabilir.
- **Simge gizleme.** Android gizli uygulamanın kilidini değiştirmeye izin vermez. Bu yüzden uygulama önce kilitlenir sonra gizlenir, geri getirirken sıra tersine döner. İki ADB çıkışı da gizli uygulamaları geri getirir.
- **Yüklemeyi kapatmak** `adb install` komutunu da durdurur. `telefon.sh guncelle` önce yalnızca ADB'nin çağırabildiği `AllowUpdateReceiver` ile kapıyı aralar; yeni sürüm açılınca kısıtlama geri gelir.

### Görev fotoğrafları ve adımlar

- **Kamera.** Fotoğraf uygulamanın içinde çekilir, galeriden seçilemez; eski fotoğraf gönderilemesin diye. Kamera izni kişiden o ekranda istenir. Kamera kuralla kapatılmışken görev gönderilemez.
- **Fotoğrafın yeri.** Cloud Storage kart bağlı hesap istediği için fotoğraf küçültülüp Firestore'a yazılır. Yalnızca o anki yönetici görür; karar verince, kişi görevi geri çekince veya telefon başka bir yöneticiyle eşleşince silinir.
- **Adımlar** telefonun kendi adım sayacından okunur, sağlık uygulamalarına bağlanılmaz. Sayaç telefonu sallayarak kandırılabilir; günlük tavan bunun etkisini sınırlar. Bazı telefonlarda sayaç yoktur, o zaman ekranda yazar.

### Acil durum

Düğmeyi yönetici açar. Basan kişi yöneticinin haber alacağını ve 15 dakika izleneceğini o anda okur, bu yüzden konum kuralı kapalıyken de yalnızca o 15 dakika için konum alınır. Yöneticide sesli uyarı sessiz modda da çalar. Anlık kilidi açmaz: kilitli telefonda da acil arama ve arama uygulaması açıktır.

Düğme 112'nin yerine geçmez. Yöneticinin telefonu kapalı veya internetsiz olabilir; ekran bunu "henüz görmedi" diye gösterir. Telefon çağrı bitince kaydı kendisi siler. Silemeden kapanır veya internetsiz kalırsa uyarı, yönetici "Gördüm" diyene kadar ekranında kalır.

### Firebase

Ücretsiz Spark planı yeterlidir, Cloud Functions kullanılmaz. Her telefon anonim giriş yapar.

```
pairings/{kod}                eşleşme kodu, 10 dakika geçerli
invites/{kod}                 geçici vekil kodu, 10 dakika geçerli
devices/{uid}                 ad, yönetici, vekiller, bağlı cihazlar, koruma durumu, son görülme
devices/{uid}/state/policy    kurallar. Yönetici ve kural yetkisi olan vekil yazar.
devices/{uid}/state/control   anlık kilit, uygulama kapatma, çaldırma, internet. Yönetici ve komut yetkisi olan vekil yazar.
devices/{uid}/state/secret    açma kodunun anahtarı
devices/{uid}/state/apps      yüklü uygulamalar
devices/{uid}/state/location  son konum, pil, görünen Wi-Fi ağları
devices/{uid}/routes/{gün}    rota, 7 gün sonra silinir
devices/{uid}/usage/{gün}     süreler, açma sayıları, saat dağılımı
devices/{uid}/requests/{id}   ek süre ve ek açma isteği, kural önerisi, yeni uygulama onayı, görev
devices/{uid}/photos/{istek}   görev fotoğrafı, karar verilince silinir
devices/{uid}/bonuses/{id}    istenmeden verilen süre
devices/{uid}/messages/{id}   kısa mesajlar, 7 gün sonra silinir
devices/{uid}/changes/{id}    değişiklik geçmişi, 30 gün sonra silinir
devices/{uid}/events/{id}     ADB çıkışı gibi olaylar. Değiştirilemez, silinemez.
```

Kimin neyi yazabildiği `firebase/firestore.rules` içindedir ve testlidir. Uygulamayı kurcalayan biri bile kendi kurallarını yazamaz, kendine süre veremez, yöneticisini değiştiremez.

- **Denetlenen telefon** veritabanını sürekli dinler, onaylar saniyeler içinde ulaşır. İnternet yokken kayıtlı son kurallar geçerli kalır.
- **Yönetici telefonu** kalıcı bildirimle dinler. Bu kapatılırsa yaklaşık 15 dakikada bir bakar.
- **Yönetici telefonu kaybolursa** kimliği de kaybolur. Denetlenen telefonda ADB çıkışı yapılıp yeniden eşleştirilmelidir.

### Sunucu trafiği

Firebase'in ücretsiz planı bir projedeki bütün telefonlara birlikte [günde 20.000 yazma ve 50.000 okuma](https://firebase.google.com/docs/firestore/pricing) verir. Bu yüzden değişmeyen bilgi seyrek gönderilir (`Traffic.kt`). `TrafficTest` bir telefonun gününü hesaplar: ekran 5 saat açıkken yaklaşık 200, konum da açıkken 450, iki cihazı bağlı kişide 700 yazma. Yazma sınırı böylece konumu açık yaklaşık 40 telefona yeter. Okuma, yöneticinin ekranlara ne kadar baktığına bağlıdır; gerçek kullanımda Firebase konsolunun **Firestore > Usage** sayfasından izlenmelidir. Kota dolarsa telefonlar kayıtlı son kurallarla çalışmayı sürdürür, haberler kota yenilenince gider.

### ADB çıkış kapısı

| | Normal çıkış | Acil çıkış |
|---|---|---|
| Komut | `telefon.sh cikis` | `telefon.sh acil-cikis` |
| Ne zaman | Her zaman ilk seçenek | Uygulama açılırken çöküyorsa |
| Nasıl | `ReleaseReceiver`: yöneticiye haber ver (internet varsa en çok 4 sn bekle), kilitleri aç, kısıtlamaları temizle, Device Owner yetkisini bırak | `RescueReceiver`: ayrı süreçte aynı temizlik. Cevap vermezse `dpm remove-active-admin` |
| Yöneticiye haber | Çıkıştan önce gider. İnternet yoksa sonra. | Uygulama çalışıyorsa hemen, çalışmıyorsa "haber alınamıyor" uyarısıyla |

İki alıcıyı da yalnızca ADB çağırabilir: `android.permission.DUMP` izniyle korunurlar ve sıradan uygulamalar bu izni alamaz.

**Neden ayrı bir kurtarma süreci var?** İlk tasarımda acil çıkış yalnızca `dpm remove-active-admin` idi. Android 15'te denenince yetkinin ve kısıtlamaların kalktığı, ama **kilitli uygulamaların kilitli kaldığı** görüldü. Yetki gittikten sonra `pm unsuspend`, devre dışı bırakıp açma ve kaldırıp geri yükleme de işe yaramadı. Bu yüzden kilitler yetki bırakılmadan önce açılmalıdır. `RescueReceiver` bunu kayıt dosyası, Firebase ve arayüz bozuk olsa bile yapar; açılışta çöken bir sürümle denendi.

`dpm remove-active-admin` yalnızca `android:testOnly="true"` olan uygulamada çalışır. Bu yüzden `denetlenen` APK'sı dosyaya dokunarak kurulamaz, `adb install -t` ister.

## Ne denendi

Her gönderimde GitHub Actions'da çalışan birim testleri: kural motoru (`core`), telefonda saklanan durum, yetkiler ve komutların okunması (`app`), adımla süre kazanma (`app`, taklit sayaçla), Firestore güvenlik kuralları (`firebase`). Kurallara eklenen her alanın değişiklik geçmişinde anlatıldığı da sınanır. `araclar/firebase.sh` gerçek Firebase aracıyla, Google'ın yerine geçen yerel bir sunucuya karşı çalıştırılır (gerçek hesapla da bir kez kuruldu).

**Her gönderimde, kendiliğinden** (`firebase/telefon/`): GitHub Actions içinde Telefon, Mesajlar, Haritalar, Ayarlar ve Chrome bulunan bir Android 15 emülatörü açar, uygulamayı `telefon.sh` ile kurar, yönetici telefonunun yerine geçer ve şunları sınar:

- Eşleşme; anlık kilidin Android yeniden başlayınca sürmesi
- Toplam süre dolunca ve anlık kilitte: arama yapma, gelen aramayı açma, SMS alma ve gönderme. Kapalı uygulamanın açılmaması
- Uygulamanın kaldırılamaması: kaldırma isteği reddedilir, Ayarlar'daki "Kaldır" ve "Durmaya zorla" düğmeleri kapalıdır
- Gerçek Chrome'da engellenen site, izin listesi ve Google güvenli arama
- Yetişkin filtresinin Cloudflare'e bağlanması, deneme sitesinin açılmaması, kişinin DNS ayarını değiştirememesi
- Renksiz ekran saatinde Android'in ekrana gri renk ayarı vermesi, başka bir uygulama renkleri geri açarsa yeniden uygulanması ve saat bitince geri alınması
- Sessiz saat kilidinde Android'in "Rahatsız Etme" durumuna geçmesi, saat bitince çıkması
- Kilitliyken normal ve acil ADB çıkışı, yöneticiye giden haber, sonrasında uygulamanın kaldırılabilmesi

Aynı işin ikinci bölümü Play sürümünü Android 12 ve 16'da sınar (`play.test.js`): rol seçimi, izin adımları ve eşleşme; toplam süre, uygulama süresi, grup sınırı, uygulamaya özel saat, saat kilidi, açma hakkı, zorunlu mola, anlık kilit ve şimdilik kapatma; süre bitmeden uyarı, ek süre ve bonus süre; yeni uygulama onayı; yer kuralı; soru çözerek ve fotoğraflı görevle süre kazanma; iki kez reddedilen izin; telefonu çaldırma ve acil çağrı; mesajlaşma ve güvenlik hatırlatması; ayar kilidi ve internetsiz açma kodu; izin, saat, konum ve misafir kullanıcı kaçışları; renksiz ekran ve bildirim sessizliği; denetimi bitirme ve kayıtları silme.

**Elle**, Android 15 emülatöründe, yerel Firebase emülatörüyle:

- Eşleşme, kuralların iletilmesi, karşılıklı kullanım (aynı telefon hem denetlenen hem yönetici)
- Uygulama, grup ve toplam süre sınırı, tüm telefona saat kilidi, süre dolunca kilit ekranı
- Ek süre isteği, cevap gelmeyince açılan 5 dakika, yöneticinin istenenden az süre vermesi
- Yeni yüklenen uygulamanın kilitlenmesi ve onayla açılması
- Süreyi sıfırlama girişimleri: uygulamayı silip yeniden yükleme, kullanım erişimini kapatma, yeniden başlatma
- Normal çıkış (internetli ve internetsiz), acil çıkış (açılışta çöken sürümle ve takılı uygulamayla), yöneticinin denetimi bitirmesi
- Anlık kilit: hemen, geri sayımla ve süreli; not, kilit ekranı, süre dolunca kendiliğinden açılma
- Anlık kilit sürerken internet kesip uygulamayı öldürme, internetsiz açma kodu, yanlış kod
- Anlık kilit sürerken normal ve acil çıkış; yeniden eşleşince eski kilidin geri gelmemesi
- Tek uygulamayı kapatma, bonus süre, telefonu çaldırma, kısa mesaj
- Açma sınırı: son açılış uyarısı, hak bitince kilit, ek açma isteği ve verilmesi
- Aktivite özeti: hafta ve ay (40 günlük örnek raporla), uygulama ayrıntısından sınır koyma
- Konum: onay verilmeden toplanmaması, "Şimdi sor", rota, haritada daire ve serbest şekil çizme
- Yer kuralları: alana girince ve Wi-Fi görülünce grup, telefon ve kamera kilidi; giriş ve çıkış haberi
- Acil durum: yöneticide alarm ve "Sustur", canlı konum, 2 dakika görülmeyince SMS, "Gördüm", anlık kilitteyken düğme
- İnterneti durdurma: süreli ve süresiz, bağlı kalan uygulama, kesinti sırasında uygulamayı öldürme, başka bir VPN uygulamasıyla dolanma
- Site kuralları: Chrome'a giden kurallar, diğer tarayıcının kilitlenmesi, kapanan uygulamanın sitesi, site isteme. Listelerin anlamı ayrıca gerçek Chromium ile sınandı
- İnternet kesik ve bütün internet kuralları açıkken normal ve acil çıkış
- Süre kazanma: fotoğraf çekip gönderme, yöneticinin onaylaması ve fotoğrafın silinmesi, soru turu, tavana kırpılma, toplam süre dolunca kazanılan sürenin kullanılması
- Yeni kurallar: simge gizleme, yükleme, silme ve kamera kapatma, bildirim sessizliği, şablon uygulama, tatil, deneme onayı
- Uygulamaya özel saat, zorunlu mola (kendiliğinden bitmesi dahil)
- Bütün kısıtlamalar aynı anda açıkken normal çıkış, ardından yeniden kurulum ve aynı yöneticiyle devam etme; eski komutların geri gelmemesi
- Anlık kilit ve internet kesintisi sürerken Android'in yeniden başlaması
- Herkesi birden kilitleme ve açma, düğmeyi basılı tutunca süre ve not seçimi
- Birden çok cihaz: ortak süre, ortak kazanma tavanı, birleşik özet, bağlama ve ayırma
- Geçici vekil: yalnızca verilen yetkiler, süre bitince düşme, bitirilen vekilin kodunun silinmesi
- Değişiklik geçmişi, önceki kurallara dönme, iki tarafa giden haftalık özet
- "İstekler hemen gelsin" kapalıyken dönemsel kontrolle gelen bildirim
- Yalnızca yönetici sürümü: `adb install` ile kurulum, eşleşme, istek bildirimi, kilitleme
- Yükleme kapalıyken `telefon.sh guncelle`; bu kısıtlamalar açıkken acil çıkış
- Veritabanında okunamayan bir kilit kaydı: telefon kilitli kalmıyor, yanındaki diğer komutlar işliyor
- Yöneticiye giden uyarılar: ADB çıkışı, kullanım erişimi kapatıldı, haber alınamıyor, pil azaldı, SIM değişti, telefon kapandı

Emülatörde olmayan parçalar:

- **Adım sayacı** taklit edilir (`StepEarningTest`): adım gelince sürenin açılması ve günlük tavan, uygulamanın kendi döngüsüyle sınanır. Telefonun adımı ne kadar doğru saydığı gerçek telefonda görülür.
- **Gri görüntü:** Android'in ekrana verdiği gri ayarı okunup sınanır, ama emülatörün ekranı bu ayarı göstermez. Görüntüye gerçek telefonda bir kez bakmak yeter.

Gerçek Firebase projesinde telefonun ve yöneticinin yerine geçen istemcilerle bir kez denendi: giriş, eşleşme, kural, anlık kilit ve çıkış haberi karşı tarafa bir saniyeden kısa sürede ulaştı; yabancı ve girişsiz istemci hiçbir şey okuyamadı.

Gerçek bir telefonda henüz denenmedi. Üreticilerin (Samsung, Xiaomi) eklediği farklar ancak orada ortaya çıkar.

## Bilinen sınırlar

- Recovery menüsünden fabrika ayarlarına sıfırlama çoğu cihazda engellenemez. Telefondaki her şeyi sildiği için fark edilir.
- Bilgisayarı olup ADB bilen biri kısıtlamayı kaldırabilir. Yönetici bunu öğrenir.
- Samsung (Dual Messenger, Güvenli Klasör) ve Xiaomi (İkinci Alan, pil yöneticisi) kendi ek özellikleriyle davranışı değiştirebilir. Hedef telefonda denenmelidir.
- Güvenli arama ve site listesi yalnızca Chrome'da geçerlidir. YouTube uygulamasının kısıtlı modu dışarıdan açılamaz; gerekirse uygulama kapatılıp YouTube sitesi kullandırılır.
- Yetişkin filtresi site adına bakar. Kendi şifreli DNS'ini kullanan bir tarayıcı onu atlayabilir; site listesini açmak diğer tarayıcıları kapatır.
- Listede olmayan bir banka veya harita uygulaması kendiliğinden tanınmaz, yönetici elle ekler.
