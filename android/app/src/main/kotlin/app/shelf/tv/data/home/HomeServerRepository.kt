package app.shelf.tv.data.home

import app.shelf.tv.domain.LibraryItem
import app.shelf.tv.domain.ShelfError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException

/** Доступ к библиотеке домашнего сервера. Адрес сервера берётся из настроек. */
interface HomeServerRepository {
  /** Адрес сервера или `null`, если не задан. */
  val serverUrl: StateFlow<String?>

  /** Последний успешно загруженный список (в памяти). Пуст, пока библиотека не загружена. */
  val library: StateFlow<List<LibraryItem>>

  suspend fun refreshLibrary(): Result<List<LibraryItem>>

  /** Проверяет, что сервер по адресу [url] отвечает (адрес уже нормализован). */
  suspend fun checkServer(url: String): Result<Unit>

  fun saveServerUrl(url: String?)

  /**
   * Проверяет, что сервер отдаёт файл по стримингу, и возвращает адрес потока для плеера. Ошибка
   * несёт понятный текст (файла нет, стриминг на сервере не реализован, нет связи).
   */
  suspend fun prepareStream(item: LibraryItem): Result<String>
}

class DefaultHomeServerRepository(
  private val settings: ServerSettings,
  private val apiFor: (String) -> HomeServerApi = { HomeServerApiFactory.create(it) },
) : HomeServerRepository {
  override val serverUrl: StateFlow<String?> = settings.serverUrl

  private val _library = MutableStateFlow<List<LibraryItem>>(emptyList())
  override val library: StateFlow<List<LibraryItem>> = _library.asStateFlow()

  private var cachedApi: Pair<String, HomeServerApi>? = null

  private fun api(url: String): HomeServerApi =
    cachedApi?.takeIf { it.first == url }?.second
      ?: apiFor(url).also { cachedApi = url to it }

  override suspend fun refreshLibrary(): Result<List<LibraryItem>> {
    val url = settings.serverUrl.value ?: return Result.failure(ShelfError.HomeServerNotConfigured())
    return call { api(url).library().map { it.toDomain() } }.onSuccess { _library.value = it }
  }

  override suspend fun checkServer(url: String): Result<Unit> = call { api(url).health(); Unit }

  override fun saveServerUrl(url: String?) {
    if (url != settings.serverUrl.value) _library.value = emptyList() // список прежнего сервера не нужен
    settings.setServerUrl(url)
  }

  override suspend fun prepareStream(item: LibraryItem): Result<String> {
    val url = settings.serverUrl.value ?: return Result.failure(ShelfError.HomeServerNotConfigured())
    val response =
      try {
        api(url).probeStream(item.id)
      } catch (e: CancellationException) {
        throw e
      } catch (e: HttpException) {
        return Result.failure(streamError(e.code()))
      } catch (e: IOException) {
        return Result.failure(unreachable())
      } catch (e: Exception) {
        return Result.failure(ShelfError.Unexpected(e.message ?: "Не удалось открыть поток"))
      }
    return if (response.isSuccessful) Result.success("$url/api/library/${item.id}/stream")
    else Result.failure(streamError(response.code()))
  }

  private fun streamError(code: Int): ShelfError =
    when (code) {
      404 -> ShelfError.Unexpected("Файл не найден на сервере. Возможно, его удалили.")
      405, 501 ->
        ShelfError.Unexpected("Сервер не умеет отдавать видео. Нужен эндпоинт стриминга (docs/home-server-streaming.md).")
      else -> ShelfError.Unexpected("Сервер вернул ошибку ($code) при открытии фильма")
    }

  private fun unreachable() =
    ShelfError.Network("Не удалось связаться с домашним сервером. Проверьте адрес и что телевизор в той же сети.")

  private suspend fun <T> call(block: suspend () -> T): Result<T> =
    try {
      Result.success(block())
    } catch (e: CancellationException) {
      throw e
    } catch (e: HttpException) {
      Result.failure(ShelfError.Unexpected("Сервер ответил ошибкой (${e.code()})"))
    } catch (e: IOException) {
      Result.failure(unreachable())
    } catch (e: SerializationException) {
      Result.failure(ShelfError.Unexpected("Это не похоже на домашний сервер: ответ непонятен"))
    } catch (e: Exception) {
      Result.failure(ShelfError.Unexpected(e.message ?: "Что-то пошло не так"))
    }
}

private fun LibraryItemDto.toDomain() =
  LibraryItem(
    id = id,
    title = title,
    fileName = fileName,
    sizeBytes = size,
    quality = quality?.takeIf { it.isNotBlank() },
    resolution = resolution?.takeIf { it.isNotBlank() },
    durationSeconds = duration?.takeIf { it > 0 },
  )
