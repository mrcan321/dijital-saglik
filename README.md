# dijital-saglik

Aile içi kullanım için Android dijital sağlık uygulaması. Bir kişinin ekran süresi kurallarını, başka biri kendi telefonundan belirler. İki yetişkin birbirini de yönetebilir. Root gerekmez.

Uygulama gizli çalışmaz. Denetlenen kişi uygulamayı, kurallarını ve kalan sürelerini görür, kurulumu kendi telefonunda onaylar. Yönetici yüklü uygulamaları, hangisinin ne kadar, kaç kez ve hangi saatlerde kullanıldığını görür. Konumu açarsa son yeri ve 7 günlük rotayı da görür; kişi bunu önceden okuyup kabul eder. Başkalarıyla mesajları veya ekranı görmez.

## Ne yapar

- Uygulama, grup ve toplam ekran süresi için günlük sınır. Haftanın her günü ayrı ayarlanır.
- Anlık kilit: yönetici telefonu tek dokunuşla kilitler. Basılı tutunca süre ve not seçilir. İstenirse 2 dakikalık geri sayımla.
- Tek uygulamayı veya grubu o an kapatma, telefonu sessizdeyken çaldırma, istenmeden bonus süre verme, kısa mesaj.
- İnternetsiz telefon için, yöneticinin telefonda söylediği altı haneli açma kodu.
- Günlük, haftalık ve aylık özet: süre, açma sayısı, kilit açma sayısı, günün saatleri, önceki döneme göre değişim. Yönetici özetten doğrudan sınır koyar, denetlenen kişi aynı özeti görür.
- Günlük açma sınırı: "Gmail günde en çok 10 kez". Hak bitince sebep yazılarak ek açma istenir.
- Süre bitmeden uyarı ve zorunlu mola: "45 dakika kullanınca 5 dakika".
- Gece, ders veya iş saati için saat kilidi. Tüm telefona veya seçilen gruplara uygulanır, istenirse bildirimler susar ve kamera kapanır. Aramalar çalar.
- Uygulamaya özel saat: "YouTube yalnızca 17.00-19.00 arası". Yatmadan önce renksiz ekran.
- Hazır şablonlar (12 yaş altı, ergen, sınav haftası) ve tatil: seçilen günlerde kurallar gevşer, sonra kendiliğinden geri gelir.
- Süre dolunca uygulama tamamen kilitlenir. Arama, SMS, harita, banka ve yöneticinin seçtikleri açık kalır.
- Yeni yüklenen uygulama, yönetici onaylayana kadar kilitlidir. Onay birkaç günlük deneme olabilir. Oyun, sosyal medya ve video grupları kendiliğinden dolar.
- Kapatılan uygulamanın simgesini gizleme; uygulama yüklemeyi, silmeyi ve kamerayı tümden kapatma.
- Ek süre isteği: kişi süreyi ve sebebini yazar, ne kadar verileceğine yönetici karar verir. Cevap gelmezse günde bir kez 5 dakika açılır, saat kilidi sürerken açılmaz.
- Süre kazanma: fotoğraflı görev (yönetici onaylar), matematik ve İngilizce kelime soruları, yöneticinin kendi soruları, adım sayısı. Sürenin nerede kullanılacağını ve günlük tavanı yönetici belirler.
- Denetlenen kişi kural değişikliği önerebilir.
- Konum: haritada son yer ve günlük rota, belirlenen yerlere giriş ve çıkış haberi.
- Yere göre kural: haritada daire veya serbest şekil çizilir, istenirse okulun Wi-Fi'ı eklenir (görmek yeter, bağlanmak gerekmez). Oradayken uygulamalar kapanır, telefon veya kamera kilitlenir ya da süreler uzar.
- İnternet: yönetici interneti tek dokunuşla durdurur (arama ve SMS çalışır), yetişkin sitelerini bütün uygulamalarda engeller, Chrome için güvenli arama ve site listesi koyar, isterse VPN'i kapatır. Kişi bir sitenin açılmasını isteyebilir.
- Acil durum düğmesi: yöneticinin telefonu sessizdeyken de çalar, konum 15 dakika canlı izlenir, internet yoksa SMS gider.
- Haftalık özet: pazar akşamı hem kişiye hem yöneticiye bildirim olarak gelir.
- Değişiklik geçmişi: kim hangi kuralı ne zaman değiştirdi, ne zaman kilitledi. İki taraf da görür, yönetici eski kurallara tek dokunuşla döner.
- Birden çok cihaz: telefon ve tablet aynı kişiye bağlanır, süreleri birlikte sayılır, kurallar ve kilit ikisine birden uygulanır.
- Geçici vekil: yönetici, seçtiği yetkileri bir süreliğine başkasına verir. Süre bitince yetki kendiliğinden kalkar.
- Yöneticiye uyarı: ADB ile çıkış yapıldı, kullanım erişimi kapatıldı, telefondan haber alınamıyor, pil bitmek üzere, SIM değişti, telefon kapatıldı.

Kararların gerekçeleri ve bilinen sınırlar: [docs/tasarim.md](docs/tasarim.md). Özellik özellik verilen kararlar: [docs/yol-haritasi.md](docs/yol-haritasi.md). Google Play için hazırlanan, yalnızca ebeveyn ve çocuk arasında çalışan sürüm: [docs/play.md](docs/play.md)

## Gerekenler

- Denetlenecek telefonda ve yönetici telefonunda Android 15 veya üstü
- Bilgisayarda `adb`
- Ücretsiz bir Firebase projesi. Kart bağlamak gerekmez.

## 1. Firebase projesi

```bash
./araclar/firebase.sh
```

Betik Google hesabınla giriş yapmanı ister, gerisini kendisi yapar: ücretsiz projeyi açar, `app/google-services.json` dosyasını indirir, veritabanını Frankfurt'ta (`europe-west3`) oluşturur, anonim girişi açar ve güvenlik kurallarını yükler. Yarıda kalırsa yeniden çalıştır, kaldığı yerden devam eder. Node.js gerekir.

- **Bu hesapla ilk projense** önce [Google Cloud](https://console.cloud.google.com) ve [Firebase](https://console.firebase.google.com/?forceCheckTos=true) konsollarını birer kez açıp şartları kabul et. İki onay ayrıdır.
- **Bölge sonradan değişmez.** Başka bir yer istiyorsan ilk çalıştırmadan önce `firebase/firebase.json` içindeki `location` değerini değiştir.
- **Var olan bir proje** için kimliğini ver: `./araclar/firebase.sh PROJE_KIMLIGI`
- `google-services.json` ve proje kimliği `.gitignore` içindedir, repoya girmez.
- Güvenlik kuralları değişince aynı komut yenilerini yükler.

<details>
<summary>Konsoldan elle kurmak</summary>

1. [Firebase konsolunda](https://console.firebase.google.com) yeni proje aç, ücretsiz Spark planında bırak.
2. **Authentication > Sign-in method** bölümünde **Anonymous** girişi aç.
3. **Firestore Database** oluştur. **Standard** sürümünü, üretim (production) modunu ve yakın bir bölgeyi seç. Veritabanı adı `(default)` kalsın, uygulama ona bağlanır.
4. Projeye Android uygulaması ekle. Paket adı: `io.github.mrcan321.dijitalsaglik`
5. İndirilen `google-services.json` dosyasını `app/` klasörüne koy.
6. Güvenlik kurallarını yüklemek için `./araclar/firebase.sh PROJE_KIMLIGI` çalıştır. Bu adım atlanırsa hiçbir telefon veri yazamaz.

</details>

Telefonda kod oluştururken hata çıkarsa:

| Ekranda yazan | Neden |
|---|---|
| Firebase ayarı yok | Dosya `app/` içinde değil veya sonradan kondu. Yeniden derle. |
| Firebase girişi kabul etmedi | Anonim giriş kapalı. `./araclar/firebase.sh` komutunu yeniden çalıştır. |
| Firebase bu işlemi reddetti | Güvenlik kuralları yüklenmemiş. `./araclar/firebase.sh` komutunu yeniden çalıştır. |
| Bağlanılamadı | İnternet yok. İnternet varsa veritabanı oluşturulmamış olabilir, aynı komutu yeniden çalıştır. |

## 2. APK'yı indirmek

`main`'e giren her değişiklikten sonra GitHub iki APK derler ve [Actions](https://github.com/mrcan321/dijital-saglik/actions/workflows/derle.yml?query=branch%3Amain) sayfasına koyar. En üstteki çalıştırmayı aç, bağlantılar özetin altındadır. Yalnızca en yenisi durur, öncekiler silinir. İndirmek için GitHub'a giriş yapmış olmak gerekir.

| APK | Kime | Nasıl kurulur |
|---|---|---|
| `dijital-saglik-denetlenen.apk` | Denetlenen telefon. Aynı kişi yönetici de olabilir. | Yalnızca ADB ile |
| `dijital-saglik-yonetici.apk` | Yalnızca yönetici olan telefon | Dosyaya dokunarak veya ADB ile |

GitHub artifact'leri en çok 90 gün saklar. Süresi dolduysa aynı sayfadaki **Run workflow** düğmesi yeniden derler.

**Bir kez yapılacak ayar.** Firebase ayarı ve imza anahtarı repoda durmaz, [Actions secrets](https://github.com/mrcan321/dijital-saglik/settings/secrets/actions) bölümünde şifreli saklanır:

| Ad | İçerik |
|---|---|
| `GOOGLE_SERVICES_JSON` | `google-services.json` dosyasının içeriği |
| `IMZA_ANAHTARI` | `debug.keystore` dosyasının base64 hali (`base64 -w0 debug.keystore`) |

**İmza anahtarını sakla.** Android, güncellemeyi yalnızca aynı anahtarla imzalanmışsa kabul eder. Kaybolursa güncellemek için önce ADB çıkışı yapıp baştan kurmak gerekir.

<details>
<summary>Kendi bilgisayarında derlemek</summary>

JDK 17 veya 21 ve Android SDK (platform 36) gerekir. İndirilen APK'nın üstüne kurabilmek için aynı anahtarı `~/.android/debug.keystore` olarak koy.

```bash
./gradlew :app:assembleDebug
```

APK'lar `app/build/outputs/apk/` altına çıkar. `telefon.sh` dosya verilmezse oradakini kurar. Başka bir anahtar için proje köküne `keystore.properties` koy (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).

</details>

## 3. Denetlenecek telefona kurulum

Telefonu sıfırlamak gerekmez, ama kurulum anında telefonda hesap olmamalıdır.

1. **Ayarlar > Hesaplar** bölümünden bütün hesapları (Google, Samsung, WhatsApp vb.) geçici olarak kaldır.
2. Geliştirici seçeneklerinden USB hata ayıklamayı aç, telefonu bağla.
3. Kalan hesap var mı bak:

```bash
./araclar/telefon.sh hesaplar
```

4. Kur:

```bash
./araclar/telefon.sh kur dijital-saglik-denetlenen.apk
```

5. Telefonda çıkan ekranda kodu oluştur, yöneticinin telefonunda **Yönettiklerim > Telefon ekle** ekranına yaz.
6. Hesapları geri ekle.

Koruma eşleşmeden sonra başlar. O ana kadar hiçbir kısıtlama uygulanmaz.

WSL telefonu USB'den göremezse Windows'taki `adb.exe` kullanılabilir:

```bash
ADB=adb.exe ./araclar/telefon.sh kur dijital-saglik-denetlenen.apk
```

Yeni sürüm yüklemek için `./araclar/telefon.sh guncelle dijital-saglik-denetlenen.apk`, durumu görmek için `./araclar/telefon.sh durum`. Yönetici uygulama yüklemeyi kapattıysa düz `adb install` reddedilir, betik bunu kendisi halleder.

Betik iki izni de verir: süre ölçümü için kullanım erişimi, bildirim sessizliği ve renksiz ekran için "Rahatsız Etme" erişimi. Betiksiz kurulursa ikincisi şöyle verilir:

```bash
adb shell cmd notification allow_dnd io.github.mrcan321.dijitalsaglik
```

## ADB çıkış kapısı

**Normal çıkış.** Yöneticiye haber verir, bütün kilitleri ve kısıtlamaları kaldırır. İnternet yoksa da çalışır, bildirim sonra gider.

```bash
./araclar/telefon.sh cikis
```

Betik olmadan aynısı:

```bash
adb shell am broadcast -n io.github.mrcan321.dijitalsaglik/.ReleaseReceiver
```

**Acil çıkış.** Uygulama bozulmuş ve normal çıkış cevap vermiyorsa:

```bash
./araclar/telefon.sh acil-cikis
```

Betik olmadan aynısı iki komuttur ve **sıra önemlidir**:

```bash
adb shell am broadcast -n io.github.mrcan321.dijitalsaglik/.RescueReceiver
```

```bash
adb shell dpm remove-active-admin io.github.mrcan321.dijitalsaglik/.AdminReceiver
```

Birincisi kilitleri açar ve yetkiyi bırakır. İkincisi yalnızca birincisi cevap vermezse gerekir; yetki zaten kalkmışsa hata verir, sorun değildir.

> `dpm remove-active-admin` tek başına kilitli uygulamaları **açmaz** ve sonrasında onları ADB de açamaz. Bu duruma düşülürse hesapları kaldırıp `./araclar/telefon.sh kur`, ardından `./araclar/telefon.sh cikis` çalıştırmak uygulamaları açar.

## Geliştirme

```bash
./gradlew :core:test :app:testDenetlenenDebugUnitTest :app:testPlayDebugUnitTest
```

```bash
cd firebase && npm test
```

Uygulamayı emülatörde baştan sona sınamak için (GitHub Actions da her gönderimde yapar). Emülatör ilk seferde yaklaşık 2 GB indirir ve donanım hızlandırması (`/dev/kvm`) ister. Testler gerçek telefonda çalışmayı reddeder:

```bash
./gradlew :app:assembleDenetlenenDebug -PfirebaseEmulator=10.0.2.2
```

```bash
./araclar/emulator.sh
```

```bash
cd firebase && npm run telefon
```

Play sürümü için `:app:assemblePlayDebug :app:assembleYoneticiDebug` ile derle (ikincisi, sonradan yüklenen uygulama yerine geçer), testi `npm run telefon:play` ile çalıştır. `./araclar/emulator.sh 31` ve `36`, desteklenen en eski ve en yeni Android'i açar.

- `core/`: kural motoru. Android'e bağlı değildir, bütün süre ve kilit kararları buradadır.
- `app/`: Android uygulaması.
- `firebase/`: Firestore güvenlik kuralları ve testleri, emülatördeki telefon testi (`telefon/`).
- `araclar/telefon.sh`: telefonla ilgili ADB işleri.
- `araclar/firebase.sh`: Firebase projesini kurar.
- `araclar/play-kurulum.sh`: Google Play sürümünün Firebase projesini ve yükleme anahtarını hazırlar ([docs/play.md](docs/play.md)).
- `araclar/emulator.sh`: testler için Android emülatörü.

Gerçek Firebase projesi olmadan denemek için `firebase/` içinde `npx firebase emulators:start --only auth,firestore --project demo-dijital-saglik` çalıştır, uygulamayı `-PfirebaseEmulator=10.0.2.2` ile derle.
