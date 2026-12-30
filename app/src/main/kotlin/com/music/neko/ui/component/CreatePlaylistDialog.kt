package neko.music.app.ui.component

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.music.innertube.YouTube
import neko.music.app.LocalDatabase
import neko.music.app.R
import neko.music.app.constants.InnerTubeCookieKey
import neko.music.app.db.entities.PlaylistEntity
import neko.music.app.extensions.isSyncEnabled
import neko.music.app.utils.rememberPreference
import java.time.LocalDateTime
import java.util.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CreatePlaylistDialog(
  onDismiss: () -> Unit,
  initialTextFieldValue: String? = null,
  allowSyncing: Boolean = false,
  isLocal: Boolean = false,
  onPlaylistCreated: ((String) -> Unit)? = null,
) {
  val database = LocalDatabase.current
  val coroutineScope = rememberCoroutineScope()

  TextFieldDialog(
    title = { Text(text = stringResource(R.string.create_playlist)) },
    initialTextFieldValue = TextFieldValue(initialTextFieldValue ?: ""),
    onDismiss = onDismiss,
    onDone = { playlistName ->
      coroutineScope.launch(Dispatchers.IO) {
        val playlistEntity =
          PlaylistEntity(
            name = playlistName,
            browseId = null,
            bookmarkedAt = LocalDateTime.now(),
            isEditable = true,
            isLocal = isLocal,
          )

        database.query { insert(playlistEntity) }

        withContext(Dispatchers.Main) { onPlaylistCreated?.invoke(playlistEntity.id) }
      }
    },
  )
}
