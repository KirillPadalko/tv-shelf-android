package app.shelf.tv

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.shelf.tv.ui.collection.CollectionScreen
import app.shelf.tv.ui.collection.CollectionShowcaseScreen
import app.shelf.tv.ui.collection.CollectionViewModel
import app.shelf.tv.ui.create.CreateScreen
import app.shelf.tv.ui.create.CreateViewModel
import app.shelf.tv.ui.detail.DetailScreen
import app.shelf.tv.ui.detail.DetailViewModel
import app.shelf.tv.ui.home.HomeScreen
import app.shelf.tv.ui.home.HomeViewModel
import app.shelf.tv.ui.library.LibraryViewModel
import app.shelf.tv.ui.settings.SettingsScreen
import app.shelf.tv.ui.settings.SettingsViewModel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@Composable
fun MainNavigation(container: AppContainer = rememberContainer()) {
  val backStack = rememberNavBackStack(Home)
  val repository = container.repository
  val homeServer = container.homeServer
  val playback = container.playback
  val appName = stringResource(R.string.app_name)

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    // Короткие спокойные переходы: плавное появление без движения экранов.
    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
    popTransitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
    entryDecorators =
      listOf(
        rememberSaveableStateHolderNavEntryDecorator(),
        rememberViewModelStoreNavEntryDecorator(),
      ),
    entryProvider =
      entryProvider {
        entry<Home> {
          val vm = viewModel { HomeViewModel(repository) }
          val libraryVm = viewModel { LibraryViewModel(homeServer, playback) }
          HomeScreen(
            viewModel = vm,
            libraryViewModel = libraryVm,
            appName = appName,
            onOpenCollection = { backStack.add(CollectionKey(it)) },
            onCreate = { backStack.add(Create()) },
            onOpenSettings = { backStack.add(Settings) },
          )
        }
        entry<Create> { key ->
          val vm = viewModel(key = "create-${key.collectionId}") { CreateViewModel(repository, key.collectionId) }
          // Название нужно только для заголовка режима «изменить существующую коллекцию».
          val title by remember(key.collectionId) {
              key.collectionId?.let { id -> repository.collection(id).map { it?.summary?.title } } ?: flowOf(null)
            }
            .collectAsStateWithLifecycle(initialValue = null)
          CreateScreen(
            viewModel = vm,
            collectionTitle = title,
            onFinished = { id -> backStack.openCollectionReplacingCreate(id) },
            onClose = { backStack.removeLastOrNull() },
          )
        }
        entry<CollectionKey> { key ->
          val vm = viewModel(key = "collection-${key.collectionId}") { CollectionViewModel(repository, key.collectionId, homeServer, playback) }
          CollectionShowcaseScreen(
            viewModel = vm,
            onOpenItem = { item -> backStack.add(Detail(key.collectionId, item.id)) },
            onOpenAll = { backStack.add(CollectionGrid(key.collectionId)) },
            onEdit = { backStack.add(Create(key.collectionId)) },
            onBack = { backStack.removeLastOrNull() },
          )
        }
        entry<CollectionGrid> { key ->
          val vm = viewModel(key = "grid-${key.collectionId}") { CollectionViewModel(repository, key.collectionId, homeServer, playback) }
          CollectionScreen(
            viewModel = vm,
            onOpenItem = { item -> backStack.add(Detail(key.collectionId, item.id)) },
            onBack = { backStack.removeLastOrNull() },
          )
        }
        entry<Settings> {
          val vm = viewModel { SettingsViewModel(homeServer) }
          SettingsScreen(viewModel = vm, onBack = { backStack.removeLastOrNull() })
        }
        entry<Detail> { key ->
          val vm = viewModel(key = "detail-${key.itemId}") { DetailViewModel(repository, key.collectionId, key.itemId, homeServer, playback) }
          DetailScreen(viewModel = vm, onBack = { backStack.removeLastOrNull() })
        }
      },
  )
}

/** После сохранения подборки экран создания заменяется экраном коллекции (Back вернёт на витрину). */
private fun NavBackStack<NavKey>.openCollectionReplacingCreate(collectionId: String) {
  val current = lastOrNull()
  if (current is Create) removeLastOrNull()
  // Если коллекция уже открыта под экраном создания (режим изменения), просто возвращаемся к ней.
  if (lastOrNull() != CollectionKey(collectionId)) add(CollectionKey(collectionId))
}

@Composable
private fun rememberContainer(): AppContainer {
  val context = LocalContext.current.applicationContext
  return remember(context) { (context as ShelfApplication).container }
}
