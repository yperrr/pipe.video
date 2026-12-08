package pipe.video.app.ui.update

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import pipe.video.app.BuildConfig
import pipe.video.app.R
import pipe.video.app.data.AppRelease
import pipe.video.app.data.AppUpdateState
import java.text.NumberFormat

/**
 * The "new version" prompt, shown above every screen. It follows the shared
 * update state, so the same dialog offers the release, shows the download and
 * reports a failure; once the APK is ready the system installer takes over.
 */
@Composable
fun AppUpdateDialog(viewModel: AppUpdateViewModel = hiltViewModel()) {
    val visible by viewModel.promptVisible.collectAsState()
    val state by viewModel.state.collectAsState()
    if (!visible) return

    when (val s = state) {
        is AppUpdateState.Available -> AlertDialog(
            onDismissRequest = { viewModel.dismissPrompt() },
            icon = { Icon(Icons.Filled.NewReleases, contentDescription = null) },
            title = { Text(stringResource(R.string.app_update_title)) },
            text = { ReleaseSummary(s.release) },
            confirmButton = {
                TextButton(onClick = viewModel::startDownload) {
                    Text(stringResource(R.string.app_update_install))
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { viewModel.dismissPrompt(skipVersion = true) }) {
                        Text(stringResource(R.string.app_update_skip))
                    }
                    TextButton(onClick = { viewModel.dismissPrompt() }) {
                        Text(stringResource(R.string.app_update_later))
                    }
                }
            },
        )

        is AppUpdateState.Downloading -> AlertDialog(
            // Leaving the dialog only hides it: the download carries on and
            // the installer opens when it is done.
            onDismissRequest = { viewModel.dismissPrompt() },
            title = { Text(stringResource(R.string.app_update_downloading)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.fraction < 0f) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(
                            progress = { s.fraction },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            NumberFormat.getPercentInstance().format(s.fraction),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissPrompt() }) {
                    Text(stringResource(R.string.app_update_hide))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelDownload) {
                    Text(stringResource(R.string.app_update_cancel))
                }
            },
        )

        is AppUpdateState.ReadyToInstall -> AlertDialog(
            onDismissRequest = { viewModel.dismissPrompt() },
            icon = { Icon(Icons.Filled.NewReleases, contentDescription = null) },
            title = { Text(stringResource(R.string.app_update_title)) },
            text = { ReleaseSummary(s.release) },
            confirmButton = {
                TextButton(onClick = viewModel::requestInstall) {
                    Text(stringResource(R.string.app_update_install))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissPrompt() }) {
                    Text(stringResource(R.string.app_update_later))
                }
            },
        )

        is AppUpdateState.Failed -> AlertDialog(
            onDismissRequest = { viewModel.dismissPrompt() },
            title = { Text(stringResource(R.string.app_update_failed_title)) },
            text = { Text(s.message) },
            confirmButton = {
                if (s.release != null) {
                    TextButton(onClick = viewModel::startDownload) {
                        Text(stringResource(R.string.app_update_retry))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissPrompt() }) {
                    Text(stringResource(R.string.app_update_close))
                }
            },
        )

        // Nothing to offer: a check is running, or found nothing.
        else -> Unit
    }
}

/** Versions, download size and the release notes, scrollable when long. */
@Composable
private fun ReleaseSummary(release: AppRelease) {
    val context = LocalContext.current
    val size = if (release.apkSize > 0) {
        Formatter.formatShortFileSize(context, release.apkSize)
    } else {
        "?"
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(
                R.string.app_update_message,
                release.version,
                BuildConfig.VERSION_NAME,
                size,
            ),
        )
        val notes = plainNotes(release.notes)
        if (notes.isNotEmpty()) {
            Text(
                notes,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState()),
            )
        }
    }
}

/** Release notes are GitHub Markdown; drop the heading marks, keep the rest. */
private fun plainNotes(markdown: String): String =
    markdown.lineSequence()
        .map { it.trimEnd().replace(Regex("^#{1,6}\\s+"), "") }
        .joinToString("\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
