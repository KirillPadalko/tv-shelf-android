package app.shelf.tv.ui

/** Склонение по числу: 1 фильм, 2 фильма, 5 фильмов, 21 фильм. */
fun ruPlural(n: Int, one: String, few: String, many: String): String {
  val m100 = n % 100
  val m10 = n % 10
  return when {
    m100 in 11..14 -> many
    m10 == 1 -> one
    m10 in 2..4 -> few
    else -> many
  }
}

fun filmsCount(n: Int): String = "$n ${ruPlural(n, "фильм", "фильма", "фильмов")}"

fun percent(progress: Float): String = "${(progress * 100).toInt()}%"
