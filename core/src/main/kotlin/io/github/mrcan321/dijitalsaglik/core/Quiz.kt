package io.github.mrcan321.dijitalsaglik.core

import java.util.Locale
import kotlin.random.Random

const val QUIZ_LENGTH = 10
const val WORD_CHOICES = 4

/** [choices] doluysa seçmeli, boşsa cevap yazılır. */
data class Question(val text: String, val answer: String, val choices: List<String> = emptyList()) {
    /** Yönetici birden çok doğru cevabı noktalı virgülle ayırabilir. */
    fun accepts(given: String): Boolean = given.isNotBlank() && answer.split(';').any { fold(it) == fold(given) }

    private fun fold(text: String): String = text.trim().replace('−', '-').replace(WHITESPACE, " ")
        // "INDIA" ile "india" ve "Isparta" ile "ısparta" aynı sayılsın.
        .lowercase(TURKISH).replace('ı', 'i')

    private companion object {
        val WHITESPACE = Regex("\\s+")
        val TURKISH: Locale = Locale.forLanguageTag("tr")
    }
}

/** On soruda en az sekiz doğru. */
fun passes(correct: Int, total: Int): Boolean = total > 0 && correct * 10 >= total * 8

object Quiz {
    val MATH_LEVELS = listOf("1-2. sınıf", "3-4. sınıf", "5-6. sınıf", "7. sınıf ve üstü")
    val WORD_LEVELS = listOf("Kolay", "Orta", "Zor")

    fun questions(rule: EarnRule, random: Random = Random.Default): List<Question> = when (rule.kind) {
        EarnKind.MATH -> generateSequence { math(rule.level, random) }.distinctBy { it.text }.take(QUIZ_LENGTH).toList()
        EarnKind.WORDS -> words(rule, random)
        EarnKind.OWN_QUESTIONS -> rule.items.shuffled(random).take(QUIZ_LENGTH).map { Question(it.question, it.answer) }
        EarnKind.TASK, EarnKind.STEPS -> emptyList()
    }

    fun wordsOf(rule: EarnRule): List<QuizItem> =
        (rule.items + EnglishWords.level(rule.level)).distinctBy { it.question.lowercase() }.distinctBy { it.answer.lowercase() }

    private fun words(rule: EarnRule, random: Random): List<Question> {
        val pool = wordsOf(rule)
        // Yöneticinin kelimeleri hazır listede kaybolmasın: varsa turun yarısı onlardan.
        val own = rule.items.filter { it in pool }.shuffled(random).take(QUIZ_LENGTH / 2)
        val asked = (own + (pool - own.toSet()).shuffled(random)).take(QUIZ_LENGTH).shuffled(random)
        return asked.map { word ->
            val toTurkish = random.nextBoolean()
            fun side(item: QuizItem) = if (toTurkish) item.answer else item.question
            val wrong = (pool - word).shuffled(random).take(WORD_CHOICES - 1).map(::side)
            Question(if (toTurkish) word.question else word.answer, side(word), (wrong + side(word)).shuffled(random))
        }
    }

    private fun math(level: Int, random: Random): Question {
        fun number(range: IntRange) = random.nextInt(range.first, range.last + 1)
        fun sum(max: Int): Question {
            val a = number(max / 10..max)
            val b = number(1..max)
            return if (random.nextBoolean()) Question("$a + $b", "${a + b}") else maxOf(a, b).let { big -> minOf(a, b).let { Question("$big − $it", "${big - it}") } }
        }
        fun times(a: IntRange, b: IntRange): Question {
            val x = number(a)
            val y = number(b)
            return if (random.nextBoolean()) Question("$x × $y", "${x * y}") else Question("${x * y} ÷ $x", "$y")
        }
        return when (level) {
            1 -> sum(20)
            2 -> if (random.nextInt(3) == 0) sum(100) else times(2..10, 2..10)
            3 -> when (random.nextInt(3)) {
                0 -> sum(1000)
                1 -> times(11..50, 3..9)
                else -> {
                    val (a, b, c) = Triple(number(5..60), number(2..12), number(2..12))
                    Question("$a + $b × $c", "${a + b * c}")
                }
            }
            else -> when (random.nextInt(4)) {
                0 -> {
                    val percent = number(1..19) * 5
                    val whole = number(1..25) * 20
                    Question("$whole sayısının %$percent kadarı kaçtır?", "${whole * percent / 100}")
                }
                1 -> {
                    val (a, x, b) = Triple(number(2..12), number(-12..12), number(1..40))
                    Question("${a}x + $b = ${a * x + b}, x kaçtır?", "$x")
                }
                2 -> number(-40..40).let { a -> number(1..60).let { b -> Question("$a − $b".replace("-", "−"), "${a - b}") } }
                else -> number(4..25).let { Question("$it²", "${it * it}") }
            }
        }
    }
}
