@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.shelf.tv.ui.collection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.shelf.tv.ui.designsystem.ShelfButton
import app.shelf.tv.ui.designsystem.ShelfColors
import app.shelf.tv.ui.designsystem.ShelfSpacing
import app.shelf.tv.ui.designsystem.ShelfTextField
import app.shelf.tv.ui.requestFocusWhenReady

@Composable
fun RenameDialog(initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
  var value by remember { mutableStateOf(initial) }
  val inputFocus = remember { FocusRequester() }
  Dialog(onDismissRequest = onDismiss) {
    Column(
      Modifier.width(560.dp)
        .background(ShelfColors.SurfaceRaised, RoundedCornerShape(20.dp))
        .padding(ShelfSpacing.L),
      verticalArrangement = Arrangement.spacedBy(ShelfSpacing.M),
    ) {
      Text("Название коллекции", style = MaterialTheme.typography.headlineSmall)
      ShelfTextField(
        value = value,
        onValueChange = { value = it },
        placeholder = "Название",
        onDone = { onConfirm(value) },
        modifier = Modifier.fillMaxWidth().focusRequester(inputFocus),
      )
      Row(horizontalArrangement = Arrangement.spacedBy(ShelfSpacing.M)) {
        ShelfButton("Отмена", onDismiss)
        ShelfButton("Сохранить", { onConfirm(value) }, primary = true)
      }
    }
  }
  LaunchedEffect(Unit) { inputFocus.requestFocusWhenReady() }
}
