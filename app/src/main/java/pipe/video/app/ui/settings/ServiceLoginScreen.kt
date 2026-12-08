package pipe.video.app.ui.settings

import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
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
import pipe.video.app.data.CookieService
import pipe.video.app.data.CookiesStore
import javax.inject.Inject

@HiltViewModel
class ServiceLoginViewModel @Inject constructor(
    private val cookies: CookiesStore,
) : ViewModel() {
    /** Saves the WebView cookies; true only when a real session was found. */
    fun save(service: CookieService, cookieString: String?): Boolean =
        cookies.saveFromCookieString(service, cookieString)
}

/** Screen title for [service]. */
private fun titleRes(service: CookieService): Int = when (service) {
    CookieService.INSTAGRAM -> R.string.instagram_login_title
    CookieService.YOUTUBE -> R.string.youtube_login_title
}

private fun successRes(service: CookieService): Int = when (service) {
    CookieService.INSTAGRAM -> R.string.instagram_connected
    CookieService.YOUTUBE -> R.string.youtube_connected
}

private fun failureRes(service: CookieService): Int = when (service) {
    CookieService.INSTAGRAM -> R.string.instagram_not_logged_in
    CookieService.YOUTUBE -> R.string.youtube_not_logged_in
}

/**
 * In-app sign-in for one [service]: a WebView pinned to that service's own login
 * domains, whose cookies are handed to [CookiesStore] when the user taps save.
 *
 * Nothing is typed into or read by the app — credentials go straight to the site,
 * and only the resulting session cookies are kept, encrypted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceLoginScreen(
    service: CookieService,
    onDone: () -> Unit,
    viewModel: ServiceLoginViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(titleRes(service))) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    TextButton(onClick = {
                        CookieManager.getInstance().flush()
                        val cookieString = CookieManager.getInstance().getCookie(service.probeUrl)
                        val ok = viewModel.save(service, cookieString)
                        Toast.makeText(
                            context,
                            if (ok) successRes(service) else failureRes(service),
                            Toast.LENGTH_SHORT,
                        ).show()
                        if (ok) onDone()
                    }) { Text(stringResource(R.string.save)) }
                },
            )
        },
    ) { innerPadding ->
        AndroidView(
            // adjustResize under edge-to-edge doesn't shrink the window, so the
            // WebView must be sized above the keyboard to keep login fields visible.
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .fillMaxSize(),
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
                    // Both sites serve a blank page, or refuse sign-in outright, to
                    // the default "wv" WebView user agent.
                    settings.userAgentString =
                        "Mozilla/5.0 (Linux; Android 14; SM-F946B) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                    // This view exists only to sign in: keep it on the service's own
                    // HTTPS domains so a redirect cannot turn it into a
                    // credential-phishing surface.
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean = !service.allows(request.url)
                    }
                    webChromeClient = WebChromeClient()
                    loadUrl(service.loginUrl)
                }
            },
        )
    }
}
