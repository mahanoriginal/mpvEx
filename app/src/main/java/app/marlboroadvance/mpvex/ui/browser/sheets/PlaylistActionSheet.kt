package app.marlboroadvance.mpvex.ui.browser.sheets

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.marlboroadvance.mpvex.database.repository.PlaylistRepository
import kotlinx.coroutines.launch

@Composable
fun PlaylistActionSheet(
  isOpen: Boolean,
  onDismiss: () -> Unit,
  repository: PlaylistRepository,
  context: Context,
  modifier: Modifier = Modifier,
) {
  if (!isOpen) return
  var playlistName by remember { mutableStateOf("") }
  val coroutineScope = rememberCoroutineScope()

  Dialog(onDismissRequest = onDismiss) {
    Card(
      modifier = modifier
        .fillMaxWidth()
        .padding(16.dp),
      shape = MaterialTheme.shapes.extraLarge,
    ) {
      Column(
        modifier = Modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Text(
          text = "Create Playlist",
          style = MaterialTheme.typography.headlineSmall,
        )
        OutlinedTextField(
          value = playlistName,
          onValueChange = { playlistName = it },
          label = { Text("Playlist Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          TextButton(onClick = onDismiss) { Text("Cancel") }
          Spacer(modifier = Modifier.width(8.dp))
          Button(
            onClick = {
              if (playlistName.isNotBlank()) {
                coroutineScope.launch {
                  runCatching {
                    repository.createPlaylist(playlistName.trim())
                    Toast.makeText(context, "Playlist created", Toast.LENGTH_SHORT).show()
                    onDismiss()
                  }.onFailure { e ->
                    Toast.makeText(context, "Failed to create playlist: ${e.message}", Toast.LENGTH_LONG).show()
                  }
                }
              }
            },
            enabled = playlistName.isNotBlank(),
          ) {
            Text("Create")
          }
        }
        Spacer(modifier = Modifier.height(4.dp))
      }
    }
  }
}
