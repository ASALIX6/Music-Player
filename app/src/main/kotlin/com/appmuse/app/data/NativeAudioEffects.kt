package com.appmuse.app.data

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/** Each effect is attached only to ExoPlayer's real audio session, never session zero. */
data class AudioEffectsState(
    val frequencies: List<Int> = emptyList(),
    val minimum: Int = -1500,
    val maximum: Int = 1500,
    val equalizerAvailable: Boolean = false,
    val bassAvailable: Boolean = false,
    val virtualizerAvailable: Boolean = false,
    val loudnessAvailable: Boolean = false,
    val error: String? = null,
)

@Suppress("DEPRECATION")
class NativeAudioEffects {
    private val worker = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1))

    private var equalizer: Equalizer? = null
    private var bass: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudness: LoudnessEnhancer? = null
    private var settings = PlayerPreferences()
    private val _state = MutableStateFlow(AudioEffectsState())
    val state = _state.asStateFlow()

    fun attach(sessionId: Int) { worker.launch { attachOnWorker(sessionId) } }
    fun apply(value: PlayerPreferences) { worker.launch { applyOnWorker(value) } }
    fun release() { worker.launch { releaseOnWorker() } }

    private fun attachOnWorker(sessionId: Int) {
        releaseOnWorker()
        if (sessionId <= 0) return
        equalizer = runCatching { Equalizer(0, sessionId) }.getOrNull()
        bass = runCatching { BassBoost(0, sessionId) }.getOrNull()
        virtualizer = runCatching { Virtualizer(0, sessionId) }.getOrNull()
        loudness = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()
        try {
        val eq = equalizer
        _state.value = AudioEffectsState(
            frequencies = eq?.let { effect -> (0 until effect.numberOfBands.toInt()).map { effect.getCenterFreq(it.toShort()) / 1000 } }.orEmpty(),
            minimum = eq?.bandLevelRange?.get(0)?.toInt() ?: -1500,
            maximum = eq?.bandLevelRange?.get(1)?.toInt() ?: 1500,
            equalizerAvailable = eq != null,
            bassAvailable = bass?.strengthSupported == true,
            virtualizerAvailable = virtualizer?.strengthSupported == true,
            loudnessAvailable = loudness != null,
        )
        applyOnWorker(settings)
        } catch (_: RuntimeException) {
            releaseOnWorker()
            _state.value = AudioEffectsState(error = "Audio effects are unavailable for this output.")
        }
    }

    private fun applyOnWorker(value: PlayerPreferences) {
        settings = value
        try {
            equalizer?.let { effect ->
                effect.enabled = value.equalizer
                val range = effect.bandLevelRange
                for (band in 0 until effect.numberOfBands.toInt()) {
                    val gain = if (value.preset == "Custom") value.bandLevels.getOrElse(band) { 0 }
                        else presetGain(value.preset, effect.getCenterFreq(band.toShort()) / 1000)
                    effect.setBandLevel(band.toShort(), gain.coerceIn(range[0].toInt(), range[1].toInt()).toShort())
                }
            }
            bass?.let { effect ->
                effect.enabled = value.bassEnabled && effect.strengthSupported
                if (effect.strengthSupported) effect.setStrength(value.bassStrength.coerceIn(0, 1000).toShort())
            }
            virtualizer?.let { effect ->
                effect.enabled = value.virtualizerEnabled && effect.strengthSupported
                if (effect.strengthSupported) effect.setStrength(value.virtualizerStrength.coerceIn(0, 1000).toShort())
            }
            loudness?.let { effect ->
                effect.setTargetGain(value.loudnessGain.coerceIn(0, 1000))
                effect.enabled = value.loudnessEnabled
            }
            _state.value = _state.value.copy(error = null)
        } catch (_: RuntimeException) {
            _state.value = _state.value.copy(error = "Android could not apply an audio effect. Try resetting effects or another audio output.")
        }
    }

    private fun releaseOnWorker() {
        listOfNotNull(equalizer, bass, virtualizer, loudness).forEach { runCatching { it.release() } }
        equalizer = null; bass = null; virtualizer = null; loudness = null
        _state.value = AudioEffectsState()
    }

    companion object {
        val presets = listOf("Normal", "Classical", "Dance", "Electronic", "Hip-Hop", "Jazz", "Pop", "Rock", "Custom")
        private val curves = mapOf(
            "Normal" to listOf(0, 0, 0, 0, 0), "Classical" to listOf(4, 2, -2, 2, 4),
            "Dance" to listOf(5, 3, 0, 2, 4), "Electronic" to listOf(5, 3, -2, 1, 4),
            "Hip-Hop" to listOf(6, 3, 0, 1, 2), "Jazz" to listOf(3, 1, -2, 1, 3),
            "Pop" to listOf(-1, 2, 4, 2, -1), "Rock" to listOf(5, 2, -2, 2, 5),
        )
        fun presetGain(name: String, frequencyHz: Int): Int {
            val index = when { frequencyHz < 125 -> 0; frequencyHz < 500 -> 1; frequencyHz < 2000 -> 2; frequencyHz < 8000 -> 3; else -> 4 }
            return ((curves[name]?.get(index) ?: 0) * 100.0).roundToInt()
        }
    }
}
