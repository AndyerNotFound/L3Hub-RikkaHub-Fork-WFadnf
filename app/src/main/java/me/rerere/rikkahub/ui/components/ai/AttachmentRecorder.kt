package me.rerere.rikkahub.ui.components.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.rerere.audio.pcmToWav
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.hooks.rememberAppLifecycleState
import me.rerere.ui.toast.ToastType
import org.koin.compose.koinInject
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

// The wheel shares the long press with voice. Keep this provisional capture local:
// cancellation must never enqueue a file or submit samples to a transcription provider.
@Composable
internal fun rememberHeldCapture(): () -> (() -> Unit)? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            null
        } else {
            val job = scope.launch(Dispatchers.IO) {
                try {
                    recordWav(context, AtomicBoolean(false), discard = true)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // A failed provisional capture must not interrupt wheel selection.
                }
            }
            val cancel: () -> Unit = { job.cancel() }
            cancel
        }
    }
}

internal class AttachmentRecorder {
    var stop by mutableStateOf<AtomicBoolean?>(null)
        private set
    val active get() = stop != null
    fun start() { if (!active) stop = AtomicBoolean(false) }
    fun finish() { stop?.set(true) }
    fun reset() { stop = null }
}

@Composable
internal fun rememberAttachmentRecorder(state: ChatInputState, enabled: Boolean): Pair<AttachmentRecorder, () -> Unit> {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val files: FilesManager = koinInject()
    val lifecycle by rememberAppLifecycleState()
    val recorder = remember(state, state.editingMessage, enabled) { AttachmentRecorder() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (enabled && granted) recorder.start()
    }
    val stop = recorder.stop
    if (enabled && stop != null && lifecycle.isAtLeast(Lifecycle.State.STARTED)) {
        LaunchedEffect(recorder, stop) {
            try {
                val uris = withContext(Dispatchers.IO) {
                    val wav = recordWav(context, stop)
                    currentCoroutineContext().ensureActive()
                    files.createChatFilesByByteArrays(listOf(wav), "voice.wav", "audio/wav")
                }
                state.addAudios(uris)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                toaster.show(context.getString(R.string.chat_record_failed), type = ToastType.Error)
            } finally {
                recorder.reset()
            }
        }
    }
    return recorder to {
        when {
            recorder.active -> recorder.finish()
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> recorder.start()
            else -> permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

// Bound memory and request size to five minutes of mono PCM (~9.6 MB).
private suspend fun recordWav(context: Context, stop: AtomicBoolean, discard: Boolean = false): ByteArray {
    val rate = 16000
    val channel = AudioFormat.CHANNEL_IN_MONO
    val encoding = AudioFormat.ENCODING_PCM_16BIT
    val minimum = AudioRecord.getMinBufferSize(rate, channel, encoding)
    check(minimum > 0)
    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        throw SecurityException()
    }
    val pcm = ByteArrayOutputStream()
    val recorder = AudioRecord(MediaRecorder.AudioSource.MIC, rate, channel, encoding, maxOf(8192, minimum * 2))
    try {
        recorder.startRecording()
        check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        val buffer = ByteArray(3200)
        var bytes = 0
        while (!stop.get() && bytes < rate * 2 * 300) {
            currentCoroutineContext().ensureActive()
            val count = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
            check(count >= 0)
            bytes += count
            if (count == 0) delay(20) else if (!discard) pcm.write(buffer, 0, count)
        }
    } finally {
        recorder.release()
    }
    if (discard) return ByteArray(0)
    check(pcm.size() > 0)
    return pcmToWav(pcm.toByteArray(), rate)
}
