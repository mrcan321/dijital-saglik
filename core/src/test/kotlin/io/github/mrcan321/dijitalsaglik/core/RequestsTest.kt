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
        autoGrantCandidate(now, policy, RuleEngine.evaluate(now, IST, policy, APPS, emptyList()), requests, lastDay)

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
        assertEquals(listOf(request), listOf(request).staleExtraTime(UsageDay.at(at(TUE, "15:00"), 0, IST)))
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
}
