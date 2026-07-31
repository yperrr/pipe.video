package pipe.video.app.ui.carousel

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import pipe.video.app.R
import pipe.video.app.domain.PostItem
import pipe.video.app.share.ShareManager
import pipe.video.app.ui.AppViewModel
import pipe.video.app.ui.ProcessState
import pipe.video.app.ui.editor.VideoPreview
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun CarouselScreen(
    appViewModel: AppViewModel,
    onDone: () -> Unit,
) {
    val items by appViewModel.postItems.collectAsState()
    val processState by appViewModel.processState.collectAsState()
    val settings by appViewModel.settings.collectAsState()
    val context = LocalContext.current
    var deleteAfter by remember(settings.deleteAfterShare) { mutableStateOf(settings.deleteAfterShare) }

    // On returning from a share, delete flagged files and prune the carousel.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) appViewModel.flushDeletionsAndRefresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.carousel_title)) }) },
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                items.isEmpty() && processState is ProcessState.Running -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.carousel_downloading))
                        }
                    }
                }
                items.isEmpty() && processState is ProcessState.Error -> {
                    Text(
                        (processState as ProcessState.Error).message,
                        color = MaterialTheme.colorScheme.error,
                    )
                    DoneButton(onDone)
                }
                items.isEmpty() -> {
                    Text(stringResource(R.string.carousel_all_shared))
                    DoneButton(onDone)
                }
                else -> {
                    val pagerState = rememberPagerState(pageCount = { items.size })
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        pageSpacing = 8.dp,
                    ) { page ->
                        PostItemPage(items[page])
                    }
                    Text(stringResource(R.string.carousel_position, pagerState.currentPage + 1, items.size))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteAfter, onCheckedChange = { deleteAfter = it })
                        Text(stringResource(R.string.delete_after_share))
                    }

                    val current = items.getOrNull(pagerState.currentPage)
                    Button(
                        onClick = {
                            current?.let { item ->
                                ShareManager.shareFile(
                                    context = context,
                                    file = File(item.filePath),
                                    mime = if (item.isImage) "image/*" else "video/*",
                                    onTargetChosen = {
                                        if (deleteAfter) appViewModel.scheduleDeleteAfterShare(item.filePath)
                                    },
                                )
                            }
                        },
                        enabled = current != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.share))
                    }
                    DoneButton(onDone)
                }
            }
        }
    }
}

@UnstableApi
@Composable
private fun PostItemPage(item: PostItem) {
    if (item.isImage) {
        AsyncImage(
            model = File(item.filePath),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        val context = LocalContext.current
        val player = remember(item.filePath) { ExoPlayer.Builder(context).build() }
        DisposableEffect(item.filePath) {
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(item.filePath))))
            player.prepare()
            onDispose { player.release() }
        }
        VideoPreview(player = player, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun DoneButton(onDone: () -> Unit) {
    TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.done))
    }
}
