package pipe.video.app.ui.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import pipe.video.app.BuildConfig
import pipe.video.app.R
import pipe.video.app.data.AppUpdateState
import pipe.video.app.data.CookieService
import pipe.video.app.data.DEFAULT_YOUTUBE_CLIENTS
import pipe.video.app.data.UpdateChannel
import pipe.video.app.domain.OutputFormat
import pipe.video.app.ui.update.AppUpdateViewModel
import java.text.NumberFormat

private const val KOFI_URL = "https://ko-fi.com/sabata"

/** Languages the app ships translations for; must mirror res/xml/locales_config.xml. */
private val LANGUAGES = listOf(
    "" to R.string.language_system,
    "en" to R.string.language_en,
    "fr" to R.string.language_fr,
    "es" to R.string.language_es,
    "de" to R.string.language_de,
    "it" to R.string.language_it,
    "pt-BR" to R.string.language_pt_br,
    "ru" to R.string.language_ru,
    "tr" to R.string.language_tr,
    "ar" to R.string.language_ar,
    "hi" to R.string.language_hi,
    "ja" to R.string.language_ja,
    "zh-CN" to R.string.language_zh_cn,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenLogin: (CookieService) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    appUpdateViewModel: AppUpdateViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val connected by viewModel.connected.collectAsState()

    // Re-read every service’s connection state when returning from a login screen.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshConnections()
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
                // adjustResize: keep focused fields above the keyboard.
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsSection(R.string.settings_section_language, Icons.Filled.Language) {
                LanguagePicker()
            }

            SettingsSection(R.string.settings_section_output, Icons.Filled.Movie) {
                Text(
                    stringResource(R.string.settings_default_format),
                    style = MaterialTheme.typography.labelLarge,
                )
                Column(Modifier.selectableGroup()) {
                    OutputFormat.entries.forEach { format ->
                        FormatOption(format, settings.defaultFormat, viewModel::setDefaultFormat)
                    }
                }
            }

            SettingsSection(R.string.settings_section_editing, Icons.Filled.Crop) {
                SwitchRow(
                    label = stringResource(R.string.settings_default_crop),
                    checked = settings.autoCrop,
                    onCheckedChange = viewModel::setAutoCrop,
                )
                SwitchRow(
                    label = stringResource(R.string.settings_scroll_title),
                    checked = settings.scrollTitle,
                    onCheckedChange = viewModel::setScrollTitle,
                )
            }

            SettingsSection(R.string.settings_section_sharing, Icons.Filled.Share) {
                SwitchRow(
                    label = stringResource(R.string.settings_default_delete),
                    checked = settings.deleteAfterShare,
                    onCheckedChange = viewModel::setDeleteAfterShare,
                )
            }

            SettingsSection(R.string.settings_instagram, Icons.Filled.Tune) {
                SignInRow(
                    service = CookieService.INSTAGRAM,
                    isConnected = CookieService.INSTAGRAM in connected,
                    hintRes = R.string.instagram_hint,
                    connectedHintRes = R.string.instagram_connected_hint,
                    onSignIn = onOpenLogin,
                    onSignOut = viewModel::disconnect,
                )
            }

            SettingsSection(R.string.settings_section_app, Icons.Filled.NewReleases) {
                AppUpdateSection(
                    viewModel = appUpdateViewModel,
                    autoCheck = settings.appUpdateCheck,
                    onAutoCheckChange = viewModel::setAppUpdateCheck,
                )
            }

            SettingsSection(R.string.settings_section_maintenance, Icons.Filled.SystemUpdate) {
                Text(
                    stringResource(R.string.settings_update_hint),
                    style = MaterialTheme.typography.bodySmall,
                )
                SwitchRow(
                    label = stringResource(R.string.settings_channel_nightly),
                    checked = settings.updateChannel == UpdateChannel.NIGHTLY,
                    onCheckedChange = viewModel::setNightlyChannel,
                )
                Text(
                    stringResource(R.string.settings_channel_nightly_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = viewModel::updateBinary,
                        enabled = updateState !is UpdateState.Running,
                    ) {
                        Text(stringResource(R.string.settings_update_ytdlp))
                    }
                    if (updateState is UpdateState.Running) {
                        Spacer(Modifier.width(12.dp))
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
                (updateState as? UpdateState.Result)?.let {
                    Text(it.message, style = MaterialTheme.typography.bodySmall)
                }
            }

            SettingsSection(R.string.settings_section_youtube, Icons.Filled.SmartDisplay) {
                SignInRow(
                    service = CookieService.YOUTUBE,
                    isConnected = CookieService.YOUTUBE in connected,
                    hintRes = R.string.youtube_hint,
                    connectedHintRes = R.string.youtube_connected_hint,
                    onSignIn = onOpenLogin,
                    onSignOut = viewModel::disconnect,
                )
                HorizontalDivider()
                Text(
                    stringResource(R.string.settings_yt_clients_hint),
                    style = MaterialTheme.typography.bodySmall,
                )
                // Local state, committed on every keystroke would rewrite DataStore
                // mid-word; the field is free text because the valid client names
                // are yt-dlp's to define, not ours to enumerate.
                var clients by remember(settings.youtubeClients) {
                    mutableStateOf(settings.youtubeClients)
                }
                OutlinedTextField(
                    value = clients,
                    onValueChange = {
                        clients = it
                        viewModel.setYoutubeClients(it)
                    },
                    label = { Text(stringResource(R.string.settings_yt_clients)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (clients.trim() != DEFAULT_YOUTUBE_CLIENTS) {
                    OutlinedButton(onClick = {
                        clients = DEFAULT_YOUTUBE_CLIENTS
                        viewModel.setYoutubeClients(DEFAULT_YOUTUBE_CLIENTS)
                    }) {
                        Text(stringResource(R.string.settings_yt_clients_reset))
                    }
                }
            }

            // Deliberately not a section: a quiet footer line, last thing on the
            // page, so it never competes with an actual setting.
            val uriHandler = LocalUriHandler.current
            Text(
                text = stringResource(R.string.settings_support),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { uriHandler.openUri(KOFI_URL) }
                    .padding(vertical = 8.dp),
            )
        }
    }
}

/** Installed version, the automatic-check switch and a manual check / install button. */
@Composable
private fun ColumnScope.AppUpdateSection(
    viewModel: AppUpdateViewModel,
    autoCheck: Boolean,
    onAutoCheckChange: (Boolean) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    Text(
        stringResource(R.string.settings_app_version, BuildConfig.VERSION_NAME, BuildConfig.BUILD_NUMBER),
        style = MaterialTheme.typography.bodyMedium,
    )
    if (!viewModel.supported) {
        Text(
            stringResource(R.string.settings_app_update_dev_build),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    SwitchRow(
        label = stringResource(R.string.settings_app_update_auto),
        checked = autoCheck,
        onCheckedChange = onAutoCheckChange,
    )
    Text(
        stringResource(R.string.settings_app_update_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    when (val s = state) {
        is AppUpdateState.Available -> OutlinedButton(onClick = {
            viewModel.showPrompt()
            viewModel.startDownload()
        }) {
            Text(stringResource(R.string.settings_app_update_to, s.release.version))
        }

        is AppUpdateState.Downloading -> {
            Text(
                stringResource(R.string.app_update_downloading),
                style = MaterialTheme.typography.bodySmall,
            )
            if (s.fraction < 0f) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth())
                Text(
                    NumberFormat.getPercentInstance().format(s.fraction),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedButton(onClick = viewModel::cancelDownload) {
                Text(stringResource(R.string.app_update_cancel))
            }
        }

        is AppUpdateState.ReadyToInstall -> OutlinedButton(onClick = viewModel::requestInstall) {
            Text(stringResource(R.string.settings_app_update_to, s.release.version))
        }

        else -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = viewModel::checkNow,
                    enabled = s !is AppUpdateState.Checking,
                ) {
                    Text(stringResource(R.string.settings_app_update_check))
                }
                if (s is AppUpdateState.Checking) {
                    Spacer(Modifier.width(12.dp))
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
            when (s) {
                is AppUpdateState.UpToDate -> Text(
                    stringResource(R.string.settings_app_update_up_to_date),
                    style = MaterialTheme.typography.bodySmall,
                )
                is AppUpdateState.Failed -> Text(
                    s.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                else -> Unit
            }
        }
    }
}

/** Sign in / sign out for one service, with the hint that matches its state. */
@Composable
private fun SignInRow(
    service: CookieService,
    isConnected: Boolean,
    hintRes: Int,
    connectedHintRes: Int,
    onSignIn: (CookieService) -> Unit,
    onSignOut: (CookieService) -> Unit,
) {
    Text(
        stringResource(if (isConnected) connectedHintRes else hintRes),
        style = MaterialTheme.typography.bodySmall,
    )
    OutlinedButton(
        onClick = { if (isConnected) onSignOut(service) else onSignIn(service) },
    ) {
        Text(stringResource(if (isConnected) R.string.sign_out else R.string.sign_in))
    }
}

/** A titled card grouping related settings. */
@Composable
private fun SettingsSection(
    titleRes: Int,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Per-app language selector. Backed by AppCompatDelegate, so the choice survives
 * restarts and shows up in Android 13+ system settings; an empty tag means
 * "follow the system language".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguagePicker() {
    var expanded by remember { mutableStateOf(false) }
    val currentTag = AppCompatDelegate.getApplicationLocales()
        .takeIf { !it.isEmpty }?.get(0)?.toLanguageTag().orEmpty()
    // Match "fr-FR" against our "fr" entry, and "zh-CN"/"pt-BR" exactly.
    val selected = LANGUAGES.firstOrNull { (tag, _) ->
        tag.isNotEmpty() && (currentTag == tag || currentTag.startsWith("$tag-"))
    } ?: LANGUAGES.first()

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = stringResource(selected.second),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.settings_language)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            LANGUAGES.forEach { (tag, labelRes) ->
                DropdownMenuItem(
                    text = { Text(stringResource(labelRes)) },
                    onClick = {
                        AppCompatDelegate.setApplicationLocales(
                            if (tag.isEmpty()) {
                                LocaleListCompat.getEmptyLocaleList()
                            } else {
                                LocaleListCompat.forLanguageTags(tag)
                            },
                        )
                        expanded = false
                    },
                )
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
    // Mix and GIF are not video *qualities*: label them on their own, otherwise
    // they'd render as duplicate "Best available" / "480p" entries.
    val label = when {
        format.isGif -> stringResource(R.string.format_gif)
        format.isMix -> stringResource(R.string.format_mix)
        format.isAudioOnly -> stringResource(R.string.format_mp3)
        format.maxHeight == null ->
            stringResource(R.string.format_video) + " · " + stringResource(R.string.quality_max)
        else -> stringResource(R.string.format_video) + " · ${format.maxHeight}p"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect(format) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = format == selected, onClick = { onSelect(format) })
        Text(label)
    }
}
