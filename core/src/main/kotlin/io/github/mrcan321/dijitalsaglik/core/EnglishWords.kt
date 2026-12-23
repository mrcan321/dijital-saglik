package io.github.mrcan321.dijitalsaglik.core

/** Hazır İngilizce kelimeler. Aynı düzeyde aynı anlam iki kez geçmez, yoksa soruda iki doğru şık çıkardı. */
internal object EnglishWords {
    private const val EASY = """
        apple=elma, water=su, bread=ekmek, milk=süt, egg=yumurta, cheese=peynir, fish=balık, bird=kuş, cat=kedi, dog=köpek,
        horse=at, cow=inek, sheep=koyun, rabbit=tavşan, bear=ayı, lion=aslan, house=ev, door=kapı, window=pencere, table=masa,
        chair=sandalye, bed=yatak, kitchen=mutfak, garden=bahçe, school=okul, teacher=öğretmen, student=öğrenci, book=kitap,
        pencil=kurşun kalem, bag=çanta, mother=anne, father=baba, brother=erkek kardeş, sister=kız kardeş, friend=arkadaş,
        baby=bebek, red=kırmızı, blue=mavi, green=yeşil, yellow=sarı, black=siyah, white=beyaz, big=büyük, small=küçük,
        hot=sıcak, cold=soğuk, happy=mutlu, sad=üzgün, sun=güneş, moon=ay, star=yıldız, rain=yağmur, snow=kar, tree=ağaç,
        flower=çiçek, hand=el, eye=göz, ear=kulak, mouth=ağız, nose=burun, foot=ayak, car=araba, ship=gemi, plane=uçak,
        morning=sabah, night=gece, summer=yaz, winter=kış, shoe=ayakkabı, hat=şapka
    """

    private const val MEDIUM = """
        bridge=köprü, island=ada, village=köy, mountain=dağ, river=nehir, forest=orman, weather=hava durumu, storm=fırtına,
        cloud=bulut, spoon=kaşık, knife=bıçak, plate=tabak, bottle=şişe, vegetable=sebze, meat=et,
        chicken=tavuk, breakfast=kahvaltı, dinner=akşam yemeği, hungry=aç, thirsty=susamış, tired=yorgun, angry=kızgın,
        brave=cesur, clever=zeki, lazy=tembel, polite=kibar, quiet=sessiz, noisy=gürültülü, heavy=ağır, empty=boş, full=dolu,
        early=erken, late=geç, always=her zaman, never=asla, sometimes=bazen, neighbour=komşu, nurse=hemşire, farmer=çiftçi,
        engineer=mühendis, lawyer=avukat, ticket=bilet, station=istasyon, airport=havalimanı, luggage=bagaj, holiday=tatil,
        journey=yolculuk, to borrow=ödünç almak, to lend=ödünç vermek, to forget=unutmak, to remember=hatırlamak,
        to choose=seçmek, to build=inşa etmek, to carry=taşımak, to throw=fırlatmak, to catch=yakalamak, to arrive=varmak,
        to leave=ayrılmak, to laugh=gülmek, to cry=ağlamak, to win=kazanmak, to lose=kaybetmek, to begin=başlamak,
        to finish=bitirmek, health=sağlık, headache=baş ağrısı, medicine=ilaç, language=dil, dictionary=sözlük
    """

    private const val HARD = """
        achievement=başarı, advantage=avantaj, ancient=antik, anxious=kaygılı, to avoid=kaçınmak, awareness=farkındalık,
        behaviour=davranış, benefit=fayda, circumstance=koşul, to complain=şikâyet etmek, confident=kendinden emin,
        consequence=sonuç, to convince=ikna etmek, curious=meraklı, to decrease=azalmak, to deny=inkâr etmek, determined=kararlı,
        to develop=geliştirmek, disease=hastalık, efficient=verimli, to encourage=cesaretlendirmek, environment=çevre,
        equal=eşit, evidence=kanıt, to expand=genişlemek, experience=deneyim, familiar=tanıdık, generous=cömert,
        gradually=yavaş yavaş, guilty=suçlu, harmful=zararlı, honest=dürüst, to improve=iyileştirmek, inevitable=kaçınılmaz,
        inhabitant=sakin (oturan kişi), innocent=masum, to invent=icat etmek, jealous=kıskanç, justice=adalet, knowledge=bilgi,
        law=yasa, loyal=sadık, to maintain=sürdürmek, meaning=anlam, necessary=gerekli, obstacle=engel, opinion=görüş,
        opportunity=fırsat, patience=sabır, permanent=kalıcı, to persuade=razı etmek, population=nüfus, precious=değerli,
        to prevent=önlemek, purpose=amaç, reliable=güvenilir, to require=gerektirmek, resource=kaynak, responsibility=sorumluluk,
        scarce=kıt, society=toplum, solution=çözüm, stubborn=inatçı, to suggest=önermek, sufficient=yeterli, temporary=geçici,
        threat=tehdit, trust=güven, wisdom=bilgelik
    """

    private val levels = listOf(EASY, MEDIUM, HARD).map { text ->
        text.split(',').map { pair -> pair.trim().split('=').let { QuizItem(it[0], it[1]) } }
    }

    fun level(level: Int): List<QuizItem> = levels.getOrElse(level - 1) { emptyList() }
}
