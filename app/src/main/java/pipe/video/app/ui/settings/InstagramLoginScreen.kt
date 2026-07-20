package pipe.video.app.ui.settings

import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import pipe.video.app.R
import pipe.video.app.data.CookiesStore
import javax.inject.Inject

@HiltViewModel
class InstagramLoginViewModel @Inject constructor(
    private val cookies: CookiesStore,
) : ViewModel() {
    /** Saves the WebView cookies; true only if a real session (sessionid) was found. */
    fun save(cookieString: String?): Boolean = cookies.saveFromCookieString(cookieString)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstagramLoginScreen(
    onDone: () -> Unit,
    viewModel: InstagramLoginViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.instagram_login_title)) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    TextButton(onClick = {
                        CookieManager.getInstance().flush()
                        val cookieString = CookieManager.getInstance().getCookie("https://www.instagram.com")
                        val ok = viewModel.save(cookieString)
                        Toast.makeText(
                            context,
                            if (ok) R.string.instagram_connected else R.string.instagram_not_logged_in,
                            Toast.LENGTH_SHORT,
                        ).show()
                        if (ok) onDone()
                    }) { Text(stringResource(R.string.save)) }
                },
            )
        },
    ) { innerPadding ->
        AndroidView(
            modifier = Modifier.padding(innerPadding).fillMaxSize(),
            factory = { ctx ->
                CookieManager.getInstance().setAcceptCookie(true)
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    // Instagram serves a blank page to the default "wv" WebView UA.
                    settings.userAgentString =
                        "Mozilla/5.0 (Linux; Android 14; SM-F946B) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                    loadUrl("https://www.instagram.com/accounts/login/")
                }
            },
        )
    }
}
