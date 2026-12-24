# Play sürümünü denemek

Uygulama emülatörde sınandı, gerçek telefonda henüz denenmedi. Sıra şöyle: önce iki gerçek telefonla iç test, sonra 12 kişiyle kapalı test.

## Kim hangi teste eklenir

**İç teste yalnızca kendi iki telefonunun hesaplarını ekle, 12 kişiyi ekleme.** Google'a göre [iç teste katılan biri kapalı testin sürümünü alamaz](https://support.google.com/googleplay/android-developer/answer/9845334); önce iç testten ayrılması gerekir. 14 günlük şart ise yalnızca kapalı testte işler.

## 1. İki gerçek telefonla iç test

Android 12 veya üstü iki telefon gerekir: **A** çocuğun, **B** ebeveynin. Yaklaşık bir saat sürer. Samsung, Xiaomi ve Oppo pil tasarrufunu kendine göre yaptığı için A telefonunu bunlardan seçmek en çok şeyi gösterir.

1. Play Console'da **Test and release > Testing > Internal testing > Testers** sekmesinde bir e-posta listesi aç, iki telefonun Google hesaplarını yaz.
2. Aynı sayfadaki bağlantıyı iki telefonda da aç, testi kabul et ve uygulamayı Play'den yükle.

| # | Yap | Olması gereken |
|---|---|---|
| 1 | A'da **Çocuk**'u seç, istenen izinleri ver, kodu oluştur. B'de **Ebeveyn**'i seç, kodu yaz | İki telefon eşleşir. A'da sürekli bir bildirim durur. |
| 2 | B'de bir uygulamaya günde 1 dakika koy, A'da o uygulamayı kullan | Süre dolunca yerine kilit ekranı gelir. Geri tuşu ve son uygulamalar ona dönmez. |
| 3 | B'de **Hemen kilitle** | A birkaç saniyede kilitlenir. |
| 4 | A kilitliyken **gerçek bir arama yap, gelen aramayı aç, SMS gönder** | Üçü de çalışır. Bu en önemli madde. 112'yi deneme için arama. |
| 5 | A kilitliyken interneti kapat, B'den **Açma kodu göster**, kodu A'ya gir | Kilit açılır. |
| 6 | A'da ek süre iste, B'de cevapla | İstek B'ye bildirim olarak gelir, süre A'da açılır. |
| 7 | A'yı bir gece kullanmadan bırak, sabah B'den kilitle | Kilit gelir. Gelmezse telefonun markasını ve pil ayarını not et. |
| 8 | A'yı yeniden başlat, kilitli uygulamayı aç | Kilit ekranı yine gelir. |
| 9 | B'de konumu aç, A'da izni ver, dışarıda biraz yürü | B'de yer ve rota görünür. |
| 10 | A'da erişilebilirlik iznini kapat | B'ye haber gelir. |
| 11 | B'de kurallarda **Ayarları ve uygulama silmeyi kilitle**'yi aç, A'da ayarlardan uygulamayı silmeyi dene | Ayarlar açılmaz. |
| 12 | A'da Android 15 veya üstü varsa: B'de renksiz ekran saatini şu anı kapsayacak biçimde ayarla, A'da istenen izni ver | A'nın ekranı siyah-beyaz olur. Emülatör bunu gösteremediği için ilk kez burada görülür. |
| 13 | B'de fotoğraflı bir görev ekle, A'da **Süre kazan**'dan fotoğraf çekip gönder, B'de onayla | Fotoğraf B'de düzgün görünür, kazanılan süre A'da açılır. |
| 14 | B'de **Denetimi bitir** | A'da her şey açılır, uygulama silinebilir. |

Bir madde tutmazsa numarasını, telefonun modelini ve ekran görüntüsünü yaz.

## 2. Kapalı test: 12 kişi, 14 gün

Önce Play Console'daki [formlar](play-beyanlar.md) biter, çünkü Google kapalı teste [kurulum tamamlanınca](https://support.google.com/googleplay/android-developer/answer/14151465) izin verir. Sonra:

1. **Closed testing** sayfasındaki hazır kanalda (alpha) ülke olarak Türkiye'yi, **Testers** sekmesinde test kullanıcılarının listesini seç. Geri bildirim adresini de yaz.
2. İç testte denenen sürümü kapalı teste [Play](https://github.com/mrcan321/dijital-saglik/actions/workflows/play.yml) işi geçirir: **Run workflow > iç testtekini kapalı teste geçir**. Paket yeniden derlenmez.
3. Google sürümü inceler. Onaydan sonra kapalı test sayfasındaki bağlantıyı test kullanıcılarına gönder.

En az 12 kişi, başvuru anında geriye doğru **14 gün aralıksız** testte kalmış olmalı. Biri ayrılırsa sayı düşer, bu yüzden 15 kişi çağırmak daha güvenlidir.

### Gönderilecek davet

> Merhaba! Çocuğunun telefon süresini birlikte düzenlemek için bir uygulama yaptım, yayınlamadan önce denemeni rica ediyorum.
>
> 1. Şu bağlantıyı telefonundaki Google hesabıyla aç ve testi kabul et: [BAĞLANTI]
> 2. Uygulamayı Play'den yükle. Android 12 veya üstü gerekiyor.
> 3. Kendi telefonunda "Ebeveyn"i, çocuğunun veya evdeki ikinci telefonda "Çocuk"u seç, ekrandaki kodla eşleştir.
> 4. Bir uygulamaya süre koy, telefonu uzaktan kilitleyip aç, ek süre isteyip cevapla.
>
> **Lütfen 14 gün boyunca testten ayrılma ve uygulamayı silme.** Takıldığın veya anlamadığın her şeyi, telefonunun modeliyle birlikte bana yaz.
>
> Çocuğunun telefonuna kurarsan ona haber ver. Başka bir yetişkinin telefonuna kurma, uygulama yalnızca çocuklar için.

### Test sürerken not al

Google üretim başvurusunda bunları [soruyor](https://support.google.com/googleplay/android-developer/answer/14151465). Cevaplar gerçek test sonuçları olmalı, önceden yazılamaz:

- Test kullanıcılarını bulmak kolay mıydı?
- Hangi özellikler kullanıldı, kullanılmayan oldu mu?
- Gelen geri bildirimler ve nasıl toplandıkları
- Geri bildirimlere göre uygulamada ne değişti
- Uygulamanın hazır olduğuna neye bakarak karar verildi
