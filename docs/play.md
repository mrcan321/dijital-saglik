# Google Play sürümü

Aynı projeden çıkan ayrı bir uygulama. Aile sürümü ([README](../README.md)) olduğu gibi kalır: GitHub'dan inen APK'lar, ADB ile kurulum ve ADB çıkışı değişmez. Kural hesabı, Firebase bağlantısı ve ekranlar ortaktır; telefona dokunan katman, izinler ve paket adı ayrıdır.

| | Aile sürümü | Play sürümü |
|---|---|---|
| Kimin için | Aile içinde herkes, yetişkinler de birbirini yönetebilir | Yalnızca ebeveyn ve 18 yaşından küçük çocuğu, 13 yaş altı da |
| Kurulum | ADB ile, hesapsız telefona | Play'den, telefonda birkaç izin açılarak |
| Kilit | Android'in yönetim yetkisi (Device Owner) | Erişilebilirlik izni; kapalı uygulama açılınca kilit ekranı gelir |
| En eski Android | 15 | 12 |
| Paket adı | `io.github.mrcan321.dijitalsaglik` | `io.github.mrcan321.dijitalsaglik.ebeveyn` |
| Firebase projesi | Ailenin projesi | Ayrı proje; ailenin verisi ve kotası karışmaz |

## Play'in kuralları ve karşılığı

| Kural | Uygulamadaki karşılığı |
|---|---|
| Takip uygulaması yalnızca ebeveynler veya şirketler içindir; eş gibi birini izlemek izniyle bile yasaktır ([kaynak](https://support.google.com/googleplay/android-developer/answer/9888380)) | Telefon ya ebeveynin ya çocuğundur. Karşılıklı yönetim yoktur. |
| Manifest'te `isMonitoringTool = child_monitoring` ([kaynak](https://support.google.com/googleplay/android-developer/answer/12955211)) | Vardır. |
| 13 yaş altı için [Aile politikası](https://support.google.com/googleplay/android-developer/answer/9893335): ağ adı gönderilmez, yazışmayı yetişkin açar, çocuk önce güvenlik hatırlatması görür | Wi-Fi'ya bağlı yer kuralı yoktur. Mesajlaşma başta kapalıdır. Ebeveyn rolü doğum yılı sorar. Ayrıntısı: [play-beyanlar.md](play-beyanlar.md#hedef-kitle). |
| Sürekli bildirim, belirgin simge, mağaza açıklamasında takibin yazılması ([kaynak](https://support.google.com/googleplay/android-developer/answer/9888380)) | Bildirim koruma sürdükçe durur, metinler açıkça yazar. |
| Erişilebilirlik izni: uygulama içinde açıklama ve onay, Play'de beyan ve video, mağaza açıklamasında belirtme ([kaynak](https://support.google.com/googleplay/android-developer/answer/10964491)) | Ayrı bir açıklama ekranı vardır. Ekrandaki yazılar okunmaz, yalnızca hangi uygulamanın açıldığına bakılır. |
| Uygulamanın silinmesini zorlaştırmak yalnızca ebeveyn izin verirse serbesttir ([kaynak](https://support.google.com/googleplay/android-developer/answer/16558241)) | Ebeveynin açtığı ayrı bir anahtardır, başta kapalıdır. |
| Arka planda konum: aile güvenliği kabul edilen bir kullanımdır; açıklama, beyan ve video ister ([kaynak](https://support.google.com/googleplay/android-developer/answer/9799150)) | Ebeveyn açarsa istenir, önce açıklama gösterilir. |
| Bütün uygulamaları görme izni: ebeveyn denetimi izinli kullanımlar arasında sayılmamış ([kaynak](https://support.google.com/googleplay/android-developer/answer/10158779)) | İzin alınmaz. Yalnızca simgesi olan uygulamalar görülür, kilitlemek için bu yeterlidir. |
| SMS gönderme izni çok kısıtlıdır ([kaynak](https://support.google.com/googleplay/android-developer/answer/10208820)) | SMS yoktur, acil durum çağrısı internetten gider. |
| Yeni uygulamalar Android 16'yı (API 36) hedeflemelidir ([kaynak](https://developer.android.com/google/play/requirements/target-sdk)) | Hedef 36'dır. |

**Bu sürümde olmayanlar:** interneti durdurma, site listesi ve filtreler, VPN engeli, kamerayı ve yüklemeyi kapatma, simge gizleme, Wi-Fi'ya bağlı yer kuralı, adımla süre kazanma, SIM uyarısı, SMS ve ADB komutları. Renksiz ekran ve bildirim sessizliği Android 15 ve üstünde çalışır. Yeni yüklenen uygulama yine onaya kadar kilitlidir.

**Bilinen zayıflıklar.** Uygulama bunları engelleyemez:

| Yol | Ne olur |
|---|---|
| Erişilebilirlik veya kullanım iznini kapatmak | Kurallar uygulanamaz, ebeveyne haber gider. "Ayar kilidi" açıksa ayarlar da kapalıdır. |
| Telefonun saatini değiştirmek | Tarih, saat veya saat dilimi elle ayarlanınca uygulamalar kapanır, ebeveyne haber gider. Otomatik saat açılınca, gerekirse internetten doğrulanınca açılırlar. SIM kart takılamayan tablette saat dilimi denetlenmez. |
| Gizli Alan, iş profili veya kopya uygulama açmak | Oradaki süre sayılmaz, yeni uygulama onay beklemez. Ebeveyn hemen haber alır. "Ayar kilidi" açıkken ayarlardan açılamaz. |
| Misafir gibi başka bir kullanıcıya geçmek | Orada kural işlemez. Her geçişte ebeveyne haber gider. |
| Android 16'da "Modlar" ayarından renksiz ekranın içeriğini değiştirmek | Kapatılan mod kendiliğinden yeniden açılır, ama renk seçeneği kişinin seçtiği gibi kalır. "Ayar kilidi" açıkken bu ayara girilemez. |
| Uygulamayı kaldırmak, zorla durdurmak veya verisini silmek | Koruma biter, telefondan haber kesilir ve ebeveyn seçtiği süre sonunda uyarılır. "Ayar kilidi" açıkken ayarlardan ve ana ekrandan kaldırma kapalıdır; Play Store'un kendi kaldırma düğmesi açık kalır. |
| Güvenli modda açmak, telefonu sıfırlamak | Uygulama çalışmaz, telefondan haber kesilir. |
| Küçük pencere (resim içinde resim) ve arka planda ses | Video uygulaması zaten küçük penceredeyse kilit onu kapatamaz. |

## Play Console'a erişim

Şifre, hesap veya anahtar dosyası paylaşılmaz. Google yalnızca bu deponun `main` dalında çalışan GitHub derlemesini tanır ve ona yalnızca bu uygulama için verdiğin izinleri kullandırır. İstediğin an Play Console'dan kullanıcıyı silerek kapatırsın.

1. **Hesabını doğrula.** [Play Console](https://play.google.com/console) açılışta eksikleri gösterir: kimlik, e-posta, telefon ve Play Console mobil uygulamasıyla gerçek bir Android telefon. Kişisel hesapta yasal adın ve adresin [Google Play'de görünebilir](https://support.google.com/googleplay/android-developer/answer/10841920).
2. **Uygulamayı oluştur** (Create app). Ad: `Dijital Sağlık: Ebeveyn`. Paket adı: `io.github.mrcan321.dijitalsaglik.ebeveyn`. Dil: Türkçe. Uygulama, ücretsiz. Paket adı [sonradan değişmez ve silinmez](https://support.google.com/googleplay/android-developer/answer/9859152).
3. **[Google Cloud Shell](https://shell.cloud.google.com)'i aynı hesapla aç** ve çalıştır:

   ```bash
   git clone https://github.com/mrcan321/dijital-saglik && ./dijital-saglik/araclar/play-erisim.sh
   ```

4. **Servis hesabını davet et.** Betiğin yazdığı e-postayı [Kullanıcılar ve izinler](https://play.google.com/console/users-and-permissions) sayfasında davet et. Yalnızca bu uygulamayı seç ve şunları işaretle ([izin adları](https://support.google.com/googleplay/android-developer/answer/9844686)):
   - View app information (read-only)
   - Release apps to testing tracks
   - Manage testing tracks and edit tester lists
   - Manage store presence
   - Manage policy declarations

   Herkese açık yayın izni (Release to production) test dönemi bitince eklenir.
5. Betiğin sonunda yazan iki satır `.github/workflows/play.yml` içindedir. Gizli değiller. Bağlantıyı aynı dosyadaki iş dener.

**Yükleme:** GitHub'daki [Play](https://github.com/mrcan321/dijital-saglik/actions/workflows/play.yml) işi, **Run workflow** ile başlar. "iç teste yükle" `main`'i derler, imzalar ve iç test kanalına koyar. "iç testtekini kapalı teste geçir" aynı paketi yeniden derlemeden kapalı teste koyar. "mağaza sayfasını güncelle" [`magaza/`](../magaza) klasöründeki metin ve görselleri yükler. "durum" yalnızca kanallardaki sürümleri yazar. Google paketi reddederse sebebi işin kaydında yazar, paket de aynı sayfadan indirilebilir.

Hesap doğrulama, yasal beyanlar, içerik derecelendirme anketi ve üretim başvurusu Play Console'da elle yapılır. Hazır cevaplar: [play-beyanlar.md](play-beyanlar.md).

## Firebase ve imza

Play sürümünün Firebase projesi ve Google Play'e yükleme anahtarı bir kez hazırlanır. [Firebase konsolunu](https://console.firebase.google.com/?forceCheckTos=true) aç, şart çıkarsa kabul et. Sonra [Google Cloud Shell](https://shell.cloud.google.com)'de çalıştır:

```bash
cd ~ && { [ -d dijital-saglik ] || git clone https://github.com/mrcan321/dijital-saglik; } && cd dijital-saglik && git pull && ./araclar/play-kurulum.sh
```

Betik Google girişi için bir bağlantı verir, çıkan kodu ister. Orada Firebase projesinin duracağı hesabı seç; Play Console veya Cloud Shell hesabıyla aynı olması gerekmez. Bitince `PLAY_AYARLARI.txt` iner. İçindeki tek satır GitHub'a [`PLAY_AYARLARI`](https://github.com/mrcan321/dijital-saglik/settings/secrets/actions/new) adıyla eklenir; Firebase ayarı, yükleme anahtarı ve şifresi bu satırdadır.

- Dosyayı sakla, kimseyle paylaşma. Kaybolursa Cloud Shell'de betiği yeniden çalıştırmak aynı dosyayı üretir.
- Cloud Shell'deki kopya da silinmişse Google [yeni yükleme anahtarı](https://support.google.com/googleplay/android-developer/answer/9842756) tanımlatır; uygulama kaybolmaz.
- Güvenlik kuralları değişince aynı komut yeni kuralları yükler.

## Yayın sırası

Yapılacaklar, deneme listesi ve test kullanıcılarına gönderilecek davet: [deneme.md](deneme.md).

1. İç test: yükleme ve kurulum iki gerçek telefonda denenir.
2. Play Console formları: [play-beyanlar.md](play-beyanlar.md).
3. Kapalı test: Kasım 2023'ten sonra açılmış kişisel hesaplarda [en az 12 kişi, 14 gün kesintisiz](https://support.google.com/googleplay/android-developer/answer/14151465).
4. Üretim başvurusu ve Google'ın incelemesi.

### Herkese açmadan önce

Kapalı test için gerekmezler. Üretime geçmeden önce ikisi de yapılmalı:

- **Kartlı Firebase planı (Blaze).** Ücretsiz plan yaklaşık 40 telefona yeter ([hesabı](tasarim.md#sunucu-trafiği)). Blaze aynı günlük ücretsiz miktarı verir, yalnızca [aşan kısım ücretlidir](https://firebase.google.com/docs/firestore/pricing). Harcama uyarısı da kurulmalıdır.
- **App Check.** Uygulamadaki Firebase ayarları gizli değildir. Güvenlik kuralları başkasının kaydını okutmaz ama kotayı boş kayıtlarla doldurmayı önlemez. [App Check](https://firebase.google.com/docs/app-check/android/play-integrity-provider), veritabanını yalnızca Play'den kurulan uygulamaya açar. Uygulama kanıtı göndermeye hazır; kayıt yapılmadan da çalışır, çünkü zorunlu kılınmadıkça hiçbir istek reddedilmez. Kalan adımlar hesap sahibinindir ve ilk ikisini kapalı testten önce yapmak iyi olur, böylece test boyunca sonuç izlenir:
  1. Play Console'da **App integrity** > **Play Integrity API** > **Link Cloud project** ile Play sürümünün Firebase projesini bağla. Bağlayan hesap o projenin sahibi (Owner) olmalı; Play ve Firebase hesapları ayrıysa Play hesabı önce projeye sahip olarak eklenir.
  2. Firebase konsolunda **Security** > **App Check** > **Apps** altında uygulamayı Play Integrity ile kaydet. İstenen SHA-256, Play'in **uygulama imzalama** anahtarınınkidir, yükleme anahtarınınki değil. Anahtar süresini 1 saat yerine 7 gün seç: Google doğrulamaya [günde 10.000 çağrı](https://firebase.google.com/docs/app-check) verir.
  3. **App Check** > **APIs** altında Firestore isteklerinin doğrulandığını izle. Doğrulanmayan istek kalmayınca **Enforce** de. Erken açılırsa eski sürümdeki ve Play dışından kurulan telefonların bağlantısı kesilir.
