package app.shelf.tv

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Home : NavKey

/** [collectionId] == null — создание новой коллекции, иначе изменение существующей. */
@Serializable data class Create(val collectionId: String? = null) : NavKey

@Serializable data class CollectionKey(val collectionId: String) : NavKey

@Serializable data class Detail(val collectionId: String, val itemId: String) : NavKey
