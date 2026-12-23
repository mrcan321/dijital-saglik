package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable
import java.net.IDN

@Serializable
enum class SiteMode {
    OFF,

    /** [WebPolicy.blockedSites] kapalı, gerisi açık. */
    BLOCK_LISTED,

    /** [WebPolicy.allowedSites] dışında her site kapalı. */
    ONLY_LISTED,
}

/** İnternet ve içerik kuralları. Site kurallarını Chrome uygular, yetişkin filtresi bütün telefonda geçerlidir. */
@Serializable
data class WebPolicy(
    /** Aile filtreli DNS. */
    val adultFilter: Boolean = false,
    /** Google güvenli arama ve YouTube kısıtlı mod. */
    val safeSearch: Boolean = false,
    val siteMode: SiteMode = SiteMode.OFF,
    val blockedSites: Set<String> = emptySet(),
    val allowedSites: Set<String> = emptySet(),
    /** Site listesi açıkken de kullanılabilecek diğer tarayıcılar. */
    val openBrowsers: Set<String> = emptySet(),
    /** Kendisi kapanınca sitesi de kapanan uygulamalar. */
    val closeSiteOf: Set<String> = emptySet(),
    val vpnBlocked: Boolean = false,
    /** İnternet durdurulunca bağlı kalacak uygulamalar. */
    val keepOnline: Set<String> = emptySet(),
)

/** Yönetici interneti durdurdu. Arama ve SMS çalışır. */
@Serializable
data class InternetCut(val id: String, val sentAtMillis: Long, val untilMillis: Long? = null, val by: String = "")

fun InternetCut.isActive(nowMillis: Long): Boolean = untilMillis == null || nowMillis < untilMillis

/** Chrome'un uygulayacağı kurallar. */
data class BrowserRules(
    val blocked: List<String>,
    val allowed: List<String>,
    val safeSearch: Boolean,
    /** Chrome kendi şifreli DNS'ini kullanıp aile filtresini atlamasın. */
    val systemDnsOnly: Boolean,
) {
    val isEmpty: Boolean get() = blocked.isEmpty() && !safeSearch && !systemDnsOnly
}

/** @param sitesClosedFor sitesi de kapanacak uygulamalar ([Evaluation.sitesClosedFor]) */
fun WebPolicy.browserRules(sitesClosedFor: Set<String>): BrowserRules {
    val closedSites = sitesClosedFor.flatMapTo(sortedSetOf()) { KnownSites.of(it) }
    return BrowserRules(
        blocked = when (siteMode) {
            SiteMode.OFF -> closedSites.toList()
            SiteMode.BLOCK_LISTED -> (closedSites + blockedSites).sorted()
            SiteMode.ONLY_LISTED -> listOf(EVERY_SITE)
        },
        // Chrome'da izin listesi engel listesinden önce gelir.
        allowed = if (siteMode == SiteMode.ONLY_LISTED) allowedSites.filter { site -> closedSites.none { site.isWithin(it) } }.sorted() else emptyList(),
        safeSearch = safeSearch,
        systemDnsOnly = adultFilter,
    )
}

/** Listede [site] açılınca oluşan kurallar. Site zaten açıksa aynı kuralları döner. */
fun WebPolicy.withSiteOpen(site: String): WebPolicy = when (siteMode) {
    SiteMode.OFF -> this
    SiteMode.BLOCK_LISTED -> copy(blockedSites = blockedSites.filterNotTo(LinkedHashSet()) { site.isWithin(it) || it.isWithin(site) })
    SiteMode.ONLY_LISTED -> if (allowedSites.any { site == it || ('/' !in it && site.isWithin(it)) }) this else copy(allowedSites = allowedSites + site)
}

private const val EVERY_SITE = "*"

/** "m.ornek.com/a", "ornek.com" sitesinin parçasıdır. */
private fun String.isWithin(site: String): Boolean =
    if ('/' in site) this == site || startsWith("$site/") else substringBefore('/').let { it == site || it.endsWith(".$site") }

/** İnternet durdurulunca bağlantısı kesilecek mi? Telefonun çalışması için gerekenler ve bu uygulama hep bağlı kalır. */
fun WebPolicy.losesInternet(app: AppEntry): Boolean =
    app.installed && app.kind != AppKind.CORE && app.kind != AppKind.PHONE && app.packageName !in keepOnline

/**
 * Yazılan adresi Chrome'un anlayacağı hale getirir: "https://www.Instagram.com/reels/" → "instagram.com/reels".
 * Alan adı alt alan adlarını da kapsar. @return adres değilse `null`
 */
fun normalizeSite(text: String): String? {
    val address = text.trim().substringAfter("://").substringBefore('?').substringBefore('#').trimEnd('/')
    val host = address.substringBefore('/').substringAfterLast('@').substringBefore(':')
        .let { runCatching { IDN.toASCII(it) }.getOrNull() ?: return null }.lowercase().removePrefix("www.").trim('.')
    if (!HOST.matches(host)) return null
    val path = address.substringAfter('/', "")
    if (path.any(Char::isWhitespace)) return null
    return if (path.isEmpty()) host else "$host/$path"
}

private val HOST = Regex("([a-z0-9]([a-z0-9-]*[a-z0-9])?\\.)+[a-z][a-z0-9-]*[a-z0-9]")

/** Kişinin göreceği cümleler. */
fun WebPolicy.describe(appLabel: (String) -> String): List<String> = buildList {
    if (adultFilter) add("Yetişkin siteleri kapalı.")
    if (safeSearch) add("Google'da güvenli arama ve YouTube sitesinde kısıtlı mod açık.")
    when (siteMode) {
        SiteMode.OFF -> Unit
        SiteMode.BLOCK_LISTED -> if (blockedSites.isNotEmpty()) add("Kapalı siteler: ${blockedSites.sorted().joinToString(", ")}")
        SiteMode.ONLY_LISTED -> add("Yalnızca şu siteler açık: ${allowedSites.sorted().joinToString(", ").ifEmpty { "yok" }}")
    }
    if (siteMode != SiteMode.OFF) add("Site listesi Chrome'da geçerli, diğer tarayıcılar kapalı olabilir.")
    if (closeSiteOf.isNotEmpty()) add("Kapanınca Chrome'da sitesi de kapananlar: ${closeSiteOf.map(appLabel).sorted().joinToString(", ")}")
    if (vpnBlocked) add("VPN kullanılamaz.")
}

/** Uygulamaların bilinen siteleri. */
object KnownSites {
    private val SITES = mapOf(
        "com.instagram.android" to listOf("instagram.com"),
        "com.google.android.youtube" to listOf("youtube.com", "youtu.be"),
        "com.zhiliaoapp.musically" to listOf("tiktok.com"),
        "com.ss.android.ugc.trill" to listOf("tiktok.com"),
        "com.facebook.katana" to listOf("facebook.com", "fb.com"),
        "com.facebook.lite" to listOf("facebook.com", "fb.com"),
        "com.facebook.orca" to listOf("messenger.com"),
        "com.twitter.android" to listOf("x.com", "twitter.com"),
        "com.snapchat.android" to listOf("snapchat.com"),
        "com.whatsapp" to listOf("web.whatsapp.com"),
        "org.telegram.messenger" to listOf("web.telegram.org"),
        "com.instagram.barcelona" to listOf("threads.net", "threads.com"),
        "com.reddit.frontpage" to listOf("reddit.com"),
        "com.pinterest" to listOf("pinterest.com"),
        "com.discord" to listOf("discord.com"),
        "tv.twitch.android.app" to listOf("twitch.tv"),
        "com.netflix.mediaclient" to listOf("netflix.com"),
        "com.disney.disneyplus" to listOf("disneyplus.com"),
        "com.amazon.avod.thirdpartyclient" to listOf("primevideo.com"),
        "com.spotify.music" to listOf("open.spotify.com"),
        "com.roblox.client" to listOf("roblox.com"),
        "com.google.android.gm" to listOf("mail.google.com"),
        "com.linkedin.android" to listOf("linkedin.com"),
        "trendyol.com" to listOf("trendyol.com"),
        "com.pozitron.hepsiburada" to listOf("hepsiburada.com"),
        "com.sahibinden" to listOf("sahibinden.com"),
    )

    fun of(packageName: String): List<String> = SITES[packageName].orEmpty()
}
