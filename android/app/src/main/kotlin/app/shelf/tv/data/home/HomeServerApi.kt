package app.shelf.tv.data.home

import app.shelf.tv.data.api.ShelfJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

/**
 * Клиент домашнего медиа-сервера (docs/home-server-api.md): здесь используется только библиотека
 * и проверка связи. Поиск и очередь загрузок сервера приложением не используются.
 */
interface HomeServerApi {
  @GET("healthz") suspend fun health(): HealthDto

  @GET("api/library") suspend fun library(): List<LibraryItemDto>

  /** Проба стриминга: один байт из начала файла. Успех — любой 2xx. */
  @GET("api/library/{id}/stream")
  suspend fun probeStream(
    @Path("id") id: Int,
    @Header("Range") range: String = "bytes=0-0",
  ): Response<Unit>
}

@Serializable data class HealthDto(val ok: Boolean = false)

@Serializable
data class LibraryItemDto(
  val id: Int,
  val title: String = "",
  @SerialName("file_name") val fileName: String = "",
  val size: Long = 0,
  val quality: String? = null,
  val resolution: String? = null,
  val duration: Double? = null,
)

object HomeServerApiFactory {
  fun create(baseUrl: String, client: OkHttpClient? = null): HomeServerApi {
    val http =
      client
        ?: OkHttpClient.Builder()
          .connectTimeout(4, TimeUnit.SECONDS) // сервер в локальной сети: не отвечает — значит недоступен
          .readTimeout(15, TimeUnit.SECONDS)
          .build()
    return Retrofit.Builder()
      .baseUrl(baseUrl.trimEnd('/') + "/")
      .client(http)
      .addConverterFactory(ShelfJson.asConverterFactory("application/json; charset=UTF8".toMediaType()))
      .build()
      .create(HomeServerApi::class.java)
  }
}
