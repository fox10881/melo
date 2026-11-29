package `in`.melo.presentation.components.player

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import `in`.melo.data.preferences.SettingsStore
import `in`.melo.playback.EqualizerRuntime
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.delay

internal const val AUDIO_BANDS = 24

/**
 * Live audio feed for the reactive skins: 24 smoothed bands ordered bass→treble and a scalar
 * energy. Real FFT of the playback session when the mic permission is granted; otherwise a soft
 * synthetic motion so the skins still breathe.
 */
internal class AudioLevels(
    val bands: State<FloatArray>,
    val energy: State<Float>,
    val real: Boolean,
)

private fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun rememberAudioLevels(isPlaying: () -> Boolean): AudioLevels {
    val context = LocalContext.current.applicationContext
    val store = remember { SettingsStore.get(context) }
    val asked = remember { store.settings.value.carMicAsked }
    var permitted by remember { mutableStateOf(hasMicPermission(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permitted = hasMicPermission(context)
    }
    LaunchedEffect(Unit) {
        if (!permitted && !asked) {
            store.update { it.copy(carMicAsked = true) }
            launcher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val sessionId by EqualizerRuntime.activeAudioSessionId.collectAsState()
    val real = permitted && sessionId != 0
    val bands = remember { mutableStateOf(FloatArray(AUDIO_BANDS)) }
    val energy = remember { mutableFloatStateOf(0f) }
    val smooth = remember { FloatArray(AUDIO_BANDS) }

    DisposableEffect(sessionId, permitted) {
        var visualizer: Visualizer? = null
        if (real) {
            runCatching {
                visualizer = Visualizer(sessionId).apply {
                    captureSize = Visualizer.getCaptureSizeRange()[1]
                    setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, rate: Int) = Unit
                        override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) {
                            val f = fft ?: return
                            val bins = f.size / 2 - 1
                            if (bins < 4) return
                            val out = FloatArray(AUDIO_BANDS)
                            var sum = 0f
                            for (b in 0 until AUDIO_BANDS) {
                                val lo = bins.toFloat().pow(b.toFloat() / AUDIO_BANDS).toInt() + 1
                                val hi = (bins.toFloat().pow((b + 1).toFloat() / AUDIO_BANDS).toInt() + 1).coerceAtMost(bins)
                                var acc = 0f
                                var n = 0
                                for (i in lo..hi) {
                                    acc += hypot(f[2 * i].toFloat(), f[2 * i + 1].toFloat())
                                    n++
                                }
                                val level = (acc / n.coerceAtLeast(1) / 110f).coerceIn(0f, 1f)
                                out[b] = level
                                sum += level
                            }
                            val prev = energy.floatValue
                            val target = sum / AUDIO_BANDS
                            energy.floatValue =
                                if (target > prev) prev * 0.4f + target * 0.6f else prev * 0.85f + target * 0.15f
                            for (b in 0 until AUDIO_BANDS) {
                                smooth[b] = if (out[b] > smooth[b]) smooth[b] * 0.35f + out[b] * 0.65f
                                    else smooth[b] * 0.8f + out[b] * 0.2f
                            }
                            bands.value = smooth.copyOf()
                        }
                    }, Visualizer.getMaxCaptureRate(), false, true)
                    enabled = true
                }
            }
        }
        onDispose { runCatching { visualizer?.apply { enabled = false; release() } } }
    }

    // Fallback motion when there is nothing to listen to (no mic grant or no session yet).
    val playing by rememberUpdatedState(isPlaying)
    LaunchedEffect(real) {
        if (real) return@LaunchedEffect
        var t = 0f
        var envelope = 0f
        while (true) {
            t += 0.09f
            envelope += ((if (playing()) 0.5f else 0.08f) - envelope) * 0.06f
            for (b in 0 until AUDIO_BANDS) {
                val w = sin(t * 1.7f + b * 0.55f) * 0.5f + sin(t * 0.9f + b * 1.3f) * 0.5f
                smooth[b] = (w * 0.5f + 0.5f) * envelope
            }
            bands.value = smooth.copyOf()
            energy.floatValue = envelope * (0.55f + 0.45f * sin(t * 2.3f))
            delay(50)
        }
    }
    return AudioLevels(bands, energy, real)
}
