package io.github.ryoko15.shukkinalarm.ui

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ryoko15.shukkinalarm.data.SoundSpec

/**
 * Plays one alarm sound the way the alarm itself would, so "gentle" and
 * "impossible to sleep through" can be judged before trusting them.
 */
object SoundPreview {

    private var player: MediaPlayer? = null

    var playingId by mutableStateOf<Int?>(null)
        private set

    fun toggle(context: Context, id: Int, spec: SoundSpec) {
        if (playingId == id) stop() else play(context, id, spec)
    }

    fun play(context: Context, id: Int, spec: SoundSpec) {
        stop()
        val uri = spec.uri?.let(Uri::parse)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: return
        val created = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                setDataSource(context, uri)
                isLooping = false
                prepare()
                val level = spec.volumePercent.coerceIn(0, 100) / 100f
                setVolume(level, level)
                setOnCompletionListener { stop() }
            }
        }.getOrNull() ?: return
        player = created
        playingId = id
        runCatching { created.start() }
    }

    fun stop() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        playingId = null
    }
}

/**
 * A readable name for a picked sound.
 *
 * SAF documents answer through OpenableColumns; system ringtones answer through
 * RingtoneManager. Try both before falling back to the raw URI.
 */
fun resolveSoundTitle(context: Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        val name = cursor.getString(index)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
    }
    runCatching {
        RingtoneManager.getRingtone(context, uri)?.getTitle(context)?.takeIf { it.isNotBlank() }
    }.getOrNull()?.let { return it }
    return uri.lastPathSegment ?: "選択した音"
}

/** The system ringtone picker, limited to alarm sounds. */
fun ringtonePickerIntent(current: Uri?): Intent =
    Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "アラーム音を選ぶ")
        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current)
    }

/**
 * Keep read access to a music file the user picked through SAF.
 *
 * Without the persisted grant the URI stops working after a reboot, and the
 * alarm would quietly fall back to the default sound.
 */
fun persistAudioAccess(context: Context, uri: Uri): Boolean = runCatching {
    context.contentResolver.takePersistableUriPermission(
        uri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION,
    )
    true
}.getOrDefault(false)
