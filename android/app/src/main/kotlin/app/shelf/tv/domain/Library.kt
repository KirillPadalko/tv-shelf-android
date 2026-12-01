package app.shelf.tv.domain

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.abs
import kotlin.math.min

/** Фильм из библиотеки домашнего сервера (файл, который уже лежит на сервере). */
data class LibraryItem(
  val id: Int,
  /** Заголовок как на сервере: «Интерстеллар (2014) [1080p] BDRip 1080p». */
  val title: String,
  val fileName: String,
  val sizeBytes: Long,
  val quality: String?,
  /** «1920x1080». */
  val resolution: String?,
  val durationSeconds: Double?,
) {
  private val parsed: ParsedTitle get() = parseLibraryTitle(title.ifBlank { fileName })

  /** Название без года, качества и служебных пометок. */
  val displayTitle: String get() = parsed.name.ifBlank { title.ifBlank { fileName } }
  val year: Int? get() = parsed.year

  /** Высота кадра в пикселях, если известна. */
  val height: Int? get() = resolution?.substringAfter('x', "")?.trim()?.toIntOrNull()
}

data class ParsedTitle(val name: String, val year: Int?)

private val YEAR_IN_PARENS = Regex("""\((\d{4})\)""")
private val BARE_YEAR = Regex("""(?<!\d)((?:19|20)\d{2})(?!\d)""")

/**
 * Достаёт название и год из заголовка раздачи: «Интерстеллар (2014) [4K] BDRip» → («Интерстеллар», 2014);
 * из имени файла «Interstellar.2014.1080p.mkv» → («Interstellar», 2014).
 */
fun parseLibraryTitle(raw: String): ParsedTitle {
  val parens = YEAR_IN_PARENS.find(raw)
  val bracket = raw.indexOf('[').takeIf { it >= 0 }
  if (parens != null) {
    val cut = listOfNotNull(parens.range.first, bracket).min()
    return ParsedTitle(raw.substring(0, cut).trimTitle(), parens.groupValues[1].toInt())
  }
  val spaced = raw.substringBeforeLast('.', raw).replace('.', ' ').replace('_', ' ')
  val bare = BARE_YEAR.find(spaced)
  if (bare != null && bare.range.first > 0) {
    return ParsedTitle(spaced.substring(0, bare.range.first).trimTitle(), bare.groupValues[1].toInt())
  }
  val cut = bracket ?: raw.length
  return ParsedTitle(raw.substring(0, cut).trimTitle(), null)
}

private fun String.trimTitle() = trim().trimEnd('-', '.', '(', ' ')

object LibraryMatcher {
  /** Строка для сравнения: регистр, «ё»/«е» и знаки препинания не важны. */
  fun normalize(s: String): String =
    s.lowercase().replace('ё', 'е').filter { it.isLetterOrDigit() }

  /**
   * Ищет фильм в библиотеке по названию (русскому или оригинальному) и году (±1 год: дата выхода и
   * год раздачи иногда расходятся). Из нескольких версий берёт ту, что лучше играется на ТВ:
   * высокое разрешение, но не выше 1080p, при равенстве — меньший файл.
   */
  fun find(library: List<LibraryItem>, titles: List<String>, year: Int?): LibraryItem? {
    val wanted = titles.map(::normalize).filter { it.isNotEmpty() }.toSet()
    if (wanted.isEmpty()) return null
    return library
      .filter { item ->
        val itemYear = item.year
        normalize(item.displayTitle) in wanted &&
          (year == null || itemYear == null || abs(year - itemYear) <= 1)
      }
      .maxWithOrNull(compareBy<LibraryItem>({ min(it.height ?: 0, 1080) }, { -it.sizeBytes }))
  }
}

/**
 * Приводит введённый пользователем адрес к виду `http://host:port` (без завершающего «/»).
 * `null` — адрес непригоден.
 */
fun normalizeServerUrl(input: String): String? {
  val text = input.trim()
  if (text.isEmpty()) return null
  val withScheme = if ("://" in text) text else "http://$text"
  val url = withScheme.toHttpUrlOrNull() ?: return null
  if (url.scheme != "http" && url.scheme != "https") return null
  val path = url.encodedPath.trimEnd('/')
  val port = if (url.port == HTTP_DEFAULT[url.scheme]) "" else ":${url.port}"
  return "${url.scheme}://${url.host.let { if (':' in it) "[$it]" else it }}$port$path"
}

private val HTTP_DEFAULT = mapOf("http" to 80, "https" to 443)
