package pipe.video.app.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pipe.video.app.R
import pipe.video.app.ui.theme.IbmPlexMono
import pipe.video.app.ui.theme.LogoBlue
import pipe.video.app.ui.theme.LogoBlue80
import pipe.video.app.ui.theme.MatrixSansRaster
import pipe.video.app.ui.theme.PipeVideoTheme

// Whole intro, in milliseconds. A tap ends it early.
private const val DURATION_MS = 3000

// Storyboard, as fractions of DURATION_MS:
//   0 → 0.25   the logo fades in, centred on the screen
//   0.25 → 0.66  the wordmark slides out from behind the logo, leftwards
//   0.66 → 0.93  the whole lockup shifts back so logo + wordmark end up centred
//   0.66 → 1     version and build number rise into place at the bottom
private const val LOGO_IN_END = 0.25f
private const val TITLE_START = 0.25f
private const val TITLE_END = 0.66f
private const val DEPLOY_START = 0.66f
private const val DEPLOY_END = 0.93f
private const val FOOTER_START = 0.66f

private val LogoSize = 104.dp
private val TitleGap = 16.dp

private val MonoStyle = TextStyle(
    fontFamily = IbmPlexMono,
    fontSize = 13.sp,
    letterSpacing = 0.5.sp,
)

/**
 * Animated launch screen: logo first, then the wordmark unfolding out of it, then
 * the version / build footer. [onFinished] fires when the animation completes or
 * as soon as the user taps to skip it.
 */
@Composable
fun SplashScreen(
    versionName: String,
    buildNumber: String,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(durationMillis = DURATION_MS, easing = LinearEasing))
        onFinished()
    }

    SplashContent(
        progress = progress.value,
        versionName = versionName,
        buildNumber = buildNumber,
        modifier = modifier.pointerInput(Unit) { detectTapGestures { onFinished() } },
    )
}

@Composable
private fun SplashContent(
    progress: Float,
    versionName: String,
    buildNumber: String,
    modifier: Modifier = Modifier,
) {
    val ink = if (isSystemInDarkTheme()) LogoBlue80 else LogoBlue
    val title = stringResource(R.string.app_name).uppercase()
    val titleStyle = TextStyle(
        fontFamily = MatrixSansRaster,
        fontSize = 30.sp,
        letterSpacing = 1.sp,
        color = ink,
    )

    val measurer = rememberTextMeasurer()
    val titleWidthPx = remember(title, titleStyle, measurer) {
        measurer.measure(title, titleStyle).size.width
    }
    val titleWidth = with(LocalDensity.current) { titleWidthPx.toDp() }

    val logoIn = FastOutSlowInEasing.transform(phase(progress, 0f, LOGO_IN_END))
    val reveal = FastOutSlowInEasing.transform(phase(progress, TITLE_START, TITLE_END))
    val deploy = FastOutSlowInEasing.transform(phase(progress, DEPLOY_START, DEPLOY_END))
    val footer = FastOutSlowInEasing.transform(phase(progress, FOOTER_START, 1f))

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        // Long product names would overflow a narrow phone: shrink the whole
        // lockup rather than wrapping or clipping it.
        val lockupWidth = titleWidth + TitleGap + LogoSize
        val available = maxWidth - 32.dp
        val fit = if (lockupWidth > available) available / lockupWidth else 1f

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.graphicsLayer {
                // During reveal, shift left to prevent clipping of the emerging text
                val revealShift = -((titleWidth + TitleGap) / 2).toPx() * (1f - reveal) * fit
                // Centring the row puts the logo off to the right by half of the
                // wordmark slot; pull it back so the logo owns the middle of the
                // screen until the deployment slides the lockup into place.
                translationX = revealShift - ((titleWidth + TitleGap) / 2).toPx() * fit * (1f - deploy)
                scaleX = fit
                scaleY = fit
            },
        ) {
            // The gap is part of the clipped slot so the letters emerge exactly at
            // the logo's edge instead of popping up next to it.
            Box(
                modifier = Modifier
                    .width(titleWidth + TitleGap)
                    .clipToBounds(),
            ) {
                Text(
                    text = title,
                    style = titleStyle,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.graphicsLayer {
                        // Parked one full slot to the right — i.e. tucked behind
                        // the logo — then slid back out to its resting place.
                        translationX = (titleWidth + TitleGap).toPx() * (1f - reveal)
                    },
                )
            }
            Image(
                painter = painterResource(R.drawable.logo_pipe_video),
                contentDescription = null,
                colorFilter = ColorFilter.tint(ink),
                modifier = Modifier
                    .size(LogoSize)
                    .graphicsLayer {
                        alpha = logoIn
                        scaleX = 0.85f + 0.15f * logoIn
                        scaleY = 0.85f + 0.15f * logoIn
                    },
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 40.dp)
                .graphicsLayer {
                    alpha = footer
                    translationY = 24.dp.toPx() * (1f - footer)
                },
        ) {
            Text(
                text = stringResource(R.string.splash_version, versionName),
                style = MonoStyle,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.splash_build, buildNumber),
                style = MonoStyle.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            )
        }
    }
}

/** Maps the global 0..1 clock onto a single phase of the storyboard. */
private fun phase(progress: Float, start: Float, end: Float): Float =
    ((progress - start) / (end - start)).coerceIn(0f, 1f)

@Preview(name = "0.6s — logo only", showBackground = true)
@Composable
private fun SplashLogoPreview() {
    PipeVideoTheme(dynamicColor = false) {
        SplashContent(progress = 0.2f, versionName = "1.0.0", buildNumber = "00042")
    }
}

@Preview(name = "2s — wordmark deployed", showBackground = true)
@Composable
private fun SplashTitlePreview() {
    PipeVideoTheme(dynamicColor = false) {
        SplashContent(progress = 0.66f, versionName = "1.0.0", buildNumber = "00042")
    }
}

@Preview(name = "3s — final frame", showBackground = true)
@Composable
private fun SplashFinalPreview() {
    PipeVideoTheme(dynamicColor = false) {
        SplashContent(progress = 1f, versionName = "1.0.0", buildNumber = "00042")
    }
}
