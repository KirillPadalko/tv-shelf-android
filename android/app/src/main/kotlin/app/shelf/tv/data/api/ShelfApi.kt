package app.shelf.tv.data.api

import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

interface ShelfApi {
  @GET("api/v1/collections")
  suspend fun collections(
    @Query("limit") limit: Int = 100,
    @Query("cursor") cursor: String? = null,
  ): PageDto<CollectionSummaryDto>

  @GET("api/v1/collections/{id}")
  suspend fun collection(@Path("id") id: String): CollectionDetailDto

  @PATCH("api/v1/collections/{id}")
  suspend fun patchCollection(@Path("id") id: String, @Body body: CollectionPatchDto): CollectionDetailDto

  @DELETE("api/v1/collections/{id}")
  suspend fun deleteCollection(@Path("id") id: String)

  @POST("api/v1/collections/reorder")
  suspend fun reorderCollections(@Body body: ReorderDto)

  @PATCH("api/v1/collections/{cid}/items/{iid}")
  suspend fun patchItem(
    @Path("cid") collectionId: String,
    @Path("iid") itemId: String,
    @Body body: ItemPatchDto,
  ): ItemDto

  @DELETE("api/v1/collections/{cid}/items/{iid}")
  suspend fun excludeItem(@Path("cid") collectionId: String, @Path("iid") itemId: String)

  @POST("api/v1/collections/{cid}/items/reorder")
  suspend fun reorderItems(@Path("cid") collectionId: String, @Body body: ReorderDto)

  @POST("api/v1/generations")
  suspend fun startGeneration(
    @Body body: GenerationRequestDto,
    @Header("Idempotency-Key") idempotencyKey: String,
  ): GenerationDto

  @POST("api/v1/suggestions")
  suspend fun suggestions(@Body body: SuggestionRequestDto): SuggestionsDto

  @GET("api/v1/generations/{id}")
  suspend fun generation(@Path("id") id: String): GenerationDto

  @POST("api/v1/generations/{id}/apply")
  suspend fun applyGeneration(@Path("id") id: String, @Body body: ApplyDto): CollectionDetailDto

  @POST("api/v1/generations/{id}/cancel")
  suspend fun cancelGeneration(@Path("id") id: String): GenerationDto
}

val ShelfJson = Json {
  ignoreUnknownKeys = true
  explicitNulls = false
}

object ApiFactory {
  fun create(
    baseUrl: String,
    installId: String,
    client: OkHttpClient? = null,
    accessToken: String = "",
  ): ShelfApi {
    val http =
      (client ?: OkHttpClient.Builder()
          .connectTimeout(8, TimeUnit.SECONDS)
          .readTimeout(30, TimeUnit.SECONDS) // подсказки LLM на сервере ждут до 20 с
          .build())
        .newBuilder()
        .addInterceptor(headersInterceptor(installId, accessToken))
        .build()
    return Retrofit.Builder()
      .baseUrl(baseUrl)
      .client(http)
      .addConverterFactory(ShelfJson.asConverterFactory("application/json; charset=UTF8".toMediaType()))
      .build()
      .create(ShelfApi::class.java)
  }

  private fun headersInterceptor(installId: String, accessToken: String) = Interceptor { chain ->
    val builder = chain.request().newBuilder().header("X-Install-Id", installId)
    if (accessToken.isNotBlank()) builder.header("X-Access-Token", accessToken)
    chain.proceed(builder.build())
  }
}
