package app.shelf.tv.ui

import app.shelf.tv.FakeRepository
import app.shelf.tv.MainDispatcherRule
import app.shelf.tv.detail
import app.shelf.tv.domain.JobStatus
import app.shelf.tv.domain.MediaType
import app.shelf.tv.domain.Operation
import app.shelf.tv.domain.ShelfError
import app.shelf.tv.item
import app.shelf.tv.job
import app.shelf.tv.ui.create.CreateStage
import app.shelf.tv.ui.create.CreateViewModel
import app.shelf.tv.ui.create.TypeChoice
import app.shelf.tv.ui.create.joinSpoken
import app.shelf.tv.ui.create.speechErrorMessage
import android.speech.SpeechRecognizer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CreateViewModelTest {
  @get:Rule val main = MainDispatcherRule()
  private val repo = FakeRepository()

  private fun vm(collectionId: String? = null, timeoutMs: Long = 150_000) =
    CreateViewModel(repo, collectionId, pollIntervalMs = 10, timeoutMs = timeoutMs)

  @Test
  fun create_needs_at_least_three_characters() = runTest {
    val vm = vm()
    assertFalse(vm.state.value.canSubmit)
    vm.setQuery("ab")
    assertFalse(vm.state.value.canSubmit)
    vm.submit()
    assertTrue("запрос не должен уходить на сервер", repo.calls.none { it == "start" })
    vm.setQuery("abc")
    assertTrue(vm.state.value.canSubmit)
  }

  @Test
  fun successful_generation_ends_in_preview() = runTest {
    repo.generationQueue += Result.success(job(status = JobStatus.RUNNING))
    repo.generationQueue += Result.success(job(added = listOf("A", "B", "C")))
    val vm = vm()
    vm.setQuery("что-нибудь доброе")
    vm.setType(TypeChoice.MOVIES)
    vm.setCount(6)
    vm.submit()
    advanceUntilIdle()

    val stage = vm.state.value.stage
    assertTrue(stage is CreateStage.Preview)
    assertEquals(3, (stage as CreateStage.Preview).job.preview!!.added.size)
    val req = repo.lastRequest!!
    assertEquals(Operation.CREATE, req.operation)
    assertEquals("что-нибудь доброе", req.prompt)
    assertEquals(listOf(MediaType.MOVIE), req.mediaTypes)
    assertEquals(6, req.count)
  }

  @Test
  fun accept_sends_user_choices_and_reports_the_collection() = runTest {
    repo.startResult = Result.success(job())
    val vm = vm()
    vm.setQuery("что-нибудь доброе")
    vm.submit()
    advanceUntilIdle()
    vm.toggleDropped("demo:B")
    vm.accept()
    advanceUntilIdle()
    assertEquals(listOf("demo:B"), repo.lastExcluded)
    assertEquals("new-collection", vm.state.value.finishedCollectionId)
  }

  @Test
  fun dropped_toggle_is_reversible() = runTest {
    val vm = vm()
    vm.toggleDropped("demo:A")
    vm.toggleDropped("demo:A")
    assertTrue(vm.state.value.dropped.isEmpty())
  }

  @Test
  fun failed_job_returns_to_form_with_the_server_message() = runTest {
    repo.startResult = Result.success(job(status = JobStatus.FAILED, error = "Каталог недоступен"))
    val vm = vm()
    vm.setQuery("что-нибудь доброе")
    vm.submit()
    advanceUntilIdle()
    assertEquals(CreateStage.Form, vm.state.value.stage)
    assertEquals("Каталог недоступен", vm.state.value.error)
    assertEquals("запрос сохранился для повтора", "что-нибудь доброе", vm.state.value.query)
  }

  @Test
  fun start_failure_is_reported_and_form_stays_usable() = runTest {
    repo.startResult = Result.failure(ShelfError.Network())
    val vm = vm()
    vm.setQuery("что-нибудь доброе")
    vm.submit()
    advanceUntilIdle()
    assertEquals(CreateStage.Form, vm.state.value.stage)
    assertEquals("Нет связи с сервером", vm.state.value.error)
  }

  @Test
  fun polling_gives_up_after_repeated_network_failures() = runTest {
    repo.startResult = Result.success(job(status = JobStatus.RUNNING))
    // очередь пуста: каждый опрос — сетевая ошибка
    val vm = vm()
    vm.setQuery("что-нибудь доброе")
    vm.submit()
    advanceUntilIdle()
    assertEquals(CreateStage.Form, vm.state.value.stage)
    assertNotNull(vm.state.value.error)
    assertEquals(3, repo.calls.count { it == "poll" })
  }

  @Test
  fun transient_polling_error_does_not_abort_generation() = runTest {
    repo.startResult = Result.success(job(status = JobStatus.RUNNING))
    repo.generationQueue += Result.failure(ShelfError.Network())
    repo.generationQueue += Result.success(job())
    val vm = vm()
    vm.setQuery("что-нибудь доброе")
    vm.submit()
    advanceUntilIdle()
    assertTrue(vm.state.value.stage is CreateStage.Preview)
  }

  @Test
  fun generation_that_never_finishes_times_out() = runTest {
    repo.startResult = Result.success(job(status = JobStatus.RUNNING))
    repeat(50) { repo.generationQueue += Result.success(job(status = JobStatus.RUNNING)) }
    val vm = vm(timeoutMs = 100)
    vm.setQuery("что-нибудь доброе")
    vm.submit()
    advanceUntilIdle()
    assertEquals(CreateStage.Form, vm.state.value.stage)
    assertTrue(vm.state.value.error!!.contains("слишком долго"))
  }

  @Test
  fun cancel_stops_polling_and_tells_the_server() = runTest {
    repo.startResult = Result.success(job(status = JobStatus.RUNNING))
    repeat(50) { repo.generationQueue += Result.success(job(status = JobStatus.RUNNING)) }
    val vm = vm()
    vm.setQuery("что-нибудь доброе")
    vm.submit()
    main.dispatcher.scheduler.runCurrent()
    vm.cancel()
    assertEquals(CreateStage.Form, vm.state.value.stage)
    // запрос на отмену уходит в отдельном потоке — ждём его появления
    val deadline = System.currentTimeMillis() + 2_000
    while (repo.calls.none { it.startsWith("cancel:") } && System.currentTimeMillis() < deadline) Thread.sleep(20)
    assertTrue(repo.calls.any { it == "cancel:job-1" })
  }

  @Test
  fun existing_collection_defaults_to_append_with_a_small_count() = runTest {
    val vm = vm("c1")
    assertEquals(Operation.APPEND, vm.state.value.operation)
    assertEquals(5, vm.state.value.count)
    assertTrue("дополнение работает и без текста", vm.state.value.canSubmit)
  }

  @Test
  fun refine_requires_an_instruction() = runTest {
    val vm = vm("c1")
    vm.setOperation(Operation.REFINE)
    assertFalse(vm.state.value.canSubmit)
    vm.setQuery("только до 2000")
    assertTrue(vm.state.value.canSubmit)
  }

  @Test
  fun rebuild_requests_the_current_collection_size() = runTest {
    repo.details.value = mapOf("c1" to detail("c1", (1..9).map { item("T$it") }))
    repo.startResult = Result.success(job(op = Operation.REBUILD))
    val vm = vm("c1")
    vm.setOperation(Operation.REBUILD)
    vm.submit()
    advanceUntilIdle()
    assertEquals(Operation.REBUILD, repo.lastRequest!!.operation)
    assertEquals(9, repo.lastRequest!!.count)
    assertEquals("c1", repo.lastRequest!!.collectionId)
  }

  @Test
  fun removals_are_opt_in_and_sent_only_when_confirmed() = runTest {
    repo.startResult = Result.success(job(op = Operation.REBUILD))
    val vm = vm("c1")
    vm.setOperation(Operation.REBUILD)
    vm.submit()
    advanceUntilIdle()
    assertTrue(vm.state.value.acceptedRemovals.isEmpty())
    vm.accept()
    advanceUntilIdle()
    assertEquals(emptyList<String>(), repo.lastAccepted)
    assertNull(vm.state.value.error)
  }

  // ---------------------------------------------------------------- подсказки «Подсказать уточнения»
  @Test
  fun suggest_loads_variants_for_the_trimmed_query_and_operation() = runTest {
    repo.suggestionsResult = Result.success(listOf("только до 2000 года", "из Европы"))
    val vm = vm("c1")
    vm.setOperation(Operation.REFINE)
    vm.setQuery("  доброе кино ")
    vm.suggest()
    advanceUntilIdle()

    assertEquals(listOf("только до 2000 года", "из Европы"), vm.state.value.suggestions)
    assertFalse(vm.state.value.suggesting)
    assertEquals(listOf(Triple("доброе кино", Operation.REFINE, "c1" as String?)), repo.suggestCalls)
  }

  @Test
  fun suggest_works_with_an_empty_query_to_offer_ideas() = runTest {
    val vm = vm()
    vm.suggest()
    advanceUntilIdle()
    assertEquals("", repo.suggestCalls.single().first)
    assertTrue(vm.state.value.suggestions.isNotEmpty())
  }

  @Test
  fun only_one_suggestion_request_runs_at_a_time() = runTest {
    repo.suggestGate = CompletableDeferred()
    val vm = vm()
    vm.setQuery("космос")
    vm.suggest()
    runCurrent()
    assertTrue(vm.state.value.suggesting)
    assertFalse(vm.state.value.canSuggest)
    vm.suggest()
    vm.suggest()
    runCurrent()
    assertEquals("повторные нажатия не создают запросов", 1, repo.suggestCalls.size)

    repo.suggestGate!!.complete(Unit)
    advanceUntilIdle()
    assertFalse(vm.state.value.suggesting)
    assertTrue(vm.state.value.canSuggest)
  }

  @Test
  fun typing_does_not_request_suggestions_by_itself() = runTest {
    val vm = vm()
    "доброе кино из 80-х".forEachIndexed { i, _ -> vm.setQuery("доброе кино из 80-х".take(i + 1)) }
    advanceUntilIdle()
    assertTrue("на каждый символ подсказки не запрашиваются", repo.suggestCalls.isEmpty())
  }

  @Test
  fun suggest_failure_keeps_the_query_and_reports_the_error() = runTest {
    repo.suggestionsResult = Result.failure(ShelfError.Network())
    val vm = vm()
    vm.setQuery("космос")
    vm.suggest()
    advanceUntilIdle()
    val s = vm.state.value
    assertEquals("космос", s.query)
    assertTrue(s.suggestions.isEmpty())
    assertNotNull(s.suggestError)
    assertFalse(s.suggesting)

    // Повтор после ошибки: прежняя ошибка сбрасывается.
    repo.suggestionsResult = Result.success(listOf("A"))
    vm.suggest()
    advanceUntilIdle()
    assertNull(vm.state.value.suggestError)
    assertEquals(listOf("A"), vm.state.value.suggestions)
  }

  @Test
  fun choosing_a_suggestion_replaces_the_query_and_hides_the_list() = runTest {
    val vm = vm()
    vm.setQuery("космос")
    vm.suggest()
    advanceUntilIdle()
    vm.applySuggestion("Космос, только до 2000 года")
    val s = vm.state.value
    assertEquals("Космос, только до 2000 года", s.query)
    assertTrue(s.suggestions.isEmpty())
    assertTrue(s.canSubmit)
  }

  @Test
  fun at_most_six_suggestions_are_kept() = runTest {
    repo.suggestionsResult = Result.success((1..9).map { "вариант $it" })
    val vm = vm()
    vm.suggest()
    advanceUntilIdle()
    assertEquals(6, vm.state.value.suggestions.size)
  }

  @Test
  fun switching_operation_clears_suggestions_and_rebuild_has_none() = runTest {
    val vm = vm("c1")
    vm.suggest()
    advanceUntilIdle()
    assertTrue(vm.state.value.suggestions.isNotEmpty())
    vm.setOperation(Operation.REFINE)
    assertTrue(vm.state.value.suggestions.isEmpty())

    vm.setOperation(Operation.REBUILD)
    assertFalse(vm.state.value.canSuggest)
    val before = repo.suggestCalls.size
    vm.suggest()
    advanceUntilIdle()
    assertEquals(before, repo.suggestCalls.size)
  }

  // ---------------------------------------------------------------------------- голосовой ввод
  @Test
  fun spoken_text_is_appended_to_what_was_typed() {
    assertEquals("доброе кино", joinSpoken("", "доброе кино"))
    assertEquals("доброе кино", joinSpoken("   ", "доброе кино"))
    assertEquals("космос из 80-х", joinSpoken("космос ", "из 80-х"))
  }

  @Test
  fun speech_errors_have_human_messages() {
    assertTrue(speechErrorMessage(SpeechRecognizer.ERROR_NO_MATCH)!!.contains("Не расслышали"))
    assertTrue(speechErrorMessage(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)!!.contains("Не расслышали"))
    assertTrue(speechErrorMessage(SpeechRecognizer.ERROR_NETWORK)!!.contains("интернет"))
    assertTrue(speechErrorMessage(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)!!.contains("микрофон"))
    assertNull("свою же остановку ошибкой не показываем", speechErrorMessage(SpeechRecognizer.ERROR_CLIENT))
    assertNotNull(speechErrorMessage(12345))
  }
}
