package com.bted.ahsilence.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bted.ahsilence.data.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ControlState(
    val permission: Boolean = false,
    val scanning: Boolean = false,
    val active: Boolean = false,
    val mode: NoiseMode = NoiseMode.TRAFFIC,
    val baseline: NoiseReading? = null,
    val live: NoiseReading? = null,
    val gain: Float = 15f,
    val phase: Float = 0f,
    val autoPhase: Boolean = true,
    val autoScan: Boolean = true,
    val message: String = "Allow microphone access to begin."
)

class ControlViewModel : ViewModel() {
    private val engine = NativeAudioDSP()
    private val analyzer = NoiseAnalyzer()
    private val mutable = MutableStateFlow(ControlState())
    val state = mutable.asStateFlow()
    private var scanJob: Job? = null
    private var meterJob: Job? = null
    private var foreground = false

    fun resume(granted: Boolean) {
        foreground = true
        mutable.update { it.copy(permission = granted) }
        if (granted && !mutable.value.active && scanJob?.isActive != true) scan()
        if (!granted) mutable.update { it.copy(message = "Allow microphone access in Android settings.") }
    }

    fun pause() {
        foreground = false
        stop()
        scanJob?.cancel()
        scanJob = null
        mutable.update { it.copy(scanning = false) }
    }

    fun setMode(mode: NoiseMode) {
        if (mode == mutable.value.mode) return
        stop()
        mutable.update { it.copy(mode = mode, baseline = null, live = null) }
        scan()
    }

    fun setAutoScan(enabled: Boolean) {
        mutable.update { it.copy(autoScan = enabled) }
        if (enabled && foreground && !mutable.value.active && scanJob?.isActive != true) scan()
    }

    fun scan() {
        if (!foreground || !mutable.value.permission || mutable.value.active) return
        val previous = scanJob
        previous?.cancel()
        scanJob = viewModelScope.launch {
            previous?.join()
            do {
                val mode = mutable.value.mode
                mutable.update { it.copy(scanning = true, message = "Listening for a steady low-frequency tone…") }
                val result = analyzer.scan(mode)
                mutable.update {
                    it.copy(scanning = false, baseline = result, live = null, message = when {
                        result == null -> "Microphone scan failed. Check permission and retry."
                        result.frequency <= 0f -> "No strong steady tone found. Try a fan or rescan."
                        else -> "Tone found. Start cancellation at low volume."
                    })
                }
                if (!mutable.value.autoScan || !foreground || mutable.value.active) break
                delay(10000)
            } while (mutable.value.autoScan && foreground && !mutable.value.active)
        }
    }

    fun start() {
        val s = mutable.value
        val frequency = s.baseline?.frequency ?: 0f
        if (!foreground || !s.permission || s.scanning || s.active || frequency <= 0f) return
        scanJob?.cancel()
        scanJob = null
        val ok = runCatching { engine.begin(frequency, s.gain, if (s.autoPhase) 0f else s.phase) }.getOrDefault(false)
        if (!ok) {
            runCatching { engine.stop() }
            mutable.update { it.copy(message = "Audio engine could not start. Disconnect Bluetooth and retry.") }
            return
        }
        mutable.update { it.copy(active = true, live = null, message = "Engine running. Keep phone and listening position still.") }
        meterJob = viewModelScope.launch {
            while (isActive && mutable.value.active) {
                delay(400)
                if (!engine.isRunning()) {
                    engine.stop()
                    mutable.update { it.copy(active = false, message = "Audio stream stopped. Try starting again.") }
                    break
                }
                val snapshot = engine.snapshot() ?: continue
                val mode = mutable.value.mode
                val measured = withContext(Dispatchers.Default) { analyzer.fromNative(snapshot, mode) }
                if (measured != null) mutable.update { it.copy(live = measured) }
            }
        }
    }

    fun stop() {
        meterJob?.cancel()
        meterJob = null
        if (mutable.value.active) {
            engine.stop()
            mutable.update { it.copy(active = false, message = "Stopped. Rescan for a fresh comparison.") }
        }
    }

    fun setGain(gain: Float) {
        mutable.update { it.copy(gain = gain.coerceIn(0f, 100f)) }
        applyParameters()
    }
    fun setPhase(phase: Float) {
        mutable.update { it.copy(phase = phase, autoPhase = false) }
        applyParameters()
    }
    fun setAutoPhase(enabled: Boolean) {
        mutable.update { it.copy(autoPhase = enabled, phase = if (enabled) 0f else it.phase) }
        applyParameters()
    }
    private fun applyParameters() {
        val s = mutable.value
        if (s.active) engine.updateParameters(s.gain, if (s.autoPhase) 0f else s.phase)
    }
    override fun onCleared() {
        pause()
        engine.release()
        super.onCleared()
    }
}
