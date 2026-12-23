package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class RequestsTest {
    private val policy = Policy(
        appLimits = mapOf(INSTA to WeekLimit.everyDay(30)),
        windows = listOf(NIGHT),
        noAnswerWaitMinutes = 20,
    )
    private val asked = at(MON, "15:00")
    private val request = SupervisionRequest(
        id = "r1",
        kind = RequestKind.EXTRA_TIME,
        createdAtMillis = asked.toEpochMilli(),
        reason = "Ödev grubu",
        label = "Instagram",
        target = TimeTarget(TargetType.APP, INSTA),
        requestedMinutes = 30,
    )

    private fun candidate(now: Instant, requests: List<SupervisionRequest>, lastDay: String? = null) =
        autoGrantCandidate(now, RuleEngine.evaluate(now, IST, policy, APPS, emptyList()), requests, lastDay)

    @Test
    fun `cevap beklenen sure dolmadan otomatik sure acilmaz`() {
        assertNull(candidate(at(MON, "15:19"), listOf(request)))
        assertEquals("r1", candidate(at(MON, "15:20"), listOf(request))?.id)
    }

    @Test
    fun `otomatik sure gunde bir kez acilir`() {
        val first = request.copy(autoGrantedAtMillis = at(MON, "15:20").toEpochMilli())
        val second = request.copy(id = "r2", createdAtMillis = at(MON, "17:00").toEpochMilli())
        assertNull(candidate(at(MON, "18:00"), listOf(first, second)))
        assertNull(candidate(at(MON, "18:00"), listOf(second), lastDay = MON))
        val tomorrow = request.copy(id = "r3", createdAtMillis = at(TUE, "15:00").toEpochMilli())
        assertNotNull(candidate(at(TUE, "16:00"), listOf(first, tomorrow), lastDay = MON))
    }

    @Test
    fun `cevaplanmis istek icin otomatik sure acilmaz`() {
        assertNull(candidate(at(MON, "16:00"), listOf(request.copy(status = RequestStatus.DENIED))))
    }

    @Test
    fun `gece kilidinde otomatik sure acilmaz`() {
        val late = request.copy(createdAtMillis = at(MON, "22:50").toEpochMilli())
        assertNull(candidate(at(MON, "23:20"), listOf(late)))
    }

    @Test
    fun `dunden kalan istek icin otomatik sure acilmaz`() {
        assertNull(candidate(at(TUE, "15:00"), listOf(request)))
        assertEquals(listOf(request), listOf(request).staleExtras(UsageDay.at(at(TUE, "15:00"), 0, IST)))
    }

    @Test
    fun `yoneticinin verdigi sure istenenden farkli olabilir`() {
        val approved = request.copy(
            status = RequestStatus.APPROVED,
            grantedMinutes = 10,
            decidedAtMillis = at(MON, "15:30").toEpochMilli(),
            autoGrantedAtMillis = at(MON, "15:20").toEpochMilli(),
        )
        val grants = listOf(approved).grantsFor(UsageDay.at(at(MON, "16:00"), 0, IST))
        assertEquals(listOf(5 to GrantSource.AUTO, 10 to GrantSource.MANAGER), grants.map { it.minutes to it.source })
        assertEquals(emptyList(), listOf(approved).grantsFor(UsageDay.at(at(TUE, "16:00"), 0, IST)))
    }

    @Test
    fun `gece yarisindan sonra onaylanan istek yeni gune yazilir`() {
        val approved = request.copy(
            status = RequestStatus.APPROVED,
            createdAtMillis = at(MON, "23:55").toEpochMilli(),
            grantedMinutes = 15,
            decidedAtMillis = at(TUE, "00:02").toEpochMilli(),
        )
        assertEquals(1, listOf(approved).grantsFor(UsageDay.at(at(TUE, "00:03"), 0, IST)).size)
    }

    @Test
    fun `reddedilen istek sure vermez`() {
        val denied = request.copy(status = RequestStatus.DENIED, grantedMinutes = 10, decidedAtMillis = asked.toEpochMilli())
        assertEquals(emptyList(), listOf(denied).grantsFor(UsageDay.at(asked, 0, IST)))
    }

    @Test
    fun `kapali tutulan uygulama icin otomatik sure acilmaz`() {
        val now = at(MON, "16:00")
        val school = Place("okul", "Okul")
        val evening = TimeWindow("aksam", "Akşam", EVERY_DAY, 15 * 60, 18 * 60, wholePhone = false, groupIds = setOf(SOCIAL.id))
        val base = policy.copy(groups = listOf(SOCIAL))
        val app = TimeTarget(TargetType.APP, INSTA)
        val group = TimeTarget(TargetType.GROUP, SOCIAL.id)
        val phone = TimeTarget(TargetType.DEVICE)

        fun opens(target: TimeTarget, rules: Policy, block: TimeTarget? = null): Boolean {
            val control = RemoteControl(blocks = listOfNotNull(block?.let { InstantBlock("b", it, "", asked.toEpochMilli()) }))
            val evaluation = RuleEngine.evaluate(now, IST, rules, APPS, emptyList(), control = control, placeIds = setOf("okul"))
            return autoGrantCandidate(now, evaluation, listOf(request.copy(target = target)), null) != null
        }
        for (target in listOf(app, group, phone)) assertEquals(true, opens(target, base), "$target")

        val byWindow = base.copy(windows = listOf(evening))
        assertEquals(listOf(false, false, true), listOf(app, group, phone).map { opens(it, byWindow) })
        val byPlace = base.copy(places = listOf(school.copy(closedGroups = setOf(SOCIAL.id))))
        assertEquals(listOf(false, false, true), listOf(app, group, phone).map { opens(it, byPlace) })
        val appAtPlace = base.copy(places = listOf(school.copy(closedApps = setOf(INSTA))))
        assertEquals(listOf(false, true, true), listOf(app, group, phone).map { opens(it, appAtPlace) })
        val lockedPlace = base.copy(places = listOf(school.copy(lockPhone = true)))
        assertEquals(listOf(false, false, false), listOf(app, group, phone).map { opens(it, lockedPlace) })
        assertEquals(listOf(false, false, true), listOf(app, group, phone).map { opens(it, base, block = group) })
        assertEquals(listOf(false, true, true), listOf(app, group, phone).map { opens(it, base, block = app) })
        val morningOnly = base.copy(appHours = mapOf(INSTA to listOf(Hours(8 * 60, 9 * 60))))
        assertEquals(listOf(false, true, true), listOf(app, group, phone).map { opens(it, morningOnly) })
    }
}
