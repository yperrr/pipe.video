package pipe.video.app.ui.result

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import pipe.video.app.R
import pipe.video.app.share.ShareManager
import pipe.video.app.ui.AppViewModel
import pipe.video.app.ui.ProcessState
import pipe.video.app.ui.editor.VideoPreview
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ResultScreen(
    appViewModel: AppViewModel,
    onDone: () -> Unit,
) {
    val processState by appViewModel.processState.collectAsState()
    val settings by appViewModel.settings.collectAsState()
    val context = LocalContext.current
    val clip = (processState as? ProcessState.Done)?.clip

    var deleteAfter by remember(settings.deleteAfterShare) { mutableStateOf(settings.deleteAfterShare) }

    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) {
        clip?.let {
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(it.filePath))))
            player.prepare()
        }
        onDispose { player.release() }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.share)) }) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (clip == null) {
                Text(stringResource(R.string.error_generic))
                return@Column
            }

            if (clip.format.isGif) {
                // ExoPlayer doesn't decode GIFs — dedicated frame-accurate player.
                GifPreview(
                    path = clip.filePath,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            } else {
                VideoPreview(player = player, modifier = Modifier.weight(1f))
            }

            Text(
                text = when {
                    clip.sizeBytes <= 0 -> stringResource(R.string.size_unknown)
                    clip.sizeBytes >= 1024 * 1024 -> stringResource(
                        R.string.size_mb,
                        String.format(Locale.getDefault(), "%.1f", clip.sizeBytes / (1024.0 * 1024.0)),
                    )
                    else -> stringResource(
                        R.string.size_kb,
                        String.format(Locale.getDefault(), "%.0f", clip.sizeBytes / 1024.0),
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = deleteAfter, onCheckedChange = { deleteAfter = it })
                Text(stringResource(R.string.delete_after_share))
            }

            Button(
                onClick = {
                    ShareManager.share(context, clip, onTargetChosen = {
                        if (deleteAfter) appViewModel.scheduleDeleteAfterShare(clip.filePath)
                    })
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.share))
            }

            TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.done))
            }
        }
    }
}

