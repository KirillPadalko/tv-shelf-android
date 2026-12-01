package app.shelf.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.shelf.tv.ui.designsystem.BackIcon
import app.shelf.tv.ui.designsystem.SearchIcon
import app.shelf.tv.ui.designsystem.ShelfButton
import app.shelf.tv.ui.designsystem.ShelfColors
import app.shelf.tv.ui.designsystem.ShelfIconButton
import app.shelf.tv.ui.designsystem.ShelfSpacing
import app.shelf.tv.ui.designsystem.ShelfTextField
import app.shelf.tv.ui.requestFocusWhenReady

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val focusManager = LocalFocusManager.current
  val inputFocus = remember { FocusRequester() }
  LaunchedEffect(Unit) { inputFocus.requestFocusWhenReady() }
  LaunchedEffect(state.saved) { if (state.saved) onBack() }

  Column(
    Modifier.fillMaxSize()
      .padding(horizontal = ShelfSpacing.ScreenHorizontal, vertical = ShelfSpacing.ScreenVertical)
      .testTag("settings-screen"),
    verticalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.S)) {
      ShelfIconButton(onClick = onBack, description = "Назад", modifier = Modifier.testTag("back-button")) { BackIcon() }
      Text("Главная", style = MaterialTheme.typography.titleMedium, color = ShelfColors.OnSurfaceMuted)
    }
    Text("Домашний сервер", style = MaterialTheme.typography.displaySmall, color = ShelfColors.OnSurface)
    Text(
      "Адрес компьютера в вашей сети, где работает Movie Home Server. Фильмы с него появятся во вкладке " +
        "«Библиотека», а запускаться будут во внешнем плеере (например, VLC). Телевизор и сервер должны быть в одной сети.",
      style = MaterialTheme.typography.bodyLarge,
      color = ShelfColors.OnSurfaceMuted,
      modifier = Modifier.fillMaxWidth(0.8f),
    )
    ShelfTextField(
      value = state.input,
      onValueChange = viewModel::setInput,
      placeholder = "Например: http://192.168.1.50:8000",
      onDone = { focusManager.moveFocus(FocusDirection.Down) },
      leadingIcon = { SearchIcon(tint = ShelfColors.OnSurfaceMuted) },
      modifier = Modifier.fillMaxWidth().focusRequester(inputFocus).testTag("server-input"),
    )
    when (val status = state.status) {
      CheckStatus.Idle -> Unit
      CheckStatus.Checking -> Text("Проверяем…", style = MaterialTheme.typography.bodyLarge, color = ShelfColors.OnSurfaceMuted, modifier = Modifier.testTag("check-status"))
      CheckStatus.Ok -> Text("Сервер доступен", style = MaterialTheme.typography.bodyLarge, color = ShelfColors.Accent, modifier = Modifier.testTag("check-status"))
      is CheckStatus.Failed -> Text(status.message, style = MaterialTheme.typography.bodyLarge, color = ShelfColors.Danger, modifier = Modifier.testTag("check-status"))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M)) {
      ShelfButton("Сохранить", viewModel::save, primary = true, modifier = Modifier.testTag("save-button"))
      ShelfButton("Проверить", viewModel::check, modifier = Modifier.testTag("check-button"))
    }
    Text(
      "Пустое поле отключает библиотеку.",
      style = MaterialTheme.typography.labelMedium,
      color = ShelfColors.OnSurfaceMuted,
    )
  }
}
