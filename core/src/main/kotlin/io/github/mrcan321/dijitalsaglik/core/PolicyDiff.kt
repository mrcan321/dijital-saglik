package io.github.mrcan321.dijitalsaglik.core

/** İki kural kümesi arasındaki farkları yöneticinin okuyacağı cümlelere çevirir. */
fun describePolicyChanges(old: Policy, new: Policy, appLabel: (String) -> String): List<String> = buildList {
    fun changed(name: String, before: String, after: String) {
        if (before != after) add("$name: $before → $after")
    }

    changed("Toplam ekran süresi", formatLimit(old.totalLimit), formatLimit(new.totalLimit))
    changed("Sıfırlanma saati", formatClock(old.resetMinute), formatClock(new.resetMinute))
    changed("Cevapsız istek bekleme süresi", formatMinutes(old.noAnswerWaitMinutes), formatMinutes(new.noAnswerWaitMinutes))

    changed("Süre bitmeden uyarı", formatWarnings(old.warnMinutes), formatWarnings(new.warnMinutes))

    changed("Zorunlu mola", formatBreak(old.breaks), formatBreak(new.breaks))
    changed("Tatil", formatHoliday(old.holiday), formatHoliday(new.holiday))

    (old.appLimits.keys + new.appLimits.keys).sortedBy(appLabel).forEach {
        changed(appLabel(it), formatLimit(old.appLimits[it]), formatLimit(new.appLimits[it]))
    }
    (old.openingLimits.keys + new.openingLimits.keys).sortedBy(appLabel).forEach {
        changed("${appLabel(it)} açma sayısı", formatOpeningLimit(old.openingLimits[it]), formatOpeningLimit(new.openingLimits[it]))
    }

    (old.appHours.keys + new.appHours.keys).sortedBy(appLabel).forEach {
        changed("${appLabel(it)} saatleri", formatAppHours(old.appHours[it]), formatAppHours(new.appHours[it]))
    }

    val oldGroups = old.groups.associateBy { it.id }
    val newGroups = new.groups.associateBy { it.id }
    (oldGroups.keys + newGroups.keys).forEach { id ->
        val before = oldGroups[id]
        val after = newGroups[id]
        when {
            before == null && after != null -> add("Yeni grup: ${after.name}, ${formatLimit(after.limit)}")
            before != null && after == null -> add("Grup silinir: ${before.name}")
            before != null && after != null -> {
                if (before.name != after.name) add("Grup adı: ${before.name} → ${after.name}")
                changed("Grup ${after.name}", formatLimit(before.limit), formatLimit(after.limit))
                addSetChanges("Grup ${after.name}", before.packages, after.packages, "eklenir", "çıkar", appLabel)
                changed("Grup ${after.name} kendiliğinden dolar", before.auto?.title ?: "hayır", after.auto?.title ?: "hayır")
                if (before.auto == after.auto) addSetChanges("Grup ${after.name}", after.excluded, before.excluded, "eklenir", "çıkar", appLabel)
            }
        }
    }

    val oldWindows = old.windows.associateBy { it.id }
    val newWindows = new.windows.associateBy { it.id }
    (oldWindows.keys + newWindows.keys).forEach { id ->
        val before = oldWindows[id]
        val after = newWindows[id]
        when {
            before == null && after != null -> add("Yeni saat kilidi: ${after.name}, ${describeWindow(after, new)}")
            before != null && after == null -> add("Saat kilidi silinir: ${before.name}")
            before != null && after != null -> {
                if (before.name != after.name) add("Saat kilidi adı: ${before.name} → ${after.name}")
                changed("Saat kilidi ${after.name}", describeWindow(before, old), describeWindow(after, new))
            }
        }
    }

    val oldPlaces = old.places.associateBy { it.id }
    val newPlaces = new.places.associateBy { it.id }
    (oldPlaces.keys + newPlaces.keys).forEach { id ->
        val before = oldPlaces[id]
        val after = newPlaces[id]
        when {
            before == null && after != null -> add("Yeni yer: ${after.name}, ${describePlace(after, new, appLabel)}")
            before != null && after == null -> add("Yer silinir: ${before.name}")
            before != null && after != null -> {
                if (before.name != after.name) add("Yerin adı: ${before.name} → ${after.name}")
                if (before.area != after.area) add("${after.name}: haritadaki alan değişir")
                changed("${after.name} ağları", before.wifiNames.names(), after.wifiNames.names())
                changed(after.name, describePlace(before, old, appLabel), describePlace(after, new, appLabel))
            }
        }
    }
    changed("Konum", onOff(old.locationOn), onOff(new.locationOn))
    changed("Acil durum düğmesi", onOff(old.sosButton), onOff(new.sosButton))
    changed("Acil durum SMS numarası", old.sosNumber.ifEmpty { "yok" }, new.sosNumber.ifEmpty { "yok" })
    changed("Pil, SIM ve kapanma uyarısı", onOff(old.phoneAlerts), onOff(new.phoneAlerts))

    changed("Yetişkin site filtresi", onOff(old.web.adultFilter), onOff(new.web.adultFilter))
    changed("Güvenli arama", onOff(old.web.safeSearch), onOff(new.web.safeSearch))
    changed("Site listesi", old.web.siteMode.title, new.web.siteMode.title)
    addSetChanges("Engellenen siteler", old.web.blockedSites, new.web.blockedSites, "eklenir", "çıkar") { it }
    addSetChanges("İzin verilen siteler", old.web.allowedSites, new.web.allowedSites, "eklenir", "çıkar") { it }
    addSetChanges("Sitesi de kapanan", old.web.closeSiteOf, new.web.closeSiteOf, "eklenir", "çıkar", appLabel)
    addSetChanges("Site listesi açıkken kullanılabilen tarayıcı", old.web.openBrowsers, new.web.openBrowsers, "eklenir", "çıkar", appLabel)
    changed("VPN", if (old.web.vpnBlocked) "kapalı" else "serbest", if (new.web.vpnBlocked) "kapalı" else "serbest")
    addSetChanges("İnternet durunca bağlı kalan", old.web.keepOnline, new.web.keepOnline, "eklenir", "çıkar", appLabel)

    val oldEarn = old.earn.rules.associateBy { it.id }
    val newEarn = new.earn.rules.associateBy { it.id }
    (oldEarn.keys + newEarn.keys).forEach { id ->
        val before = oldEarn[id]
        val after = newEarn[id]
        when {
            before == null && after != null -> add("Süre kazandıran: ${after.name}, ${describeEarnRule(after, new, appLabel)}")
            before != null && after == null -> add("Artık süre kazandırmaz: ${before.name}")
            before != null && after != null -> {
                if (before.name != after.name) add("Görevin adı: ${before.name} → ${after.name}")
                changed(after.name, describeEarnRule(before, old, appLabel), describeEarnRule(after, new, appLabel))
                if (before.items != after.items) add("${after.name}: sorular değişir")
            }
        }
    }
    changed("Günde kazanılabilecek en çok süre", formatMinutes(old.earn.dailyCapMinutes), formatMinutes(new.earn.dailyCapMinutes))

    addSetChanges("Her zaman açık", old.alwaysOpen, new.alwaysOpen, "eklenir", "çıkar", appLabel)
    addSetChanges("Her zaman açık", new.notAlwaysOpen, old.notAlwaysOpen, "eklenir", "çıkar", appLabel)
    addSetChanges("Anlık kilitte açık", old.lockOpen, new.lockOpen, "eklenir", "çıkar", appLabel)
    addSetChanges("Anlık kilitte açık", new.lockNotOpen, old.lockNotOpen, "eklenir", "çıkar", appLabel)
    addSetChanges("Yeni uygulama onayı", old.approvedApps, new.approvedApps, "onaylanır", "onayı kalkar", appLabel)
    addSetChanges("Deneme onayı", old.trialApps.keys, new.trialApps.keys, "denenir", "denemesi biter", appLabel)
    new.trialApps.filter { (pkg, end) -> old.trialApps[pkg].let { it != null && it != end } }.keys.sortedBy(appLabel)
        .forEach { add("Deneme onayı: ${appLabel(it)} yeni süreyle denenir") }
    addSetChanges("Tümüyle kapalı", old.blockedApps, new.blockedApps, "eklenir", "çıkar", appLabel)
    changed("Kapatılanların simgesi", if (old.hideBlocked) "gizli" else "görünür", if (new.hideBlocked) "gizli" else "görünür")
    changed("Uygulama yükleme", if (old.installsBlocked) "kapalı" else "serbest", if (new.installsBlocked) "kapalı" else "serbest")
    changed("Uygulama kaldırma", if (old.uninstallsBlocked) "kapalı" else "serbest", if (new.uninstallsBlocked) "kapalı" else "serbest")
    changed("Ayarlar ve uygulama silme", if (old.settingsLocked) "kilitli" else "serbest", if (new.settingsLocked) "kilitli" else "serbest")
    changed("Mesajlaşma ve serbest yazı", onOff(old.messaging), onOff(new.messaging))
    changed("Kamera", onOff(!old.cameraOff), onOff(!new.cameraOff))
    changed("Renksiz ekran", old.grayHours?.let(::formatHours) ?: "yok", new.grayHours?.let(::formatHours) ?: "yok")
}

/** Telefonun bütününü ilgilendiren kurallar, başlık ve açıklama olarak. İki tarafın özetinde de gösterilir. */
fun Policy.describePhoneRules(): List<Pair<String, String>> = buildList {
    if (holiday != null) add("Tatil" to formatHoliday(holiday))
    if (breaks != null) add("Zorunlu mola" to formatBreak(breaks))
    if (grayHours != null) add("Renksiz ekran" to formatHours(grayHours))
    val closed = listOfNotNull(
        "kamera".takeIf { cameraOff },
        "uygulama yükleme".takeIf { installsBlocked },
        "uygulama silme".takeIf { uninstallsBlocked },
        "ayarlar ve uygulama silme".takeIf { settingsLocked },
    )
    if (closed.isNotEmpty()) add("Kapalı olanlar" to closed.joinToString(", "))
}

/** "Matematik, 3-4. sınıf, 10 dk, Telefonun tamamı için" */
fun describeEarnRule(rule: EarnRule, policy: Policy, appLabel: (String) -> String): String = buildList {
    when (rule.kind) {
        EarnKind.TASK -> add(if (rule.days.size == 7) "fotoğrafla, her gün" else "fotoğrafla, ${rule.days.sorted().joinToString(" ") { shortDayName(it) }}")
        EarnKind.MATH -> add(Quiz.MATH_LEVELS.getOrElse(rule.level - 1) { "" })
        EarnKind.WORDS -> add(
            listOfNotNull(
                Quiz.WORD_LEVELS.getOrNull(rule.level - 1)?.lowercase(),
                "${rule.items.size} özel kelime".takeIf { rule.items.isNotEmpty() },
            ).joinToString(" + "),
        )
        EarnKind.OWN_QUESTIONS -> add("${rule.items.size} soru")
        EarnKind.STEPS -> add("her ${rule.stepsPerReward} adım")
    }
    add(formatMinutes(rule.minutes))
    add(
        when (rule.target.type) {
            TargetType.DEVICE -> "telefonun tamamı"
            TargetType.GROUP -> policy.group(rule.target.id)?.name ?: "silinmiş grup"
            TargetType.APP -> appLabel(rule.target.id)
        },
    )
}.filter { it.isNotEmpty() }.joinToString(", ")

val SiteMode.title: String
    get() = when (this) {
        SiteMode.OFF -> "yok"
        SiteMode.BLOCK_LISTED -> "seçilen siteler kapalı"
        SiteMode.ONLY_LISTED -> "yalnızca seçilen siteler açık"
    }

private fun onOff(on: Boolean) = if (on) "açık" else "kapalı"

private fun Set<String>.names() = if (isEmpty()) "yok" else sorted().joinToString(", ")

/** "Sosyal medya kapanır, kamera kapanır" */
fun describePlace(place: Place, policy: Policy, appLabel: (String) -> String): String = buildList {
    val closed = place.closedGroups.mapNotNull { policy.group(it)?.name } + place.closedApps.map(appLabel).sorted()
    if (place.lockPhone) add("telefon kilitlenir")
    if (closed.isNotEmpty()) add("${closed.joinToString(", ")} kapanır")
    if (place.cameraOff) add("kamera kapanır")
    if (place.limitsOff) add("süre ve saat kuralları işlemez")
    if (place.extraMinutes > 0 && !place.limitsOff) add("süreler ${formatMinutes(place.extraMinutes)} artar")
    if (place.notify) add("giriş ve çıkış bildirilir")
}.ifEmpty { listOf("kural yok") }.joinToString(", ")

/** "tüm telefon, bildirimler susar" */
fun describeWindowEffect(window: TimeWindow, policy: Policy): String = buildList {
    if (window.wholePhone) add("tüm telefon") else addAll(window.groupIds.mapNotNull { policy.group(it)?.name })
    if (window.quiet) add("bildirimler susar")
    if (window.cameraOff) add("kamera kapanır")
}.ifEmpty { listOf("hiçbir grup") }.joinToString(", ")

private fun describeWindow(window: TimeWindow, policy: Policy): String {
    val text = "${formatHours(window)}, ${describeWindowEffect(window, policy)}"
    return if (window.enabled) text else "kapalı ($text)"
}

private fun MutableList<String>.addSetChanges(
    title: String,
    before: Set<String>,
    after: Set<String>,
    addedVerb: String,
    removedVerb: String,
    appLabel: (String) -> String,
) {
    (after - before).sortedBy(appLabel).forEach { add("$title: ${appLabel(it)} $addedVerb") }
    (before - after).sortedBy(appLabel).forEach { add("$title: ${appLabel(it)} $removedVerb") }
}
