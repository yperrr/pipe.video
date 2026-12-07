package pipe.video.app.tu

import org.junit.Assert.assertEquals
import org.junit.Test
import pipe.video.app.data.FFmpegRunner

/**
 * The seal filter is a string handed to ffmpeg; a locale comma or a lost digit in
 * it would silently clamp at the wrong instant.
 */
class SealExpressionTest {

    @Test
    fun `clamps at the selection end in seconds with three decimals`() {
        assertEquals(
            "setts=duration='if(gt((PTS+DURATION)*TB,10.237),max(1,10.237/TB-PTS),DURATION)'",
            FFmpegRunner.sealExpression(10_237),
        )
    }

    @Test
    fun `uses a decimal point whatever the default locale`() {
        val previous = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.FRANCE)
            assertEquals(true, FFmpegRunner.sealExpression(1_500).contains(",1.500)"))
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }
}
