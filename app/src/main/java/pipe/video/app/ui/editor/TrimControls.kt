package pipe.video.app.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import pipe.video.app.R
import pipe.video.app.domain.TrimRange
import pipe.video.app.util.TimeCode

@Composable
fun TrimControls(
    trimRange: TrimRange,
    durationMs: Long,
    onTrimChange: (TrimRange) -> Unit,
    onPlaySelection: () -> Unit,
    onSetStartToPlayhead: () -> Unit,
    onSetEndToPlayhead: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.trim_title), style = MaterialTheme.typography.titleMedium)

        val total = durationMs.coerceAtLeast(1).toFloat()
        RangeSlider(
            value = trimRange.startMs.toFloat()..trimRange.endMs.toFloat(),
            onValueChange = { range ->
                onTrimChange(TrimRange(range.start.toLong(), range.endInclusive.toLong()))
            },
            valueRange = 0f..total,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.duration) + " · " + TimeCode.format(trimRange.durationMs),
                style = MaterialTheme.typography.labelLarge,
            )
            OutlinedButton(onClick = onPlaySelection) {
                Icon(Icons.Filled.PlayCircle, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.play_selection))
            }
        }

        TimecodeField(
            label = stringResource(R.string.start),
            valueMs = trimRange.startMs,
            onCommit = { onTrimChange(trimRange.copy(startMs = it)) },
            onNudge = { delta -> onTrimChange(trimRange.copy(startMs = trimRange.startMs + delta)) },
            onSetFromPlayhead = onSetStartToPlayhead,
        )
        TimecodeField(
            label = stringResource(R.string.end),
            valueMs = trimRange.endMs,
            onCommit = { onTrimChange(trimRange.copy(endMs = it)) },
            onNudge = { delta -> onTrimChange(trimRange.copy(endMs = trimRange.endMs + delta)) },
            onSetFromPlayhead = onSetEndToPlayhead,
        )
    }
}

/**
 * A single editable timecode with fine-nudge buttons (±0.1s, ±1s). The text is
 * editable directly so the user can type a precise `HH:MM:SS.mmm` value.
 */
@Composable
private fun TimecodeField(
    label: String,
    valueMs: Long,
    onCommit: (Long) -> Unit,
    onNudge: (Long) -> Unit,
    onSetFromPlayhead: () -> Unit,
) {
    // Local editable text, re-synced whenever the source value changes.
    var text by remember(valueMs) { mutableStateOf(TimeCode.format(valueMs)) }
    // Committing only on the IME "Done" action loses a typed timecode the moment
    // focus moves elsewhere - the field keeps showing it while the trim range has
    // silently stayed put. Commit on the way out too, and put back the real value
    // when what was typed cannot be parsed.
    var hadFocus by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { state ->
                    if (hadFocus && !state.isFocused) {
                        val parsed = TimeCode.parse(text)
                        if (parsed != null) onCommit(parsed) else text = TimeCode.format(valueMs)
                    }
                    hadFocus = state.isFocused
                },
            singleLine = true,
            label = { Text(label) },
            trailingIcon = {
                IconButton(onClick = onSetFromPlayhead) {
                    Icon(
                        Icons.Filled.MyLocation,
                        contentDescription = stringResource(R.string.set_from_playhead),
                    )
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                TimeCode.parse(text)?.let(onCommit)
            }),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NudgeButton("-1 s", Modifier.weight(1f)) { onNudge(-1000) }
            NudgeButton("-0,1", Modifier.weight(1f)) { onNudge(-100) }
            NudgeButton("+0,1", Modifier.weight(1f)) { onNudge(100) }
            NudgeButton("+1 s", Modifier.weight(1f)) { onNudge(1000) }
        }
    }
}

@Composable
private fun RowScope.NudgeButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        modifier = modifier,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
