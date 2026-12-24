package io.github.mrcan321.dijitalsaglik.core

private const val ADULT_AGE = 18
private const val OLDEST_AGE = 110

/** Yazım hatası değil, gerçekten bir doğum yılı olabilir mi? */
fun isBirthYear(year: Int, thisYear: Int): Boolean = year in thisYear - OLDEST_AGE..thisYear

/** Yalnızca yılı bilindiği için, doğum günü yıl sonunda olsa bile 18 yaşını doldurmuş olmalı. */
fun isSurelyAdult(birthYear: Int, thisYear: Int): Boolean = thisYear - birthYear > ADULT_AGE
