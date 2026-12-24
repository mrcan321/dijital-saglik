# Play Console beyanları: hazır cevaplar

Play Console'da **Uygulama içeriği** (App content) sayfasındaki formlara yazılacak cevaplar. Uygulamanın bugünkü davranışına göre yazıldı; yeni bir veri veya izin eklenirse burası ve [gizlilik politikası](gizlilik.md) birlikte değişir. Formları ve yasal beyanları yalnızca hesap sahibi gönderebilir. Menü adları konsolun diline göre değişebilir.

## Mağaza ayarları

| Alan | Cevap |
|---|---|
| Uygulama türü | Uygulama |
| Kategori | Ebeveynlik (Parenting) |
| İletişim e-postası | Kendi yazacağın adres. Mağazada herkese görünür, silme istekleri de buraya gelir. |
| Gizlilik politikası | `https://github.com/mrcan321/dijital-saglik/blob/main/docs/gizlilik.md` |

## Reklamlar

Hayır, uygulamada reklam yok.

## Uygulamaya erişim (App access)

"Bütün işlevler özel erişim olmadan kullanılabilir" seçeneğini **seçme**: ekranların çoğu iki telefon eşleşince açılır. Kısıtlı erişimi seç, kullanıcı adı ve şifreyi boş bırak (alan zorunluysa `yok` yaz) ve şunu yapıştır:

> No account or password is needed. The app needs two Android phones (Android 12+), or two emulators.
> 1. Phone A (child): open the app, tap "Çocuk" (Child). Tap "İzni aç", read the disclosure, tap "Kabul ediyorum" and turn on "Dijital Sağlık" in Accessibility settings. Then allow usage access. Tap "Kabul ediyorum, kod oluştur". An 8-character code appears.
> 2. Phone B (parent): open the app, tap "Ebeveyn" (Parent), enter an adult birth year such as 1985, tap "Devam", confirm you are the parent or guardian. Tap "Telefon ekle", type the code and any name, tap "Eşleş".
> 3. On phone B open the child's phone in the list. You can lock the phone, set limits and see usage. Example: "Kurallar" > "Kuralları düzenle", set a 0 minute daily limit for an app, save, then open that app on phone A: the lock screen appears instead.
> 4. Messaging is off until the parent turns it on: on phone B open the child's phone > "Mesaj gönder" > "Mesajlaşmayı aç". Phone A then shows a safety reminder before the first message.

## İçerik derecelendirmesi

| Soru | Cevap |
|---|---|
| Kategori | Diğer uygulama türleri (yardımcı uygulama) |
| Şiddet, cinsellik, küfür, uyuşturucu, kumar | Hayır |
| Kullanıcılar birbiriyle iletişim kurabiliyor mu? | **Evet.** Ebeveyn açarsa, yalnızca eşleşmiş ebeveyn ve çocuk mesajlaşır. Yabancılarla iletişim yoktur. |
| Kullanıcının konumu başka kullanıcılarla paylaşılıyor mu? | **Evet.** Yalnızca ebeveyn açarsa, yalnızca eşleşmiş ebeveynle. |
| Dijital ürün satışı | Hayır |

## Hedef kitle

Seç: **9-12, 13-15, 16-17, 18 ve üstü.** Uygulama 13 yaş altını da kapsar, bu yüzden Google'ın [Aile politikası](https://support.google.com/googleplay/android-developer/answer/9893335) geçerlidir.

- **5 ve altı** ile **6-8** seçilmez. Google yalnızca [gerçekten kendisi için tasarlanan](https://support.google.com/googleplay/android-developer/answer/9867159) grupları istiyor; bu ekranlar okumayı gerektirir. Daha küçük çocuğun telefonuna kurulmasını bu seçim engellemez, orada uygulamayı ebeveyn kullanır.
- "Yetişkin olmayanların erişimini kısıtla" (Restrict Minor Access) seçeneğini **açma**. Açılırsa 18 yaşından küçüklerin hesabı uygulamayı indiremez, yani çocuğun telefonuna kurulamaz.

Aile politikasının istedikleri ve uygulamadaki karşılığı:

| İstenen | Karşılığı |
|---|---|
| Çocuktan reklam kimliği, seri numarası, IMEI, MAC, Wi-Fi adı (SSID, BSSID) gönderilmez | Play sürümünde bunları okuyacak izin yoktur, Wi-Fi'ya bağlı yer kuralı da yoktur. `FamilyPolicyTest` birleşmiş manifesti denetler. |
| Çocuk serbest yazı veya fotoğraf göndermeden önce güvenlik hatırlatması | İlk mesaj, sebep veya görev fotoğrafından önce bir kez gösterilir. |
| Yetişkin bu özelliği yönetebilmeli | Mesajlaşma ve serbest yazı başta kapalıdır, ebeveyn açar ve kapatır. Kapalıyken çocuk istek sebebini hazır cümlelerden seçer. Fotoğraf yalnızca ebeveynin eklediği görevde çekilir. |
| Açmadan önce yetişkin olduğunun doğrulanması | Ebeveyn rolü doğum yılı sorar, beklenen cevabı söylemez. 18'ini doldurduğu kesin olmayan, bir gün boyunca yeniden deneyemez. Yıl saklanmaz. |
| Reklam ve onaysız SDK olmaması | Reklam ve istatistik aracı yoktur. Dışarıya veri gönderen kütüphaneler Firebase (Auth, Firestore, App Check) ve Play Integrity'dir. |
| Toplanan bilgilerin açıklanması, gereken yerde ebeveyn onayı | Ebeveyn, eşleşirken veli olarak izin verir. Konum ve mesajlaşma ayrıca açılır. |

Çocuk verisiyle ilgili yasalara (Türkiye'de KVKK, ABD'de COPPA, AB'de GDPR) uymak geliştirici hesabı sahibinin sorumluluğundadır ve ülkeye göre değişir. Doğum yılı sorusu Google'ın istediği yetişkin kontrolüdür; COPPA'nın "doğrulanabilir ebeveyn onayı" için tek başına yeterli olmayabilir. İlk yayında yalnızca **Türkiye**'yi seçmek ve başka ülkeleri hukuki görüş aldıktan sonra eklemek daha güvenlidir.

"Mağaza sayfası istemeden çocukların ilgisini çekebilir mi?" sorusuna **Hayır**.

## Veri güvenliği

**Kolay yol:** formu elle doldurma, içe aktar. [veri-guvenligi.csv](../magaza/veri-guvenligi.csv) sayfasında indirme düğmesine bas, Play Console'da **App content > Data safety > Start** ve sağ üstte **Import to CSV** ile dosyayı seç. Göndermeden önce cevapları aşağıdakilerle karşılaştır. Dosya [Google'ın örneğinden](https://support.google.com/googleplay/android-developer/answer/10787469) üretildi ve örnekte hesap oluşturma ile silme bağlantısı soruları yok; form sorarsa onları elle cevapla.

- Uygulama kullanıcı verisi topluyor mu? **Evet.**
- Aktarımda şifreleniyor mu? **Evet.**
- Hesap oluşturma: uygulamada **hesap yok**.
- Kullanıcı silme isteyebiliyor mu? **Evet**, uygulamadan ve e-postayla. Bağlantı olarak gizlilik politikasını ver.
- Hiçbir tür "paylaşılıyor" değildir: Google Firebase veriyi bizim adımıza işler, Google bunu paylaşım saymıyor ([tanım](https://support.google.com/googleplay/android-developer/answer/10787469)). Ebeveyne aktarım, uygulamanın kullanıcı isteğiyle yaptığı işin kendisidir.

| Veri türü | Toplanıyor | Zorunlu mu | Amaç |
|---|---|---|---|
| Konum: yaklaşık ve kesin | Evet | İsteğe bağlı | Uygulama işlevi |
| Kişisel bilgiler: ad (yazılan takma ad) | Evet | Zorunlu | Uygulama işlevi |
| Mesajlar: diğer uygulama içi mesajlar | Evet | İsteğe bağlı | Uygulama işlevi |
| Fotoğraflar (görev fotoğrafı) | Evet | İsteğe bağlı | Uygulama işlevi |
| Uygulama etkinliği: yüklü uygulamalar | Evet | Zorunlu | Uygulama işlevi |
| Uygulama etkinliği: diğer işlemler (uygulama süreleri, açma sayıları) | Evet | Zorunlu | Uygulama işlevi |
| Uygulama etkinliği: kullanıcının oluşturduğu diğer içerik (istek sebepleri, kural adları) | Evet | İsteğe bağlı | Uygulama işlevi |
| Cihaz veya diğer kimlikler (Firebase kurulum kimliği, rastgele kullanıcı kimliği, Play Integrity cihaz doğrulaması) | Evet | Zorunlu | Uygulama işlevi |

Hiçbirinde "geçici olarak işleniyor" seçilmez. Sağlık ve form bilgisi seçilmez: Play sürümü adım saymaz.

## Diğer beyanlar

| Form | Cevap |
|---|---|
| Reklam kimliği | Kullanılmıyor |
| Devlet uygulaması | Hayır |
| Finansal özellikler | Hiçbiri |
| Sağlık uygulamaları | Hiçbir sağlık özelliği yok. Adındaki "sağlık", ekran süresi alışkanlığını anlatır. |
| Haber uygulaması | Hayır |

## Erişilebilirlik hizmeti beyanı

- Erişilebilirlik aracı mı (`isAccessibilityTool`)? **Hayır.**
- Kullanım amacı: ebeveyn denetimi.

> The app is a parental control tool. On the child's phone it uses the AccessibilityService API only to detect that an app which the parent has blocked, or whose time limit is used up, has come to the foreground, and to show the app's own lock screen in its place. It listens only to TYPE_WINDOW_STATE_CHANGED and reads the package and activity name. canRetrieveWindowContent is false, so it cannot read screen content, typed text or passwords. It performs no actions in other apps. No data obtained through this API leaves the device. Before the permission is requested, a separate dialog explains this use and requires an affirmative tap ("Kabul ediyorum"). The permission can be turned off at any time; the parent is then notified.

**Video:** `erisilebilirlik.mp4`. Açıklama penceresi, onay, ayarlardan izin, ebeveynin Chrome'u kapatması, Chrome'un yerine gelen kilit ekranı ve açık kalan Telefon uygulaması görünür.

## Arka planda konum beyanı

> Core feature: family safety. When the parent turns on location for the child's phone and it is accepted on that phone, the parent can see the child's last location and the last 7 days of routes, get arrival and departure alerts for places such as school, apply rules by place, and receive an SOS with live location. These must work while the app is closed, because the child is not using the app when arriving at school or going home. Location is off by default. A prominent disclosure is shown before the permission request, and data is visible only to the paired parent.

**Video:** `arka-planda-konum.mp4`. Ebeveynin konumu açması, çocuğun telefonundaki açıklama, **Her zaman izin ver** adımı ve uygulama kapalıyken haritaya gelen konum görünür. Google en çok 30 saniye öneriyor.

## Ön plan hizmeti beyanı (special use)

> While supervision is active on the child's phone, a foreground service keeps the time counters running, applies limits and schedules at the exact minute, and receives lock, unlock and extra-time commands from the parent. If it were deferred or stopped, limits would not be enforced on time and the parent's lock command would arrive late. The user always sees an ongoing notification. On the parent's phone the same service, if the parent keeps it on, delivers the child's requests and SOS immediately.

**Video:** `on-plan-hizmeti.mp4`. Ebeveynin **Hemen kilitle** komutu, çocuğun telefonunda gelen kilit ekranı ve sürekli duran bildirim görünür.

## Videolar

Üç video, uygulama iki emülatörde gerçekten çalıştırılarak çekilir (`firebase/telefon/video.js`). İçlerinde gerçek bir çocuğun adı, konumu veya mesajı yoktur; açıklamalar inceleyenler için İngilizcedir. Uygulamanın bu ekranları değişirse GitHub'da **Actions > Beyan videoları > Run workflow** yeniden çeker, dosyalar koşunun `beyan-videolari` çıktısındadır.

Videoları YouTube'a **liste dışı** (Unlisted) yükle ve bağlantılarını ilgili formlara yapıştır.
