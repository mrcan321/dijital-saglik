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

    (old.appLimits.keys + new.appLimits.keys).sortedBy(appLabel).forEach {
        changed(appLabel(it), formatLimit(old.appLimits[it]), formatLimit(new.appLimits[it]))
    }
    (old.openingLimits.keys + new.openingLimits.keys).sortedBy(appLabel).forEach {
        changed("${appLabel(it)} açma sayısı", formatOpeningLimit(old.openingLimits[it]), formatOpeningLimit(new.openingLimits[it]))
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

    addSetChanges("Her zaman açık", old.alwaysOpen, new.alwaysOpen, "eklenir", "çıkar", appLabel)
    addSetChanges("Her zaman açık", new.notAlwaysOpen, old.notAlwaysOpen, "eklenir", "çıkar", appLabel)
    addSetChanges("Anlık kilitte açık", old.lockOpen, new.lockOpen, "eklenir", "çıkar", appLabel)
    addSetChanges("Anlık kilitte açık", new.lockNotOpen, old.lockNotOpen, "eklenir", "çıkar", appLabel)
    addSetChanges("Yeni uygulama onayı", old.approvedApps, new.approvedApps, "onaylanır", "onayı kalkar", appLabel)
    addSetChanges("Tümüyle kapalı", old.blockedApps, new.blockedApps, "eklenir", "çıkar", appLabel)
}

private fun describeWindow(window: TimeWindow, policy: Policy): String {
    if (!window.enabled) return "kapalı"
    val scope = if (window.wholePhone) {
        "tüm telefon"
    } else {
        window.groupIds.mapNotNull { policy.group(it)?.name }.ifEmpty { listOf("hiçbir grup") }.joinToString(", ")
    }
    return "${formatWindow(window)}, $scope"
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
