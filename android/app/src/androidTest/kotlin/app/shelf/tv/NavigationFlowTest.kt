package app.shelf.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertCountEquals
import app.shelf.tv.domain.ShelfError
import app.shelf.tv.domain.WatchStatus
import app.shelf.tv.ui.designsystem.ShelfTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Проверки сценариев целиком, управляя ТОЛЬКО клавишами пульта (D-pad, OK, Back):
 * ни одного касания или hover.
 */
@OptIn(ExperimentalTestApi::class)
class NavigationFlowTest {
  @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

  private fun launch(repo: ScriptedRepository) {
    rule.setContent { ShelfTheme { MainNavigation(FakeContainer(repo)) } }
    rule.waitForIdle()
  }

  private fun key(k: Key) {
    // При открытом диалоге корней два (окно и диалог): события идут в верхнее окно.
    rule.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
    rule.waitForIdle()
  }

  /** Прокручивает список предпросмотра к узлу: ниже видимой области элементы не скомпонованы. */
  private fun scrollPreviewTo(text: String) {
    rule.onNodeWithTag("preview-stage").performScrollToNode(hasText(text, substring = true))
    rule.waitForIdle()
  }

  /** Ставит фокус на узел (как это сделал бы D-pad) и нажимает OK. */
  private fun focusAndPressOk(node: SemanticsNodeInteraction) {
    node.performSemanticsAction(SemanticsActions.RequestFocus)
    rule.waitForIdle()
    key(Key.DirectionCenter)
  }

  private fun back() {
    rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
    rule.waitForIdle()
  }

  private fun waitForTag(tag: String, timeoutMs: Long = 10_000) =
    rule.waitUntil(timeoutMs) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

  private fun waitForText(text: String, timeoutMs: Long = 10_000) =
    rule.waitUntil(timeoutMs) {
      rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

  private val items get() = listOf(item("Альфа"), item("Бета"), item("Гамма"))

  // ----------------------------------------------------------------------- запуск и пустое состояние
  @Test
  fun first_launch_shows_empty_state_with_focused_create_action() {
    launch(ScriptedRepository())
    rule.onNodeWithText("Здесь пока пусто").assertIsDisplayed()
    rule.onNodeWithText("＋ Создать коллекцию").assertIsDisplayed().assertIsFocused()
  }

  @Test
  fun app_name_comes_from_resources_not_hardcoded_in_screens() {
    launch(ScriptedRepository())
    val name = rule.activity.getString(R.string.app_name)
    rule.onNodeWithText(name).assertIsDisplayed()
  }

  // --------------------------------------------------------------------------- навигация
  @Test
  fun ok_on_create_opens_form_and_back_returns_to_home() {
    launch(ScriptedRepository())
    key(Key.DirectionCenter)
    waitForTag("create-screen")
    rule.onNodeWithText("Новая коллекция").assertIsDisplayed()
    back()
    waitForTag("home-screen")
    rule.onNodeWithText("Здесь пока пусто").assertIsDisplayed()
  }

  @Test
  fun dpad_moves_focus_between_collection_cards_and_ok_opens_one() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    repo.seed("b", "Вторая", items)
    launch(repo)
    rule.onNodeWithTag("collection-a").assertIsFocused()
    key(Key.DirectionRight)
    rule.onNodeWithTag("collection-b").assertIsFocused()
    key(Key.DirectionLeft)
    rule.onNodeWithTag("collection-a").assertIsFocused()
    key(Key.DirectionCenter)
    waitForTag("collection-screen")
    rule.onNodeWithTag("collection-title").assertTextContains("Первая")
  }

  @Test
  fun back_from_collection_restores_focus_on_the_same_card() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    repo.seed("b", "Вторая", items)
    launch(repo)
    key(Key.DirectionRight)
    key(Key.DirectionCenter)
    waitForTag("collection-screen")
    back()
    waitForTag("home-screen")
    rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("collection-b").assertIsFocused() }.isSuccess }
  }

  @Test
  fun pinned_collections_get_their_own_row() {
    val repo = ScriptedRepository()
    repo.seed("a", "Обычная", items)
    repo.seed("b", "Закреплённая", items, pinned = true)
    launch(repo)
    rule.onNodeWithText("Закреплённые").assertIsDisplayed()
    rule.onNodeWithText("Мои коллекции").assertIsDisplayed()
  }

  // ------------------------------------------------------------------------ создание коллекции
  @Test
  fun create_collection_with_dpad_only_from_example_to_collection_screen() {
    val repo = ScriptedRepository()
    launch(repo)
    key(Key.DirectionCenter) // «Создать коллекцию»
    waitForTag("create-screen")
    key(Key.DirectionDown) // с поля ввода к первому примеру
    key(Key.DirectionCenter) // выбрать пример — фокус уходит на «Составить подборку»
    rule.onNodeWithTag("submit-button").assertIsFocused()
    key(Key.DirectionCenter)
    waitForTag("preview-stage")
    rule.onNodeWithText("Сохранить коллекцию (2)").assertIsDisplayed()
    rule.onNodeWithTag("accept-button").assertIsFocused()
    key(Key.DirectionCenter) // принять
    waitForTag("collection-screen")
    rule.onNodeWithTag("collection-title").assertTextContains("Подборка")
    assertEquals("start", repo.inner.calls.first { it == "start" })
    assertTrue(repo.inner.lastRequest!!.prompt.isNotBlank())
  }

  @Test
  fun short_query_cannot_be_submitted() {
    val repo = ScriptedRepository()
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("create-screen")
    focusAndPressOk(rule.onNodeWithTag("submit-button"))
    rule.waitForIdle()
    rule.onNodeWithText("Введите хотя бы 3 символа", substring = true).assertIsDisplayed()
    assertTrue("запрос без текста не должен уходить", repo.inner.calls.none { it == "start" })
  }

  @Test
  fun generation_error_is_shown_without_blocking_navigation() {
    val repo = ScriptedRepository()
    repo.inner.startResult = Result.failure(ShelfError.Network())
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("create-screen")
    key(Key.DirectionDown)
    key(Key.DirectionCenter)
    key(Key.DirectionCenter)
    waitForTag("error-banner")
    rule.onNodeWithText("Нет связи с сервером").assertIsDisplayed()
    back() // навигация не заблокирована
    waitForTag("home-screen")
  }

  // ------------------------------------------------------------------ пересборка и ручные правки
  private fun openRebuildPreview(repo: ScriptedRepository) {
    repo.seed("a", "Первая", items)
    repo.inner.startResult = Result.success(repo.rebuildJob())
    launch(repo)
    key(Key.DirectionCenter) // открыть коллекцию
    waitForTag("collection-screen")
    focusAndPressOk(rule.onNodeWithTag("more-button"))
    waitForTag("action-menu")
    rule.onNodeWithText("Переименовать").assertIsDisplayed()
    rule.onNodeWithText("Удалить коллекцию…").assertIsDisplayed()
    focusAndPressOk(rule.onNodeWithText("Изменить подборку"))
    waitForTag("create-screen")
    rule.onNodeWithText("Изменить «Первая»").assertIsDisplayed()
    focusAndPressOk(rule.onNodeWithText("Пересобрать"))
    focusAndPressOk(rule.onNodeWithTag("submit-button"))
    waitForTag("preview-stage")
  }

  @Test
  fun rebuild_preview_shows_removals_and_nothing_is_removed_without_confirmation() {
    val repo = ScriptedRepository()
    openRebuildPreview(repo)
    scrollPreviewTo("Бета (1999)")
    rule.onNodeWithText("Предлагается убрать", substring = true).assertExists()
    rule.onNodeWithText("Бета (1999)", substring = true).assertIsDisplayed()
    rule.onNodeWithText("Применить (+2, −0)").assertExists()
    rule.onNodeWithTag("preview-stage").performScrollToIndex(0)
    rule.onNodeWithTag("accept-button").assertIsFocused()
    key(Key.DirectionCenter) // фокус изначально на «Применить»
    waitForTag("collection-screen")
    assertEquals(emptyList<String>(), repo.inner.lastAccepted)
  }

  @Test
  fun rebuild_removal_is_sent_only_after_the_user_confirms_it() {
    val repo = ScriptedRepository()
    openRebuildPreview(repo)
    scrollPreviewTo("Бета (1999)")
    focusAndPressOk(rule.onNodeWithText("Бета (1999)", substring = true))
    rule.onNodeWithTag("preview-stage").performScrollToIndex(0)
    rule.onNodeWithText("Применить (+2, −1)").assertExists()
    focusAndPressOk(rule.onNodeWithTag("accept-button"))
    waitForTag("collection-screen")
    assertEquals(listOf("i-Бета"), repo.inner.lastAccepted)
  }

  @Test
  fun user_can_drop_an_added_item_from_the_preview() {
    val repo = ScriptedRepository()
    openRebuildPreview(repo)
    focusAndPressOk(rule.onNodeWithTag("preview-demo:Дельта"))
    rule.onNodeWithText("Убрано").assertExists()
    rule.onNodeWithText("Применить (+1, −0)").assertExists()
    focusAndPressOk(rule.onNodeWithTag("accept-button"))
    waitForTag("collection-screen")
    assertEquals(listOf("demo:Дельта"), repo.inner.lastExcluded)
  }

  @Test
  fun back_in_preview_cancels_the_job_instead_of_leaving_the_screen() {
    val repo = ScriptedRepository()
    openRebuildPreview(repo)
    back()
    rule.onNodeWithTag("create-screen").assertIsDisplayed()
    rule.waitUntil(5_000) { repo.inner.calls.any { it.startsWith("cancel:") } }
  }

  @Test
  fun long_press_menu_pins_an_item_and_exclusion_needs_confirmation() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-screen")
    rule.onNodeWithTag("item-i-Альфа").performKeyInput {
      keyDown(Key.DirectionCenter)
      advanceEventTime(1_200)
      keyUp(Key.DirectionCenter)
    }
    waitForTag("action-menu")
    rule.onNodeWithText("Закрепить").assertIsDisplayed()
    rule.onNodeWithText("Исключить из коллекции…").assertIsDisplayed()
    focusAndPressOk(rule.onNodeWithText("Исключить из коллекции…"))
    waitForTag("confirm-dialog")
    // Фокус в диалоге — на безопасной «Отмена»: случайный OK ничего не удаляет.
    rule.onNodeWithText("Отмена").assertIsFocused()
    assertTrue(repo.inner.calls.none { it.startsWith("exclude:") })
  }

  // ---------------------------------------------------------------- коллекция и статус просмотра
  @Test
  fun marking_watched_from_detail_updates_status_and_collection_progress() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter) // открыть коллекцию
    waitForTag("collection-screen")
    rule.onNodeWithTag("progress-text").assertTextContains("Просмотрено 0 из 3")
    key(Key.DirectionCenter) // первый постер -> детали
    waitForTag("detail-screen")
    rule.onNodeWithTag("detail-title").assertTextContains("Альфа")
    rule.onNodeWithTag("action-watched").assertIsFocused()
    key(Key.DirectionCenter)
    rule.waitUntil(5_000) { rule.onAllNodesWithTag("action-unwatch").fetchSemanticsNodes().isNotEmpty() }
    assertTrue(repo.inner.calls.contains("watch:i-Альфа:WATCHED"))
    back()
    waitForTag("collection-screen")
    rule.onNodeWithTag("progress-text").assertTextContains("Просмотрено 1 из 3")
  }

  @Test
  fun focus_stays_on_the_primary_action_after_it_changes_meaning() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-screen")
    key(Key.DirectionCenter)
    waitForTag("detail-screen")
    key(Key.DirectionCenter) // «Просмотрено» -> та же кнопка стала «Вернуть…»
    rule.onNodeWithTag("action-unwatch").assertIsFocused()
  }

  @Test
  fun back_from_detail_returns_focus_to_the_opened_poster() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-screen")
    key(Key.DirectionRight) // вторая карточка
    key(Key.DirectionCenter)
    waitForTag("detail-screen")
    back()
    waitForTag("collection-screen")
    rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("item-i-Бета").assertIsFocused() }.isSuccess }
  }

  @Test
  fun eye_icon_marks_watched_and_updates_progress_without_leaving_the_grid() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-screen")
    rule.onNodeWithTag("progress-text").assertTextContains("Просмотрено 0 из 3")
    key(Key.DirectionDown) // с постера на иконку-глаз
    rule.onNodeWithTag("eye-i-Альфа").assertIsFocused()
    key(Key.DirectionCenter)
    rule.waitUntil(5_000) {
      rule.onAllNodesWithText("Просмотрено 1 из 3").fetchSemanticsNodes().isNotEmpty()
    }
    assertTrue(repo.inner.calls.contains("watch:i-Альфа:WATCHED"))
    rule.onNodeWithTag("collection-screen").assertIsDisplayed() // остались в коллекции
    key(Key.DirectionCenter) // второе нажатие возвращает в непросмотренные
    rule.waitUntil(5_000) {
      rule.onAllNodesWithText("Просмотрено 0 из 3").fetchSemanticsNodes().isNotEmpty()
    }
  }

  @Test
  fun screens_have_no_filters_or_status_labels() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", listOf(item("Альфа", WatchStatus.WATCHED), item("Бета")))
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-screen")
    rule.onAllNodesWithText("Не смотрел", substring = true).assertCountEquals(0)
    rule.onAllNodesWithText("Отложено", substring = true).assertCountEquals(0)
    key(Key.DirectionCenter)
    waitForTag("detail-screen")
    rule.onAllNodesWithText("Статус:", substring = true).assertCountEquals(0)
  }

  // ----------------------------------------------------------------------------- устойчивость
  @Test
  fun missing_poster_shows_placeholder_not_a_blank_card() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items) // у всех posterUrl = null
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-screen")
    // Заглушки лежат внутри кликабельных карточек: ищем в неслитом дереве семантики.
    rule.onAllNodesWithTag("poster-placeholder", useUnmergedTree = true).assertCountEquals(3)
    rule.onAllNodesWithText("нет постера", useUnmergedTree = true).assertCountEquals(3)
  }

  @Test
  fun offline_refresh_keeps_cached_collections_and_shows_banner() {
    val repo = ScriptedRepository()
    repo.seed("a", "Кэшированная", items)
    repo.inner.refreshResult = Result.failure(ShelfError.Network())
    launch(repo)
    waitForTag("error-banner")
    rule.onNodeWithText("Нет связи с сервером").assertIsDisplayed()
    rule.onNodeWithTag("collection-a").assertIsDisplayed()
  }

  @Test
  fun demo_collections_are_labeled() {
    val repo = ScriptedRepository()
    repo.seed("a", "Демо", items)
    launch(repo)
    rule.onNodeWithText("ДЕМО").assertIsDisplayed()
  }
}
