package pipe.video.app.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pipe.video.app.R
import pipe.video.app.domain.OutputFormat

private val VIDEO_QUALITIES = listOf(
    OutputFormat.VIDEO_MAX,
    OutputFormat.VIDEO_1080,
    OutputFormat.VIDEO_720,
    OutputFormat.VIDEO_480,
    OutputFormat.VIDEO_360,
)

@Composable
private fun qualityLabel(format: OutputFormat): String =
    format.maxHeight?.let { "${it}p" } ?: stringResource(R.string.quality_max)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FormatPicker(
    selected: OutputFormat,
    onSelect: (OutputFormat) -> Unit,
    modifier: Modifier = Modifier,
    disableVideo: Boolean = false,
) {
    // Remember the last chosen video quality so toggling back from MP3 restores it.
    var lastVideoName by rememberSaveable { mutableStateOf(OutputFormat.VIDEO_MAX.name) }
    LaunchedEffect(selected) { if (selected.isVideo && !selected.isGif) lastVideoName = selected.name }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.format_title), style = MaterialTheme.typography.titleMedium)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = selected.isVideo && !selected.isGif,
                enabled = !disableVideo,
                onClick = { onSelect(OutputFormat.valueOf(lastVideoName)) },
                label = { Text(stringResource(R.string.format_video)) },
                leadingIcon = { Icon(Icons.Filled.Movie, contentDescription = null) },
            )
            FilterChip(
                selected = selected.isGif,
                enabled = !disableVideo,
                onClick = { onSelect(OutputFormat.GIF) },
                label = { Text(stringResource(R.string.format_gif)) },
                leadingIcon = { Icon(Icons.Filled.Gif, contentDescription = null) },
            )
            FilterChip(
                selected = selected.isAudioOnly,
                onClick = { onSelect(OutputFormat.MP3) },
                label = { Text(stringResource(R.string.format_mp3)) },
                leadingIcon = { Icon(Icons.Filled.Audiotrack, contentDescription = null) },
            )
            FilterChip(
                selected = selected.isMix,
                onClick = { onSelect(OutputFormat.MIX) },
                label = { Text(stringResource(R.string.format_mix)) },
                leadingIcon = { Icon(Icons.Filled.Layers, contentDescription = null) },
            )
        }

        if (selected.isVideo && !selected.isGif) {
            var expanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it },
            ) {
                OutlinedTextField(
                    value = qualityLabel(selected),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.quality)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    VIDEO_QUALITIES.forEach { q ->
                        DropdownMenuItem(
                            text = { Text(qualityLabel(q)) },
                            onClick = {
                                onSelect(q)
                                expanded = false
                            },
                        )
                    }
                }
            }
        }
    }
}
