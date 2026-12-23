package io.github.mrcan321.dijitalsaglik.core

import kotlinx.serialization.Serializable

/** Kendiliğinden dolan grupların türleri. */
@Serializable
enum class AppCategory(val title: String) {
    GAME("Oyunlar"),
    SOCIAL("Sosyal medya"),
    VIDEO("Video"),
    MUSIC("Müzik"),
    NEWS("Haber"),
}

/**
 * Kendiliğinden dolan gruplara o türdeki uygulamaları ekler. Yöneticinin elle çıkardıkları girmez.
 * Arama, SMS, harita, banka ve sistem uygulamaları türü ne olursa olsun eklenmez.
 */
fun Policy.withAutoGroups(apps: Iterable<AppEntry>): Policy {
    if (groups.none { it.auto != null }) return this
    val byCategory = apps.filter { it.kind == AppKind.NORMAL && it.category != null }.groupBy({ it.category }, { it.packageName })
    return copy(
        groups = groups.map { group ->
            if (group.auto == null) group else group.copy(packages = group.packages + byCategory[group.auto].orEmpty() - group.excluded)
        },
    )
}
