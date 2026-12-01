package app.shelf.tv.ui

import kotlin.math.roundToInt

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

/** «2,7 ГБ» / «850 МБ». */
fun formatSize(bytes: Long): String {
  val gb = bytes / 1_073_741_824.0
  return if (gb >= 1) "${"%.1f".format(java.util.Locale.US, gb).replace('.', ',')} ГБ"
  else "${(bytes / 1_048_576.0).roundToInt()} МБ"
}

/** «2 ч 49 мин» / «45 мин». */
fun formatDuration(seconds: Double): String {
  val minutes = (seconds / 60).roundToInt()
  val h = minutes / 60
  val m = minutes % 60
  return if (h > 0) "$h ч $m мин" else "$m мин"
}
