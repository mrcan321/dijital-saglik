package io.github.mrcan321.dijitalsaglik.device

import io.github.mrcan321.dijitalsaglik.core.AppCategory

/**
 * Android'in türünü söylemediği uygulamalar için paket adları. Listede olmayan bir banka veya harita
 * uygulamasını yönetici "her zaman açık" bölümünden ekleyebilir.
 */
object KnownApps {
    /** Site kurallarını uygulayan tek tarayıcı. */
    const val CHROME = "com.android.chrome"

    /**
     * Türünü Android'e bildirmeyen yaygın uygulamalar. `null`: türü ne olursa olsun kendiliğinden bir gruba
     * girmez; aile yazışması sosyal medya süresini harcamasın diye mesajlaşma uygulamaları böyledir.
     */
    val CATEGORIES: Map<String, AppCategory?> = mapOf(
        "com.whatsapp" to null,
        "com.whatsapp.w4b" to null,
        "org.telegram.messenger" to null,
        "org.thoughtcrime.securesms" to null,
        "com.turkcell.bip" to null,
        "com.facebook.orca" to null,
        "com.instagram.android" to AppCategory.SOCIAL,
        "com.instagram.barcelona" to AppCategory.SOCIAL,
        "com.facebook.katana" to AppCategory.SOCIAL,
        "com.facebook.lite" to AppCategory.SOCIAL,
        "com.zhiliaoapp.musically" to AppCategory.SOCIAL,
        "com.twitter.android" to AppCategory.SOCIAL,
        "com.snapchat.android" to AppCategory.SOCIAL,
        "com.reddit.frontpage" to AppCategory.SOCIAL,
        "com.pinterest" to AppCategory.SOCIAL,
        "com.discord" to AppCategory.SOCIAL,
        "com.google.android.youtube" to AppCategory.VIDEO,
        "com.google.android.apps.youtube.kids" to AppCategory.VIDEO,
        "com.netflix.mediaclient" to AppCategory.VIDEO,
        "com.disney.disneyplus" to AppCategory.VIDEO,
        "com.amazon.avod.thirdpartyclient" to AppCategory.VIDEO,
        "tv.twitch.android.app" to AppCategory.VIDEO,
        "com.blutv" to AppCategory.VIDEO,
        "com.exxen.android" to AppCategory.VIDEO,
        "com.spotify.music" to AppCategory.MUSIC,
        "com.google.android.apps.youtube.music" to AppCategory.MUSIC,
        "com.roblox.client" to AppCategory.GAME,
        "com.mojang.minecraftpe" to AppCategory.GAME,
    )

    val MAPS = setOf(
        "com.google.android.apps.maps",
        "com.google.android.apps.mapslite",
        "com.waze",
        "com.here.app.maps",
        "ru.yandex.yandexmaps",
        "ru.yandex.yandexnavi",
        "com.sygic.aura",
        "app.organicmaps",
        "net.osmand",
        "com.tranzmate",
    )

    val BANKS = setOf(
        "com.akbank.android.apps.akbank_direkt",
        "com.albarakaapp",
        "com.denizbank.mobildeniz",
        "com.finansbank.mobile.cepsube",
        "com.fibabanka.Fibabanka.mobile",
        "com.garanti.cepsubesi",
        "com.ingbanktr.ingmobil",
        "com.kuveytturk.mobil",
        "com.pozitron.iscep",
        "com.teb",
        "com.tmobtech.halkbank",
        "com.vakifbank.mobile",
        "com.ykb.android",
        "com.ziraat.ziraatmobil",
        "finansbank.enpara",
        "tr.com.sekerbilisim.mbank",
    )

    val CONTACTS = setOf(
        "com.android.contacts",
        "com.google.android.contacts",
        "com.samsung.android.app.contacts",
    )

    /** Kapatılması telefonu bozacak veya acil aramayı etkileyecek sistem parçaları. */
    val SYSTEM = setOf(
        "android",
        "com.android.emergency",
        "com.android.incallui",
        "com.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.android.phone",
        "com.android.settings",
        "com.android.stk",
        "com.android.systemui",
        "com.google.android.apps.safetyhub",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.packageinstaller",
        "com.google.android.permissioncontroller",
        "com.samsung.android.app.telephonyui",
        "com.samsung.android.incallui",
        "com.sec.android.app.safetyassurance",
    )
}
