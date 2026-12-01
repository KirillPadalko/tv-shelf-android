package app.shelf.tv

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Home : NavKey

/** [collectionId] == null — создание новой коллекции, иначе изменение существующей. */
@Serializable data class Create(val collectionId: String? = null) : NavKey

/** Экран-витрина коллекции (backdrop и лента постеров). */
@Serializable data class CollectionKey(val collectionId: String) : NavKey

/** Сетка всех фильмов коллекции. */
@Serializable data class CollectionGrid(val collectionId: String) : NavKey

@Serializable data class Detail(val collectionId: String, val itemId: String) : NavKey

/** Настройки: адрес домашнего сервера. */
@Serializable data object Settings : NavKey
