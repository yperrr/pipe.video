package pipe.video.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import pipe.video.app.data.ClipStorage
import pipe.video.app.ui.AppViewModel
import javax.inject.Inject
import pipe.video.app.ui.foldable.rememberDevicePosture
import pipe.video.app.ui.navigation.PipeNavHost
import pipe.video.app.ui.theme.PipeVideoTheme
import pipe.video.app.util.extractUrl

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var clipStorage: ClipStorage

    private val sharedUrl = MutableStateFlow<String?>(null)

    override fun onResume() {
        super.onResume()
        // The user is back from sharing → safe to delete clips flagged for cleanup.
        clipStorage.flushPendingDeletes()
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val posture by rememberDevicePosture(this)
            val incomingUrl by sharedUrl.collectAsState()
            val appViewModel: AppViewModel = hiltViewModel()

            val notifLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { /* best-effort: processing still runs without the notification */ }
            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            PipeVideoTheme {
                PipeNavHost(
                    appViewModel = appViewModel,
                    windowSizeClass = windowSizeClass,
                    devicePosture = posture,
                    initialSharedUrl = incomingUrl,
                    onSharedUrlConsumed = { sharedUrl.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            extractUrl(intent.getStringExtra(Intent.EXTRA_TEXT))?.let { sharedUrl.value = it }
        }
    }
}
