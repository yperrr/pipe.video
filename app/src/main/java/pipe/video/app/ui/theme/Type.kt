package pipe.video.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import pipe.video.app.R

// Default Material 3 typography is plenty for this app.
val PipeTypography = Typography()

// Splash-only typefaces, both SIL OFL and bundled in res/font — see
// THIRD-PARTY-NOTICES.md. Matrix Sans Raster draws the dot-matrix wordmark,
// IBM Plex Mono the version / build line.
val MatrixSansRaster = FontFamily(Font(R.font.matrix_sans_raster, FontWeight.Normal))
val IbmPlexMono = FontFamily(Font(R.font.ibm_plex_mono, FontWeight.Normal))
