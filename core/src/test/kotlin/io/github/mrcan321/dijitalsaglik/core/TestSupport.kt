package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

val IST: ZoneId = ZoneId.of("Europe/Istanbul")

/** 2027-01-04 pazartesidir; testlerde haftanın günleri bu haftadan alınır. */
const val MON = "2027-01-04"
const val TUE = "2027-01-05"
const val FRI = "2027-01-08"
const val SAT = "2027-01-09"
const val SUN = "2027-01-10"

fun at(date: String, time: String): Instant = LocalDateTime.parse("${date}T$time").atZone(IST).toInstant()

fun used(pkg: String, from: Instant, minutes: Int) =
    UsageInterval(pkg, from.toEpochMilli(), from.toEpochMilli() + minutes * MILLIS_PER_MINUTE)

fun minutes(value: Int): Long = value * MILLIS_PER_MINUTE

const val INSTA = "com.instagram.android"
const val TIKTOK = "com.zhiliaoapp.musically"
const val WHATSAPP = "com.whatsapp"
const val MAPS = "com.google.android.apps.maps"
const val BANK = "com.pozitron.iscep"
const val SMS = "com.google.android.apps.messaging"
const val LAUNCHER = "com.android.launcher3"
const val GAME = "com.ornek.oyun"

val APPS = listOf(
    AppEntry(INSTA),
    AppEntry(TIKTOK),
    AppEntry(WHATSAPP),
    AppEntry(MAPS, AppKind.MAPS),
    AppEntry(BANK, AppKind.BANK),
    AppEntry(SMS, AppKind.PHONE),
    AppEntry(LAUNCHER, AppKind.CORE),
)
val SOCIAL = AppGroup("sosyal", "Sosyal medya", setOf(INSTA, TIKTOK), WeekLimit.everyDay(60))
val NIGHT = TimeWindow("gece", "Gece", (1..7).toSet(), startMinute = 23 * 60, endMinute = 7 * 60)
