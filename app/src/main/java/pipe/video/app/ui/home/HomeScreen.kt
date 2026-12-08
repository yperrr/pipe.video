package pipe.video.app.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pipe.video.app.R
import pipe.video.app.ui.theme.MatrixSansRaster
import pipe.video.app.ui.AppViewModel
import pipe.video.app.ui.FetchState
import pipe.video.app.ui.theme.LogoBlue
import pipe.video.app.ui.theme.LogoBlue80

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    appViewModel: AppViewModel,
    initialSharedUrl: String?,
    onSharedUrlConsumed: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val fetchState by appViewModel.fetchState.collectAsState()
    val clipboard = LocalClipboardManager.current
    var url by rememberSaveable { mutableStateOf("") }

    // A link arrived via the Android share sheet → prefill and auto-analyse.
    LaunchedEffect(initialSharedUrl) {
        if (!initialSharedUrl.isNullOrBlank()) {
            url = initialSharedUrl
            appViewModel.fetchInfo(initialSharedUrl)
            onSharedUrlConsumed()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        },
    ) { innerPadding ->
        // The keyboard shrinks the content area (IME insets) instead of panning the
        // whole window, so the top bar and its settings button stay below the status
        // bar. When the remaining height is too short (folded cover screen with the
        // keyboard up), the content scrolls rather than overflowing.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(0.dp))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val logoColor = if (isSystemInDarkTheme()) LogoBlue80 else LogoBlue
                
                    // Same lockup the splash screen settles on: wordmark then logo,
                    // both in the brand colour.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.app_name).uppercase(),
                            style = TextStyle(
                                fontFamily = MatrixSansRaster,
                                fontSize = 24.sp,
                                letterSpacing = 0.8.sp,
                                color = logoColor,
                            ),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Image(
                            painter = painterResource(R.drawable.logo_pipe_video),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(logoColor),
                            modifier = Modifier.size(64.dp),
                        )
                    }
                
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.home_subtitle),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text(stringResource(R.string.url_hint)) },
                            isError = fetchState is FetchState.Error,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Go,
                            ),
                            keyboardActions = KeyboardActions(onGo = { appViewModel.fetchInfo(url) }),
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(onClick = {
                            clipboard.getText()?.text?.let { url = it }
                        }) {
                            Icon(Icons.Filled.ContentPaste, contentDescription = stringResource(R.string.paste))
                        }
                    }

                    (fetchState as? FetchState.Error)?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = it.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Spacer(Modifier.height(24.dp))

                    Button(
                        onClick = { appViewModel.fetchInfo(url) },
                        enabled = fetchState !is FetchState.Loading && url.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (fetchState is FetchState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.height(18.dp).width(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                        Text(stringResource(R.string.fetch))
                    }
                }

                Spacer(Modifier.height(0.dp))
            }
        }
    }
}
