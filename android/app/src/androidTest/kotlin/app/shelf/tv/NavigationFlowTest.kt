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
import app.shelf.tv.ui.create.LocalSpeechToText
import app.shelf.tv.ui.create.SpeechToText
import app.shelf.tv.ui.designsystem.ShelfTheme
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.CompletableDeferred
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

  private var home = FakeHomeServer(configured = false)
  private var player = FakePlayer()

  private fun launch(repo: ScriptedRepository, speech: SpeechToText = FakeSpeech(available = false)) {
    // Голосовой ввод подменён: настоящий распознаватель зависит от устройства и сети.
    rule.setContent {
      ShelfTheme {
        CompositionLocalProvider(LocalSpeechToText provides { speech }) { MainNavigation(FakeContainer(repo, home, player)) }
      }
    }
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

  /** Из витрины коллекции в сетку «Все фильмы». */
  private fun openGrid() {
    focusAndPressOk(rule.onNodeWithTag("all-films"))
    waitForTag("collection-screen")
  }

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
  fun ok_on_create_opens_search_form_and_back_returns_to_home() {
    launch(ScriptedRepository())
    key(Key.DirectionCenter)
    waitForTag("create-screen")
    rule.onNodeWithText("Что бы вы хотели посмотреть?").assertIsDisplayed()
    back()
    waitForTag("home-screen")
    rule.onNodeWithText("Здесь пока пусто").assertIsDisplayed()
  }

  @Test
  fun create_card_is_the_single_entry_point_and_there_is_no_duplicate_search_icon() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    rule.onAllNodesWithTag("search-button").assertCountEquals(0)
    focusAndPressOk(rule.onNodeWithTag("create-card"))
    waitForTag("create-screen")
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
    key(Key.DirectionRight)
    rule.onNodeWithTag("create-card").assertIsFocused() // «Создать» — в конце ленты
    key(Key.DirectionLeft)
    key(Key.DirectionLeft)
    rule.onNodeWithTag("collection-a").assertIsFocused()
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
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
    waitForTag("collection-showcase")
    back()
    waitForTag("home-screen")
    rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("collection-b").assertIsFocused() }.isSuccess }
  }

  @Test
  fun showcase_has_title_progress_stub_watch_button_and_poster_row() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", listOf(item("Альфа", WatchStatus.WATCHED), item("Бета"), item("Гамма")))
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    rule.onNodeWithTag("progress-text").assertTextContains("3 фильма", substring = true)
    rule.onNodeWithTag("progress-text").assertTextContains("33% просмотрено", substring = true)
    rule.onNodeWithTag("watch-button").assertIsFocused() // главное действие в фокусе
    key(Key.DirectionCenter) // сервер не настроен: подсказка, остаёмся на экране
    waitForTag("watch-message")
    rule.onNodeWithTag("collection-showcase").assertIsDisplayed()
    key(Key.DirectionDown)
    rule.onNodeWithTag("item-i-Альфа").assertIsFocused() // вниз — на ленту постеров
  }

  // ------------------------------------------------------------------------ создание коллекции
  @Test
  fun create_collection_with_dpad_only_from_popular_query_to_collection_screen() {
    val repo = ScriptedRepository()
    launch(repo)
    key(Key.DirectionCenter) // «Создать коллекцию»
    waitForTag("create-screen")
    key(Key.DirectionDown) // с поля ввода к первому популярному запросу
    key(Key.DirectionCenter) // выбрать — фокус уходит на «Составить подборку»
    rule.onNodeWithTag("submit-button").assertIsFocused()
    key(Key.DirectionCenter)
    waitForTag("preview-stage")
    rule.onNodeWithText("Сохранить коллекцию (2)").assertIsDisplayed()
    rule.onNodeWithTag("accept-button").assertIsFocused()
    key(Key.DirectionCenter) // принять
    waitForTag("collection-showcase")
    rule.onNodeWithTag("collection-title").assertTextContains("Подборка")
    assertEquals("start", repo.inner.calls.first { it == "start" })
    assertEquals("Классика кино", repo.inner.lastRequest!!.prompt)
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
    waitForTag("collection-showcase")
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
    waitForTag("collection-showcase")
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
    waitForTag("collection-showcase")
    assertEquals(listOf("i-Бета"), repo.inner.lastAccepted)
  }

  @Test
  fun ok_on_a_preview_item_does_nothing_and_there_is_no_hint_text() {
    val repo = ScriptedRepository()
    openRebuildPreview(repo)
    rule.onAllNodesWithText("OK", substring = true).assertCountEquals(0) // подсказок про OK нет
    focusAndPressOk(rule.onNodeWithTag("preview-demo:Дельта"))
    rule.onAllNodesWithText("Убрано").assertCountEquals(0) // фильм не убран
    rule.onNodeWithText("Применить (+2, −0)").assertExists()
    rule.onNodeWithTag("preview-stage").assertIsDisplayed() // остались на предпросмотре
    focusAndPressOk(rule.onNodeWithTag("accept-button"))
    waitForTag("collection-showcase")
    assertEquals(emptyList<String>(), repo.inner.lastExcluded) // ничего не исключено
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
  fun long_press_menu_in_the_grid_pins_an_item_and_exclusion_needs_confirmation() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    openGrid()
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

  // ---------------------------------------------------------------- фильм и статус просмотра
  @Test
  fun marking_watched_from_the_movie_screen_updates_progress() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter) // открыть коллекцию
    waitForTag("collection-showcase")
    rule.onNodeWithTag("progress-text").assertTextContains("0% просмотрено", substring = true)
    focusAndPressOk(rule.onNodeWithTag("item-i-Альфа")) // постер -> экран фильма
    waitForTag("detail-screen")
    rule.onNodeWithTag("detail-title").assertTextContains("Альфа")
    rule.onNodeWithTag("watch-button").assertIsFocused() // главное действие — «Смотреть»
    focusAndPressOk(rule.onNodeWithTag("action-watched"))
    rule.waitUntil(5_000) { rule.onAllNodesWithTag("action-unwatch").fetchSemanticsNodes().isNotEmpty() }
    assertTrue(repo.inner.calls.contains("watch:i-Альфа:WATCHED"))
    back()
    waitForTag("collection-showcase")
    rule.onNodeWithTag("progress-text").assertTextContains("33% просмотрено", substring = true)
  }

  @Test
  fun focus_stays_on_the_primary_action_after_it_changes_meaning() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    focusAndPressOk(rule.onNodeWithTag("item-i-Альфа"))
    waitForTag("detail-screen")
    focusAndPressOk(rule.onNodeWithTag("action-watched")) // -> та же кнопка стала «Вернуть…»
    rule.onNodeWithTag("action-unwatch").assertIsFocused()
  }

  @Test
  fun movie_screen_has_one_main_button_and_a_more_menu() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    focusAndPressOk(rule.onNodeWithTag("item-i-Альфа"))
    waitForTag("detail-screen")
    rule.onAllNodesWithText("Статус:", substring = true).assertCountEquals(0)
    rule.onAllNodesWithText("Закрепить").assertCountEquals(0) // не лежит на экране кнопкой
    focusAndPressOk(rule.onNodeWithTag("more-button"))
    waitForTag("action-menu")
    rule.onNodeWithText("Закрепить").assertIsDisplayed()
    rule.onNodeWithText("Убрать из коллекции…").assertIsDisplayed()
    focusAndPressOk(rule.onNodeWithText("Закрепить"))
    assertTrue(repo.inner.calls.contains("pin:i-Альфа:true"))
  }

  @Test
  fun back_from_the_movie_returns_focus_to_the_opened_poster() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    focusAndPressOk(rule.onNodeWithTag("item-i-Бета"))
    waitForTag("detail-screen")
    back()
    waitForTag("collection-showcase")
    rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("item-i-Бета").assertIsFocused() }.isSuccess }
  }

  @Test
  fun eye_icon_in_the_grid_marks_watched_without_leaving_the_grid() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items)
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    openGrid()
    rule.onNodeWithTag("progress-text").assertTextContains("0 из 3", substring = true)
    rule.onNodeWithTag("item-i-Альфа").assertIsFocused()
    key(Key.DirectionDown) // с постера на иконку-глаз
    rule.onNodeWithTag("eye-i-Альфа").assertIsFocused()
    key(Key.DirectionCenter)
    rule.waitUntil(5_000) { rule.onAllNodesWithText("1 из 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
    assertTrue(repo.inner.calls.contains("watch:i-Альфа:WATCHED"))
    rule.onNodeWithTag("collection-screen").assertIsDisplayed()
    key(Key.DirectionCenter) // повторное OK возвращает в непросмотренные
    rule.waitUntil(5_000) { rule.onAllNodesWithText("0 из 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
  }

  @Test
  fun there_are_no_filters_or_status_labels_anywhere() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", listOf(item("Альфа", WatchStatus.WATCHED), item("Бета")))
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    openGrid()
    rule.onAllNodesWithText("Не смотрел", substring = true).assertCountEquals(0)
    rule.onAllNodesWithText("Отложено", substring = true).assertCountEquals(0)
    rule.onAllNodesWithText("Сортировка", substring = true).assertCountEquals(0)
  }

  // ----------------------------------------------------------------------------- устойчивость
  @Test
  fun missing_poster_shows_placeholder_not_a_blank_card() {
    val repo = ScriptedRepository()
    repo.seed("a", "Первая", items) // у всех posterUrl = null
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    // Заглушки лежат внутри кликабельных карточек: ищем в неслитом дереве семантики.
    rule.onAllNodesWithTag("poster-placeholder", useUnmergedTree = true).assertCountEquals(3)
    rule.onAllNodesWithTag("backdrop-placeholder", useUnmergedTree = true).assertCountEquals(1)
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
  fun unverified_collections_are_labeled() {
    val repo = ScriptedRepository()
    repo.seed("a", "Демо", items)
    launch(repo)
    rule.onNodeWithText("НЕ ПРОВЕРЕНО").assertIsDisplayed()
  }

  // ----------------------------------------------------------------- подсказки и голосовой ввод
  private fun openCreate() {
    key(Key.DirectionCenter) // «Создать коллекцию»
    waitForTag("create-screen")
  }

  @Test
  fun suggestions_button_offers_variants_and_a_chosen_one_fills_the_query() {
    val repo = ScriptedRepository()
    repo.inner.suggestionsResult = Result.success(listOf("Классика, только до 1990 года", "Без мрачных сюжетов"))
    launch(repo)
    openCreate()
    rule.onNodeWithTag("suggestions").assertDoesNotExist()
    // Подсказки приходят только по кнопке: пока ничего не нажато, запросов нет.
    assertTrue(repo.inner.suggestCalls.isEmpty())

    focusAndPressOk(rule.onNodeWithTag("suggest-button"))
    waitForTag("suggestions")
    assertEquals(1, repo.inner.suggestCalls.size)
    rule.onNodeWithText("Классика, только до 1990 года").assertIsFocused() // фокус на первом варианте

    key(Key.DirectionCenter) // выбрать
    rule.onNodeWithTag("suggestions").assertDoesNotExist()
    rule.onNodeWithTag("query-input").assertTextContains("Классика, только до 1990 года", substring = true)
    rule.onNodeWithTag("submit-button").assertIsFocused()

    key(Key.DirectionCenter) // «Составить подборку» с выбранным вариантом
    waitForTag("preview-stage")
    assertEquals("Классика, только до 1990 года", repo.inner.lastRequest!!.prompt)
  }

  @Test
  fun suggestions_show_progress_then_error_with_retry() {
    val repo = ScriptedRepository()
    repo.inner.suggestGate = CompletableDeferred()
    repo.inner.suggestionsResult = Result.failure(ShelfError.Network())
    launch(repo)
    openCreate()

    focusAndPressOk(rule.onNodeWithTag("suggest-button"))
    rule.onNodeWithText("Подбираем варианты…").assertIsDisplayed()

    repo.inner.suggestGate!!.complete(Unit)
    waitForText("Нет связи с сервером")
    rule.onNodeWithText("Подсказать уточнения").assertIsDisplayed()

    repo.inner.suggestGate = null
    repo.inner.suggestionsResult = Result.success(listOf("Из Европы"))
    focusAndPressOk(rule.onNodeWithText("Повторить"))
    waitForTag("suggestions")
    rule.onNodeWithText("Из Европы").assertIsDisplayed()
  }

  @Test
  fun mic_button_is_hidden_when_the_device_has_no_speech_recognizer() {
    launch(ScriptedRepository(), FakeSpeech(available = false))
    openCreate()
    rule.onNodeWithTag("mic-button").assertDoesNotExist()
    rule.onNodeWithTag("query-input").assertIsDisplayed()
  }

  @Test
  fun voice_input_fills_the_query_and_keeps_text_that_was_already_typed() {
    val speech = FakeSpeech(available = true)
    val repo = ScriptedRepository()
    launch(repo, speech)
    openCreate()

    focusAndPressOk(rule.onNodeWithTag("mic-button"))
    rule.onNodeWithTag("speech-listening").assertIsDisplayed()
    rule.onNodeWithText("Слушаю… говорите").assertIsDisplayed()

    rule.runOnUiThread { speech.emit("доброе", false) }
    rule.waitForIdle()
    rule.onNodeWithTag("query-input").assertTextContains("доброе", substring = true)
    rule.runOnUiThread { speech.emit("доброе кино из восьмидесятых", true) }
    rule.waitForIdle()
    rule.onNodeWithTag("speech-listening").assertDoesNotExist()
    rule.onNodeWithTag("query-input").assertTextContains("доброе кино из восьмидесятых")

    // Вторая фраза дописывается, а не затирает первую.
    focusAndPressOk(rule.onNodeWithTag("mic-button"))
    rule.runOnUiThread { speech.emit("только комедии", true) }
    rule.waitForIdle()
    rule.onNodeWithTag("query-input").assertTextContains("доброе кино из восьмидесятых только комедии")

    focusAndPressOk(rule.onNodeWithTag("submit-button"))
    waitForTag("preview-stage")
    assertEquals("доброе кино из восьмидесятых только комедии", repo.inner.lastRequest!!.prompt)
  }

  @Test
  fun back_cancels_listening_without_leaving_the_screen_and_errors_are_shown() {
    val speech = FakeSpeech(available = true)
    launch(ScriptedRepository(), speech)
    openCreate()

    focusAndPressOk(rule.onNodeWithTag("mic-button"))
    rule.onNodeWithTag("speech-listening").assertIsDisplayed()
    back()
    rule.onNodeWithTag("speech-listening").assertDoesNotExist()
    rule.onNodeWithTag("create-screen").assertIsDisplayed() // Back только остановил запись

    focusAndPressOk(rule.onNodeWithTag("mic-button"))
    rule.runOnUiThread { speech.fail("Не расслышали. Нажмите на микрофон и повторите.") }
    rule.waitForIdle()
    rule.onNodeWithTag("speech-error").assertIsDisplayed()
  }

  // ------------------------------------------------------------- библиотека домашнего сервера
  private fun libraryHome(configured: Boolean = true, vararg films: String): ScriptedRepository {
    home = FakeHomeServer(configured)
    home.libraryResult = Result.success(films.mapIndexed { i, t -> libItem(i + 1, t) })
    player = FakePlayer()
    return ScriptedRepository().also { it.seed("a", "Первая", items) }
  }

  private fun openLibraryTab() {
    rule.onNodeWithTag("tab-library").performSemanticsAction(SemanticsActions.RequestFocus)
    rule.waitForIdle()
    waitForTag("library-tab")
  }

  @Test
  fun library_tab_without_a_server_leads_to_settings() {
    launch(libraryHome(configured = false))
    openLibraryTab()
    waitForTag("library-unconfigured")
    focusAndPressOk(rule.onNodeWithText("Открыть настройки"))
    waitForTag("settings-screen")
    back()
    waitForTag("home-screen")
  }

  @Test
  fun library_tab_lists_films_and_ok_starts_the_external_player() {
    launch(libraryHome(true, "Интерстеллар (2014) [1080p]", "Брат (1997)"))
    openLibraryTab()
    waitForTag("library-row")
    rule.onNodeWithText("Интерстеллар").assertIsDisplayed()
    rule.onNodeWithText("Брат").assertIsDisplayed()
    focusAndPressOk(rule.onNodeWithTag("library-2"))
    rule.waitUntil(5_000) { player.played.isNotEmpty() }
    assertEquals("http://192.168.1.50:8000/api/library/2/stream" to "Брат", player.played.single())
  }

  @Test
  fun library_tab_tells_to_install_a_player_when_there_is_none() {
    launch(libraryHome(true, "Брат (1997)"))
    player.available = false
    openLibraryTab()
    waitForTag("library-row")
    focusAndPressOk(rule.onNodeWithTag("library-1"))
    waitForTag("library-message")
    rule.onNodeWithTag("library-message").assertTextContains("VLC", substring = true)
  }

  @Test
  fun library_tab_shows_a_server_error_with_the_retry_hint() {
    val repo = libraryHome(true)
    home.libraryResult = Result.failure(ShelfError.Network("Не удалось связаться с домашним сервером."))
    launch(repo)
    openLibraryTab()
    waitForText("Не удалось связаться с домашним сервером.")
  }

  private fun openSettingsFromMenu() {
    focusAndPressOk(rule.onNodeWithTag("home-menu"))
    waitForText("Настройки сервера")
    focusAndPressOk(rule.onNodeWithText("Настройки сервера"))
    waitForTag("settings-screen")
  }

  @Test
  fun settings_check_and_save_keep_the_address_and_return_home() {
    // Адрес уже сохранён: ввод текста с экранной клавиатуры покрыт JVM-тестами SettingsViewModel.
    launch(libraryHome(configured = true))
    openSettingsFromMenu()
    rule.onNodeWithTag("server-input").assertTextContains("http://192.168.1.50:8000", substring = true)
    focusAndPressOk(rule.onNodeWithTag("check-button"))
    waitForText("Сервер доступен")
    assertTrue(home.calls.contains("check:http://192.168.1.50:8000"))
    focusAndPressOk(rule.onNodeWithTag("save-button"))
    waitForTag("home-screen")
    assertTrue(home.calls.contains("save:http://192.168.1.50:8000"))
  }

  @Test
  fun settings_reports_a_failed_check() {
    launch(libraryHome(configured = true))
    home.checkResult = Result.failure(ShelfError.Network("Не удалось связаться с домашним сервером."))
    openSettingsFromMenu()
    focusAndPressOk(rule.onNodeWithTag("check-button"))
    waitForText("Не удалось связаться с домашним сервером.")
  }

  @Test
  fun movie_screen_watch_plays_the_matching_library_film() {
    val repo = libraryHome(true, "Альфа (2000) [1080p]")
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    focusAndPressOk(rule.onNodeWithTag("item-i-Альфа"))
    waitForTag("detail-screen")
    key(Key.DirectionCenter) // «Смотреть» в фокусе
    rule.waitUntil(5_000) { player.played.isNotEmpty() }
    assertEquals("http://192.168.1.50:8000/api/library/1/stream" to "Альфа", player.played.single())
  }

  @Test
  fun movie_screen_watch_says_when_the_film_is_not_in_the_library() {
    val repo = libraryHome(true, "Чужой (1999)")
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    focusAndPressOk(rule.onNodeWithTag("item-i-Альфа"))
    waitForTag("detail-screen")
    key(Key.DirectionCenter)
    waitForTag("watch-message")
    rule.onNodeWithTag("watch-message").assertTextContains("нет в вашей библиотеке", substring = true)
    assertTrue(player.played.isEmpty())
  }

  @Test
  fun showcase_watch_plays_the_first_collection_film_found_in_the_library() {
    val repo = libraryHome(true, "Гамма (2000)", "Бета (2000)")
    launch(repo)
    key(Key.DirectionCenter)
    waitForTag("collection-showcase")
    rule.onNodeWithTag("watch-button").assertIsFocused()
    key(Key.DirectionCenter)
    rule.waitUntil(5_000) { player.played.isNotEmpty() }
    // Порядок коллекции: Альфа, Бета, Гамма — первой подходит Бета (id 2).
    assertEquals("http://192.168.1.50:8000/api/library/2/stream", player.played.single().first)
  }
}
