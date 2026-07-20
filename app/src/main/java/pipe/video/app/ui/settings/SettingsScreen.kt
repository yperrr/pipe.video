package pipe.video.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import pipe.video.app.R
import pipe.video.app.domain.OutputFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenInstagramLogin: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val instagramConnected by viewModel.instagramConnected.collectAsState()

    // Refresh Instagram connection state when returning from the login screen.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshInstagram()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.settings_default_format), style = MaterialTheme.typography.titleMedium)
            Column(Modifier.selectableGroup()) {
                OutputFormat.entries.forEach { format ->
                    FormatOption(format, settings.defaultFormat, viewModel::setDefaultFormat)
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.settings_default_delete))
                Switch(
                    checked = settings.deleteAfterShare,
                    onCheckedChange = viewModel::setDeleteAfterShare,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.settings_default_crop))
                Switch(
                    checked = settings.autoCrop,
                    onCheckedChange = viewModel::setAutoCrop,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.settings_scroll_title))
                Switch(
                    checked = settings.scrollTitle,
                    onCheckedChange = viewModel::setScrollTitle,
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.settings_instagram))
                if (instagramConnected) {
                    OutlinedButton(onClick = viewModel::disconnectInstagram) {
                        Text(stringResource(R.string.instagram_disconnect))
                    }
                } else {
                    OutlinedButton(onClick = onOpenInstagramLogin) {
                        Text(stringResource(R.string.instagram_connect))
                    }
                }
            }
            Text(
                stringResource(
                    if (instagramConnected) R.string.instagram_connected_hint
                    else R.string.instagram_hint,
                ),
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider()

            OutlinedButton(
                onClick = viewModel::updateBinary,
                enabled = updateState !is UpdateState.Running,
            ) {
                Text(stringResource(R.string.settings_update_ytdlp))
            }
            when (val s = updateState) {
                is UpdateState.Running -> Text("Mise à jour en cours…", style = MaterialTheme.typography.bodySmall)
                is UpdateState.Result -> Text(s.message, style = MaterialTheme.typography.bodySmall)
                UpdateState.Idle -> Unit
            }
        }
    }
}

@Composable
private fun FormatOption(
    format: OutputFormat,
    selected: OutputFormat,
    onSelect: (OutputFormat) -> Unit,
) {
    val label = when {
        format.isAudioOnly -> stringResource(R.string.format_mp3)
        format.maxHeight == null -> stringResource(R.string.format_video) + " · " + stringResource(R.string.quality_max)
        else -> stringResource(R.string.format_video) + " · ${format.maxHeight}p"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = format == selected, onClick = { onSelect(format) })
        Text(label)
    }
}
