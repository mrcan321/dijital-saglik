package io.github.mrcan321.dijitalsaglik.core

/**
 * Hazır başlangıç kuralları. Bir şablon yalnızca kendi alanlarını değiştirir: yöneticinin eklediği gruplar, saat
 * kilitleri, yerler ve uygulama seçimleri kalır. Başka şablona geçince öncekinin saat kilitleri silinir.
 */
enum class Template(val title: String, val hint: String) {
    CHILD("12 yaş altı", "Kısa süreler, erken gece kilidi, sosyal medya kapalı, site filtresi açık."),
    TEEN("Ergen", "Orta süreler, 23.00'te gece kilidi, sosyal medya ve oyun sınırlı."),
    EXAM("Sınav haftası", "Oyun kapalı, sosyal medya 20 dakika, akşam ders saati."),
}

private const val PREFIX = "sablon-"
private val WEEKEND = setOf(6, 7)

private fun week(weekday: Int?, weekend: Int?) = WeekLimit(EVERY_DAY.map { if (it in WEEKEND) weekend else weekday })

private fun night(start: Int, end: Int = 7 * 60) = TimeWindow("${PREFIX}gece", "Gece", EVERY_DAY, start, end, quiet = true)

fun Policy.with(template: Template): Policy = when (template) {
    Template.CHILD -> withPreset(
        total = week(60, 120),
        limits = mapOf(AppCategory.GAME to week(30, 60), AppCategory.VIDEO to week(30, 60), AppCategory.SOCIAL to week(0, 0)),
        locks = listOf(night(20 * 60 + 30)),
        breaks = BreakRule(30, 10),
    ).copy(web = web.copy(adultFilter = true, safeSearch = true))
    Template.TEEN -> withPreset(
        total = week(150, 240),
        limits = mapOf(AppCategory.SOCIAL to week(60, 90), AppCategory.GAME to week(60, 120)),
        locks = listOf(night(23 * 60)),
        breaks = BreakRule(45, 5),
    ).copy(web = web.copy(adultFilter = true), grayHours = Hours(22 * 60, 23 * 60))
    Template.EXAM -> withPreset(
        total = week(90, 90),
        limits = mapOf(AppCategory.SOCIAL to week(20, 20), AppCategory.GAME to week(0, 0), AppCategory.VIDEO to week(30, 30)),
        locks = listOf(
            TimeWindow("${PREFIX}ders", "Ders", (1..5).toSet(), 17 * 60, 20 * 60, quiet = true),
            night(22 * 60 + 30),
        ),
        breaks = BreakRule(45, 10),
    )
}

private fun Policy.withPreset(
    total: WeekLimit,
    limits: Map<AppCategory, WeekLimit>,
    locks: List<TimeWindow>,
    breaks: BreakRule,
): Policy {
    // Kendiliğinden dolan grup zaten varsa ikincisi açılmaz; yoksa aynı uygulama iki gruba birden girerdi.
    val kept = groups.map { group ->
        val limit = limits[group.auto]
        when {
            limit != null -> group.copy(limit = limit)
            group.id.startsWith(PREFIX) -> group.copy(limit = WeekLimit.NONE)
            else -> group
        }
    }
    val added = (limits.keys - kept.mapNotNullTo(HashSet()) { it.auto })
        .map { AppGroup("$PREFIX${it.name}", it.title, limit = limits.getValue(it), auto = it) }
    return copy(
        totalLimit = total,
        groups = kept + added,
        windows = windows.filterNot { it.id.startsWith(PREFIX) } + locks,
        breaks = breaks,
    )
}
