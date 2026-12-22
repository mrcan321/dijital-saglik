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
| Tarayıcı | Kilitli uygulamanın sitesi tarayıcıdan açılabilir. Bunu yalnızca toplam süre ve saat kilidi durdurur. |

### Ek süre

- Kişi süreyi ve sebebini yazar, ne kadar verileceğine yönetici karar verir.
- Ek süre verildiği düzeyi ve ondan geniş olanları aşar. Uygulamaya verilen süre o uygulamanın, grubunun ve telefonun sınırını; gruba verilen süre grubun ve telefonun sınırını; telefona verilen süre yalnızca toplam sınırı aşar.
- Erken verilen süre, asıl sınır dolana kadar harcanmaz.
- Saat kilidi içinde verilen süre saat olarak işler, sabaha saklanamaz.
- Cevap gelmezse günde bir kez 5 dakika açılır. Saat kilidini aşmaz.

### Yoruma açık bırakılmış, seçilen değerler

Bunlar varsayımdır, değiştirilebilir.

| Konu | Değer | Nerede değişir |
|---|---|---|
| Paket adı | `io.github.mrcan321.dijitalsaglik` | `app/build.gradle.kts`. İlk kurulumdan sonra değişirse baştan kurmak gerekir. |
| Cevapsız sayılma süresi | 20 dakika | Yönetici, kurallar ekranı |
| "Haber alınamıyor" uyarısı | 12 saat | Yönetici, Yönettiklerim ekranı |
| Arama, SMS, harita ve banka | Toplam süreye sayılmaz | `RuleEngine.kt` |
| 5 dakikanın saat kilidinde açılmaması | Evet | `AutoGrant.kt` |

## Nasıl çalışır

### Neden Device Owner

Erişilebilirlik servisi, ekran üstü pencere veya sıradan cihaz yöneticisi kullanan uygulamalar izin kapatılarak, güvenli modla veya kaldırılarak aşılabilir. Device Owner yetkisinde bunları sistem engeller.

| İhtiyaç | Android API |
|---|---|
| Süre ölçümü | `UsageStatsManager` olayları |
| Kilitleme | `setPackagesSuspended()` |
| Kaldırma, zorla durdurma, veri silme engeli | `setUninstallBlocked()`, `setUserControlDisabledPackages()` |
| Güvenli mod, sıfırlama, saat değiştirme | `DISALLOW_SAFE_BOOT`, `DISALLOW_FACTORY_RESET`, `DISALLOW_CONFIG_DATE_TIME` |
| Kuralların geçmediği ikinci bir alan açma | `DISALLOW_ADD_USER`, `DISALLOW_ADD_PRIVATE_PROFILE`, `no_add_clone_profile` |

**Toplam süre dolunca kiosk modu kullanılmaz.** İlk tasarımda Lock Task (kiosk) düşünülmüştü. Bunun yerine açık kalması gerekenler dışındaki her uygulama askıya alınır ve bir bilgi ekranı gösterilir. Sonuç aynıdır, ama kiosk modunda uygulama çökerse telefon tek ekranda takılır, gelen arama ve acil arama ekranlarının üreticiye göre değişen paketlerini tek tek izin listesine koymak gerekirdi.

**Bilerek kullanılmayanlar:** `DISALLOW_DEBUGGING_FEATURES` (ADB kapanırdı), `setFactoryResetProtectionPolicy()`, erişilebilirlik servisi, ekran üstü pencere.

### Süre hesabı

`core/` modülü Android'den bağımsızdır ve durum tutmaz: kullanım olayları, kurallar ve saat girer, "hangi uygulama kapalı olmalı" kararı çıkar. Ekran açıkken en geç 10 saniyede bir hesaplanır; bir sınırın dolmasına daha az kaldıysa tam o anda.

Günün kullanımı telefonda ayrıca saklanır. Android, kaldırılan bir uygulamanın geçmişini en geç 20 dakika içinde siler; yalnızca sistem kaydına bakılsaydı süresi dolan uygulamayı silip yeniden yüklemek süreyi geri verirdi. `LostUsage.kt` eksileni geri koyar.

Kullanım erişimi kapatılırsa süre ölçülemez. Bu durumda yalnızca her zaman açık olanlar çalışır ve yöneticiye haber gider; erişim açılınca her şey normale döner.

### Firebase

Ücretsiz Spark planı yeterlidir, Cloud Functions kullanılmaz. Her telefon anonim giriş yapar.

```
pairings/{kod}                eşleşme kodu, 10 dakika geçerli
devices/{uid}                 ad, yönetici, koruma durumu, son görülme
devices/{uid}/state/policy    kurallar. Yalnızca yönetici yazar.
devices/{uid}/state/apps      yüklü uygulamalar
devices/{uid}/usage/{gün}     uygulama bazında süreler
devices/{uid}/requests/{id}   ek süre isteği, kural önerisi, yeni uygulama onayı
devices/{uid}/events/{id}     ADB çıkışı gibi olaylar. Değiştirilemez, silinemez.
```

Kimin neyi yazabildiği `firebase/firestore.rules` içindedir ve testlidir. Uygulamayı kurcalayan biri bile kendi kurallarını yazamaz, kendine süre veremez, yöneticisini değiştiremez.

- **Denetlenen telefon** veritabanını sürekli dinler, onaylar saniyeler içinde ulaşır. İnternet yokken kayıtlı son kurallar geçerli kalır.
- **Yönetici telefonu** kalıcı bildirimle dinler. Bu kapatılırsa yaklaşık 15 dakikada bir bakar.
- **Yönetici telefonu kaybolursa** kimliği de kaybolur. Denetlenen telefonda ADB çıkışı yapılıp yeniden eşleştirilmelidir.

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

Android 15 emülatöründe, yerel Firebase emülatörüyle:

- Eşleşme, kuralların iletilmesi, karşılıklı kullanım (aynı telefon hem denetlenen hem yönetici)
- Uygulama, grup ve toplam süre sınırı, tüm telefona saat kilidi, süre dolunca kilit ekranı
- Ek süre isteği, cevap gelmeyince açılan 5 dakika, yöneticinin istenenden az süre vermesi
- Yeni yüklenen uygulamanın kilitlenmesi ve onayla açılması
- Süreyi sıfırlama girişimleri: uygulamayı silip yeniden yükleme, kullanım erişimini kapatma, yeniden başlatma
- Normal çıkış (internetli ve internetsiz), acil çıkış (açılışta çöken sürümle ve takılı uygulamayla), yöneticinin denetimi bitirmesi
- Yöneticiye giden uyarılar: ADB çıkışı, kullanım erişimi kapatıldı, haber alınamıyor

Kullanılan emülatör imajında Ayarlar uygulaması ve telefon çevirici yoktu. Kilitli uygulamaya dokununca çıkan Android penceresi, arama ve SMS'in açık kalması ve kaldırma engeli gerçek telefonda ayrıca denenmelidir.

Gerçek bir telefonda ve gerçek Firebase projesinde henüz denenmedi.

## Bilinen sınırlar

- Recovery menüsünden fabrika ayarlarına sıfırlama çoğu cihazda engellenemez. Telefondaki her şeyi sildiği için fark edilir.
- Bilgisayarı olup ADB bilen biri kısıtlamayı kaldırabilir. Yönetici bunu öğrenir.
- Samsung (Dual Messenger, Güvenli Klasör) ve Xiaomi (İkinci Alan, pil yöneticisi) kendi ek özellikleriyle davranışı değiştirebilir. Hedef telefonda denenmelidir.
- Listede olmayan bir banka veya harita uygulaması kendiliğinden tanınmaz, yönetici elle ekler.
