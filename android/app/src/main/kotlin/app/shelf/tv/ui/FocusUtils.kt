package app.shelf.tv.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester

/** Запрашивает фокус, дожидаясь пока элемент появится в композиции (ленивые списки). */
suspend fun FocusRequester.requestFocusWhenReady(attempts: Int = 8): Boolean {
  repeat(attempts) {
    if (runCatching { requestFocus() }.getOrDefault(false)) return true
    withFrameNanos {}
  }
  return false
}

suspend fun LazyListState.scrollToAndFocus(index: Int, requester: FocusRequester): Boolean {
  scrollToItem(index)
  return requester.requestFocusWhenReady()
}

suspend fun LazyGridState.scrollToAndFocus(index: Int, requester: FocusRequester): Boolean {
  scrollToItem(index)
  return requester.requestFocusWhenReady()
}
