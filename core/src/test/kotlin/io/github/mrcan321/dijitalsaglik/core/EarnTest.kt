package io.github.mrcan321.dijitalsaglik.core

import java.time.Instant
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EarnTest {
    private val noon = at(MON, "12:00")
    private val day = UsageDay.at(noon, 0, IST)
    private val phone = TimeTarget(TargetType.DEVICE)
    private val math = EarnRule("m", EarnKind.MATH, "Matematik", 10)
    private val tidy = EarnRule("t", EarnKind.TASK, "Oda toplama", 20)
    private val steps = EarnRule("s", EarnKind.STEPS, "Yürüyüş", 10, stepsPerReward = 2000)

    private fun earned(id: String, minutes: Int, at: Instant = noon, target: TimeTarget = phone, rule: String = "m") =
        Earned(id, rule, "Matematik", target, minutes, at.toEpochMilli())

    private fun task(status: RequestStatus, created: Instant = noon, decided: Instant? = null, minutes: Int? = null) = SupervisionRequest(
        "g1", RequestKind.TASK, status, created.toEpochMilli(), label = "Oda toplama", target = phone, ruleId = "t",
        grantedMinutes = minutes, decidedAtMillis = decided?.toEpochMilli(),
    )

    @Test
    fun `tavani asan kazanc sayilmaz`() {
        val all = listOf(earned("c", 30, at(MON, "11:00")), earned("a", 30, at(MON, "09:00")), earned("b", 10, at(MON, "13:00")))
        assertEquals(listOf("a" to 30, "c" to 15), all.within(day, 45).map { it.id to it.minutes })
        assertEquals(emptyList(), all.within(day, 0))
    }

    @Test
    fun `kazanilan sure ertesi gune kalmaz`() {
        val yesterday = earned("a", 30, at(MON, "20:00").minusSeconds(1 * 86_400L))
        assertEquals(emptyList(), listOf(yesterday).within(day, 45))
        // Sıfırlama saatinden önce gün hâlâ dündür.
        val lateDay = UsageDay.at(at(MON, "02:00"), 4 * 60, IST)
        assertEquals(1, listOf(yesterday).within(lateDay, 45).size)
    }

    @Test
    fun `kazanilan sure toplam siniri acar`() {
        val policy = Policy(totalLimit = WeekLimit.everyDay(60))
        val used = listOf(UsageInterval(INSTA, at(MON, "10:00").toEpochMilli(), at(MON, "11:00").toEpochMilli()))
        fun insta(earned: List<Earned>, consumed: Map<String, Long> = emptyMap()) =
            RuleEngine.evaluate(noon, IST, policy, APPS, used, earned.within(day, 45).earnedGrants(), consumed)

        assertTrue(insta(emptyList()).decisions.getValue(INSTA).blocked)
        val open = insta(listOf(earned("a", 10)))
        assertFalse(open.decisions.getValue(INSTA).blocked)
        assertEquals(10 * MILLIS_PER_MINUTE, open.decisions.getValue(INSTA).remainingMillis)
        assertEquals(mapOf(phone to 10 * MILLIS_PER_MINUTE), open.grantMillisLeft)

        val finished = insta(listOf(earned("a", 10)), mapOf("kazanc-a" to 10 * MILLIS_PER_MINUTE))
        assertTrue(finished.decisions.getValue(INSTA).blocked)
        assertEquals(emptyMap(), finished.grantMillisLeft)
    }

    @Test
    fun `telefona kazanilan sure uygulama sinirini asmaz ama uygulamaya kazanilan asar`() {
        val policy = Policy(appLimits = mapOf(INSTA to WeekLimit.everyDay(0)))
        fun blocked(target: TimeTarget) =
            RuleEngine.evaluate(noon, IST, policy, APPS, emptyList(), listOf(earned("a", 10, target = target)).earnedGrants())
                .decisions.getValue(INSTA).blocked
        assertTrue(blocked(phone))
        assertFalse(blocked(TimeTarget(TargetType.APP, INSTA)))
    }

    @Test
    fun `kazanilan sure saat kilidini asmaz, yoneticinin verdigi asar`() {
        val policy = Policy(windows = listOf(TimeWindow("w", "Ders", (1..7).toSet(), 9 * 60, 17 * 60)))
        fun blocked(grant: Grant) = RuleEngine.evaluate(noon, IST, policy, APPS, emptyList(), listOf(grant)).decisions.getValue(INSTA).blocked
        val grant = listOf(earned("a", 10)).earnedGrants().single()
        assertTrue(blocked(grant))
        assertFalse(blocked(grant.copy(source = GrantSource.MANAGER)))
    }

    @Test
    fun `gorev suresi onaylandigi gune yazilir`() {
        val yesterday = at(MON, "20:00").minusSeconds(1 * 86_400L)
        assertEquals(emptyList(), listOf(task(RequestStatus.PENDING, yesterday)).earnedTasks())
        assertEquals(emptyList(), listOf(task(RequestStatus.DENIED, yesterday, noon)).earnedTasks())
        val approved = listOf(task(RequestStatus.APPROVED, yesterday, noon, 25))
        assertEquals(listOf(25), approved.earnedTasks().within(day, 45).map { it.minutes })
        // Görev onayı ek süre isteği değildir: iki kez sayılmaz ve cevapsız kalınca kendiliğinden açılmaz.
        assertEquals(emptyList(), approved.grantsFor(day))
        assertFalse(RequestKind.TASK.isExtra)
    }

    @Test
    fun `gorev gunde bir kez yapilir`() {
        val policy = EarnPolicy(rules = listOf(tidy))
        fun block(vararg requests: SupervisionRequest, rule: EarnRule = tidy, earned: List<Earned> = emptyList()) =
            policy.blockFor(rule, day, earned, requests.toList())
        assertNull(block())
        assertEquals(EarnBlock.WAITING_FOR_MANAGER, block(task(RequestStatus.PENDING, at(MON, "10:00").minusSeconds(2 * 86_400L))))
        assertEquals(EarnBlock.DONE_TODAY, block(task(RequestStatus.APPROVED, noon, noon, 20)))
        assertNull(block(task(RequestStatus.DENIED, noon, noon)))
        // Dün yapılıp bugün onaylanan görev bugün yeniden yapılabilir.
        assertNull(block(task(RequestStatus.APPROVED, at(MON, "20:00").minusSeconds(1 * 86_400L), noon, 20)))
        assertEquals(EarnBlock.NOT_TODAY, block(rule = tidy.copy(days = setOf(6, 7))))
        assertEquals(EarnBlock.CAP_REACHED, block(earned = listOf(earned("a", 45))))
    }

    @Test
    fun `az sorulu liste gunde sinirli kez cozulur`() {
        val policy = EarnPolicy(dailyCapMinutes = 120)
        fun rule(questions: Int) = EarnRule("o", EarnKind.OWN_QUESTIONS, "Sınav", 10, items = List(questions) { QuizItem("s$it", "c$it") })
        val once = listOf(earned("a", 10, rule = "o"))
        assertEquals(EarnBlock.NOT_ENOUGH_ITEMS, policy.blockFor(rule(0), day, emptyList(), emptyList()))
        assertNull(policy.blockFor(rule(3), day, emptyList(), emptyList()))
        assertEquals(EarnBlock.DONE_TODAY, policy.blockFor(rule(10), day, once, emptyList()))
        assertNull(policy.blockFor(rule(11), day, once, emptyList()))
        assertNull(policy.blockFor(math, day, List(5) { earned("m$it", 10) }, emptyList()))
    }

    @Test
    fun `adimlar gunluk toplanir`() {
        var count = StepCount().next("d1", 5000)
        assertEquals(0, count.steps, "sayaç ilk okunduğunda önceki adımlar sayılmaz")
        count = count.next("d1", 6500)
        assertEquals(1500, count.steps)
        count = count.next("d1", 300)
        assertEquals(1800, count.steps, "telefon yeniden başlayınca sayaç sıfırdan başlar")
        count = count.next("d2", 400)
        assertEquals(100, count.steps)
    }

    @Test
    fun `her adim hedefi bir kez odul verir`() {
        val policy = EarnPolicy(dailyCapMinutes = 25, rules = listOf(steps, math))
        fun rewards(count: Int, known: List<Earned> = emptyList()) = policy.stepRewards(StepCount(day.key, count), day, known, 0)
        assertEquals(emptyList(), rewards(1999))
        val two = rewards(4100)
        assertEquals(listOf("adim-s-${day.key}-1", "adim-s-${day.key}-2"), two.map { it.id })
        assertEquals(emptyList(), rewards(4100, two))
        assertEquals(1, rewards(6000, two).size)
        assertEquals(3, rewards(1_000_000).size, "tavanı aşacak kadar ödül yazılmaz")
        assertEquals(emptyList(), policy.copy(rules = listOf(steps.copy(stepsPerReward = 0))).stepRewards(StepCount(day.key, 9000), day, emptyList(), 0))
        assertEquals(emptyList(), policy.stepRewards(StepCount("dün", 9000), day, emptyList(), 0), "dünün sayımı bugün ödül vermez")
    }

    @Test
    fun `matematik sorularinin cevabi dogru`() {
        val random = Random(1)
        repeat(400) { round ->
            val questions = Quiz.questions(math.copy(level = round % 4 + 1), random)
            assertEquals(QUIZ_LENGTH, questions.map { it.text }.toSet().size)
            questions.forEach { q ->
                val numbers = Regex("[−-]?\\d+").findAll(q.text.replace(" − ", " ~ ")).map { it.value.replace('−', '-').toInt() }.toList()
                val answer = q.answer.toInt()
                val expected = when {
                    q.text.contains("%") -> numbers[0] * numbers[1] / 100
                    q.text.contains("x kaçtır") -> { assertEquals(numbers[2], numbers[0] * answer + numbers[1]); answer }
                    q.text.contains("²") -> numbers[0] * numbers[0]
                    q.text.contains("×") && q.text.contains("+") -> numbers[0] + numbers[1] * numbers[2]
                    q.text.contains("×") -> numbers[0] * numbers[1]
                    q.text.contains("÷") -> { assertEquals(0, numbers[0] % numbers[1]); numbers[0] / numbers[1] }
                    q.text.contains("+") -> numbers[0] + numbers[1]
                    else -> numbers[0] - numbers[1]
                }
                assertEquals(expected, answer, q.text)
                if (round % 4 < 3) assertTrue(answer >= 0, q.text)
            }
        }
    }

    @Test
    fun `kelime sorularinda tek dogru sik var`() {
        val own = listOf(QuizItem("photosynthesis", "fotosentez"), QuizItem("cell", "hücre"))
        (0..3).forEach { level ->
            val rule = EarnRule("w", EarnKind.WORDS, "Kelime", 10, level = level, items = if (level == 0) own + QuizItem("leaf", "yaprak") + QuizItem("root", "kök") else own)
            repeat(100) { seed ->
                val questions = Quiz.questions(rule, Random(seed))
                assertEquals(if (level == 0) 4 else QUIZ_LENGTH, questions.size)
                questions.forEach {
                    assertEquals(WORD_CHOICES, it.choices.toSet().size, "$it")
                    assertEquals(1, it.choices.count(it::accepts), "$it")
                }
                assertTrue(questions.any { q -> q.text == "photosynthesis" || q.answer == "photosynthesis" }, "yöneticinin kelimesi sorulur")
            }
        }
        assertEquals(EarnBlock.NOT_ENOUGH_ITEMS, EarnPolicy().blockFor(EarnRule("w", EarnKind.WORDS, "", 5, level = 0, items = own), day, emptyList(), emptyList()))
    }

    @Test
    fun `dogru sik hep ayni sirada degil`() {
        val rule = EarnRule("w", EarnKind.WORDS, "Kelime", 10)
        val places = (1..100).flatMap { seed -> Quiz.questions(rule, Random(seed)).map { it.choices.indexOf(it.answer) } }
        (0 until 4).forEach { place -> assertTrue(places.count { it == place } in 200..300, "$place. sıra") }
    }

    @Test
    fun `hazir kelime listelerinde tekrar yok`() {
        (1..3).forEach { level ->
            val words = EnglishWords.level(level)
            assertTrue(words.size >= 50, "$level: ${words.size}")
            assertEquals(emptyList(), words.groupBy { it.question }.filter { it.value.size > 1 }.keys.toList())
            assertEquals(emptyList(), words.groupBy { it.answer }.filter { it.value.size > 1 }.keys.toList())
            assertTrue(words.none { it.question.isBlank() || it.answer.isBlank() || '\n' in it.question + it.answer })
        }
    }

    @Test
    fun `yazilan cevap esnek karsilastirilir`() {
        val capital = Question("Türkiye'nin başkenti?", "Ankara; ankara şehri")
        listOf("ankara", " ANKARA ", "Ankara  Şehri").forEach { assertTrue(capital.accepts(it), it) }
        listOf("", " ", "istanbul").forEach { assertFalse(capital.accepts(it), it) }
        assertTrue(Question("", "Isparta").accepts("ısparta"))
        assertTrue(Question("", "INDIA").accepts("india"))
        assertTrue(Question("", "İzmir").accepts("izmir"))
        assertTrue(Question("", "-7").accepts("−7"))
    }

    @Test
    fun `on soruda sekiz dogru yeter`() {
        assertTrue(passes(8, 10))
        assertFalse(passes(7, 10))
        assertTrue(passes(3, 3))
        assertFalse(passes(2, 3))
        assertFalse(passes(0, 0))
    }

    @Test
    fun `kural degisikligi okunur`() {
        val old = Policy(earn = EarnPolicy(rules = listOf(math, tidy)))
        val new = Policy(earn = EarnPolicy(dailyCapMinutes = 60, rules = listOf(math.copy(minutes = 15, target = TimeTarget(TargetType.APP, INSTA)), steps)))
        assertEquals(
            listOf(
                "Matematik: 1-2. sınıf, 10 dk, telefonun tamamı → 1-2. sınıf, 15 dk, Instagram",
                "Artık süre kazandırmaz: Oda toplama",
                "Süre kazandıran: Yürüyüş, her 2000 adım, 10 dk, telefonun tamamı",
                "Günde kazanılabilecek en çok süre: 45 dk → 1 sa",
            ),
            describePolicyChanges(old, new) { "Instagram" },
        )
    }
}
