package app.shelf.tv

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
import app.shelf.tv.ui.collection.CollectionViewModel
import app.shelf.tv.ui.create.CreateScreen
import app.shelf.tv.ui.create.CreateViewModel
import app.shelf.tv.ui.detail.DetailScreen
import app.shelf.tv.ui.detail.DetailViewModel
import app.shelf.tv.ui.home.HomeScreen
import app.shelf.tv.ui.home.HomeViewModel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@Composable
fun MainNavigation(container: AppContainer = rememberContainer()) {
  val backStack = rememberNavBackStack(Home)
  val repository = container.repository
  val appName = stringResource(R.string.app_name)

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    entryDecorators =
      listOf(
        rememberSaveableStateHolderNavEntryDecorator(),
        rememberViewModelStoreNavEntryDecorator(),
      ),
    entryProvider =
      entryProvider {
        entry<Home> {
          val vm = viewModel { HomeViewModel(repository) }
          HomeScreen(
            viewModel = vm,
            appName = appName,
            onOpenCollection = { backStack.add(CollectionKey(it)) },
            onCreate = { backStack.add(Create()) },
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
          val vm = viewModel(key = "collection-${key.collectionId}") { CollectionViewModel(repository, key.collectionId) }
          CollectionScreen(
            viewModel = vm,
            onOpenItem = { item -> backStack.add(Detail(key.collectionId, item.id)) },
            onEdit = { backStack.add(Create(key.collectionId)) },
            onBack = { backStack.removeLastOrNull() },
          )
        }
        entry<Detail> { key ->
          val vm = viewModel(key = "detail-${key.itemId}") { DetailViewModel(repository, key.collectionId, key.itemId) }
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
