package io.github.mrcan321.dijitalsaglik

import io.github.mrcan321.dijitalsaglik.core.CoreJson
import io.github.mrcan321.dijitalsaglik.core.Deputy
import io.github.mrcan321.dijitalsaglik.core.EarnPolicy
import io.github.mrcan321.dijitalsaglik.core.Earned
import io.github.mrcan321.dijitalsaglik.core.GeoPoint
import io.github.mrcan321.dijitalsaglik.core.InstantBlock
import io.github.mrcan321.dijitalsaglik.core.InstantLock
import io.github.mrcan321.dijitalsaglik.core.InternetCut
import io.github.mrcan321.dijitalsaglik.core.LocationFix
import io.github.mrcan321.dijitalsaglik.core.Policy
import io.github.mrcan321.dijitalsaglik.core.Power
import io.github.mrcan321.dijitalsaglik.core.Presence
import io.github.mrcan321.dijitalsaglik.core.RemoteControl
import io.github.mrcan321.dijitalsaglik.core.RequestKind
import io.github.mrcan321.dijitalsaglik.core.RequestStatus
import io.github.mrcan321.dijitalsaglik.core.Sos
import io.github.mrcan321.dijitalsaglik.core.SupervisionRequest
import io.github.mrcan321.dijitalsaglik.core.TargetType
import io.github.mrcan321.dijitalsaglik.core.TimeTarget
import io.github.mrcan321.dijitalsaglik.core.UsageDay
import io.github.mrcan321.dijitalsaglik.core.UsageReport
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalStateTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private val noon = LocalDateTime.parse("2027-01-04T12:00").atZone(zone).toInstant()
    private val day = UsageDay.at(noon, 0, zone)
    private val phone = TimeTarget(TargetType.DEVICE)
    private val supervised = LocalState(managerUid = "ayse", policy = Policy(locationOn = true), consent = LocalState.CONSENT_LOCATION)

    private fun earned(id: String, minutes: Int) = Earned(id, "kural", "Matematik", phone, minutes, noon.toEpochMilli())

    @Test
    fun `paylasim bitince sunucudaki konum silinene kadar unutulmaz`() {
        val sharing = supervised.copy(locationStored = true)
        assertFalse(sharing.mustEraseLocation)
        assertTrue(sharing.copy(policy = Policy()).mustEraseLocation)
        assertTrue(sharing.afterRelease().mustEraseLocation)
        assertTrue(supervised.copy(policy = Policy(), lastFix = LocationFix(GeoPoint(41.0, 29.0), 10, 0)).mustEraseLocation)
        assertFalse(supervised.copy(policy = Policy()).mustEraseLocation)
    }

    @Test
    fun `koruma kalkinca suren komutlar yeniden eslesince geri gelmez`() {
        val control = RemoteControl(
            lock = InstantLock("k", 0, 0),
            blocks = listOf(InstantBlock("b", TimeTarget(TargetType.APP, "x"), "X", 0)),
            internetCut = InternetCut("i", 0),
        )
        val before = supervised.copy(
            control = control,
            presence = Presence(byArea = setOf("okul")),
            lastFix = LocationFix(GeoPoint(41.0, 29.0), 10, 0),
            sos = Sos("s", 0),
            deputies = listOf(Deputy("fatma", "Fatma", setOf(Power.LOCK), Long.MAX_VALUE)),
            siblings = mapOf("tablet" to "Tablet"),
            siblingReports = mapOf("tablet" to listOf(UsageReport(day.key, 0))),
        )
        val after = before.afterRelease()
        assertFalse(after.isSupervised)
        assertEquals(RemoteControl(), after.copy(released = false).activeControl)
        assertEquals(LocalState().run { listOf(presence, lastFix, sos, deputies, siblings, siblingReports) },
            after.run { listOf(presence, lastFix, sos, deputies, siblings, siblingReports) })

        // Yöneticinin çıkıştan sonra gönderdiği yeni kilit ise geçerlidir.
        val newLock = InstantLock("k2", 0, 0)
        assertEquals(newLock, after.copy(control = control.copy(lock = newLock)).activeControl.lock)
    }

    @Test
    fun `konum yalnizca yonetici actiysa ve kisi kabul ettiyse okunur`() {
        val there = supervised.copy(presence = Presence(byArea = setOf("okul")))
        assertTrue(there.sharesLocation)
        assertEquals(setOf("okul"), there.placeIds)
        listOf(
            there.copy(consent = LocalState.CONSENT_LOCATION - 1),
            there.copy(policy = Policy(locationOn = false)),
            there.copy(released = true),
            there.copy(managerUid = null),
        ).forEach {
            assertFalse(it.sharesLocation)
            assertEquals(emptySet(), it.placeIds)
        }
    }

    @Test
    fun `gunluk kazanma tavani cihazlar arasinda ortaktir`() {
        val state = supervised.copy(
            policy = Policy(earn = EarnPolicy(dailyCapMinutes = 30)),
            earned = listOf(earned("a", 15), earned("b", 15)),
        )
        assertEquals(30, state.earnedOn(day).sumOf { it.minutes })

        fun withTablet(minutes: Int, key: String = day.key) =
            state.copy(siblingReports = mapOf("tablet" to listOf(UsageReport(key, 0, earned = listOf(earned("t", minutes))))))
        assertEquals(20, withTablet(10).earnRules(day).dailyCapMinutes)
        assertEquals(20, withTablet(10).earnedOn(day).sumOf { it.minutes })
        assertEquals(0, withTablet(45).earnedOn(day).sumOf { it.minutes })
        // Dünkü kazanç bugünün tavanından düşmez.
        assertEquals(30, withTablet(10, key = "2027-01-03").earnedOn(day).sumOf { it.minutes })
    }

    @Test
    fun `onaylanan gorev de ayni tavana girer`() {
        val task = SupervisionRequest(
            "g", RequestKind.TASK, RequestStatus.APPROVED, noon.toEpochMilli(), label = "Oda", target = phone,
            ruleId = "oda", grantedMinutes = 20, decidedAtMillis = noon.toEpochMilli(),
        )
        val state = supervised.copy(policy = Policy(earn = EarnPolicy(dailyCapMinutes = 25)), earned = listOf(earned("a", 15)), requests = listOf(task))
        assertEquals(25, state.earnedOn(day).sumOf { it.minutes })
    }

    @Test
    fun `eski ve yeni surumun kaydi okunur`() {
        val text = CoreJson.encodeToString(LocalState.serializer(), supervised)
        assertEquals(supervised, CoreJson.decodeFromString(LocalState.serializer(), text))
        // İlk sürümün kaydında yeni alanlar yoktu; güncelleme sonrası koruma sürmeli.
        val old = CoreJson.decodeFromString(LocalState.serializer(), """{"managerUid":"ayse","managerName":"Ayşe","silinmis":1}""")
        assertTrue(old.isSupervised)
        assertFalse(old.sharesLocation)
    }
}
