package pipe.video.app.share

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import pipe.video.app.domain.ClipResult
import pipe.video.app.domain.OutputFormat
import java.io.File

/**
 * Shares a produced clip through the native Android Sharesheet (WhatsApp,
 * Messenger, …). [onTargetChosen] fires once the user picks a target app — the
 * caller can use it to *schedule* (not perform) cleanup, since the target may
 * still be reading the file at that moment.
 */
object ShareManager {

    private const val ACTION_SHARE_RESULT = "pipe.video.app.SHARE_RESULT"

    fun share(
        context: Context,
        clip: ClipResult,
        onTargetChosen: () -> Unit = {},
    ) {
        val mime = when {
            clip.format == OutputFormat.MP3 -> "audio/mpeg"
            clip.format.isGif -> "image/gif"
            else -> "video/mp4"
        }
        shareFile(context, File(clip.filePath), mime, onTargetChosen)
    }

    /** Shares a single arbitrary file (used for post carousel items). */
    fun shareFile(
        context: Context,
        file: File,
        mime: String,
        onTargetChosen: () -> Unit = {},
    ) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = createChooser(context, sendIntent, onTargetChosen)
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    private fun createChooser(
        context: Context,
        sendIntent: Intent,
        onTargetChosen: () -> Unit,
    ): Intent {
        // One-shot receiver to learn which target was chosen (so we only clean up
        // when the user actually shared, not when they cancelled).
        val appContext = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                onTargetChosen()
                runCatching { appContext.unregisterReceiver(this) }
            }
        }
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            IntentFilter(ACTION_SHARE_RESULT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        val callback = PendingIntent.getBroadcast(
            appContext,
            0,
            Intent(ACTION_SHARE_RESULT).setPackage(appContext.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        return Intent.createChooser(sendIntent, null, callback.intentSender)
    }
}
