package com.bted.ahsilence.data.engine

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.*

enum class NoiseMode(val label: String, val low: Float, val high: Float) {
    HUM("Steady hum", 40f, 1000f),
    TRAFFIC("Traffic rumble", 40f, 300f)
}

data class NoiseReading(val frequency: Float, val levelDb: Float, val bands: List<Float>)

class NoiseAnalyzer {
    companion object {
        const val SIZE = 8192
        const val RATE = 48000
        val EDGES = listOf(30, 60, 120, 250, 500, 1000, 2000, 4000)
        val LABELS = listOf("30–60", "60–120", "120–250", "250–500", "0.5–1k", "1–2k", "2–4k")
    }

    private val fft = FastFourier(SIZE, RATE)
    private fun db(power: Double): Float = (10 * log10(power.coerceAtLeast(1e-12))).toFloat().coerceIn(-120f, 0f)
    private fun rmsPower(pcm: ShortArray): Double {
        var sum = 0.0
        for (s in pcm) { val v = s / 32768.0; sum += v * v }
        return sum / pcm.size
    }

    private fun reading(power: FloatArray, rms: Double, rate: Int, mode: NoiseMode): NoiseReading {
        val hz = rate.toFloat() / SIZE
        val lo = ceil(mode.low / hz).toInt().coerceAtLeast(1)
        val hi = floor(mode.high / hz).toInt().coerceAtMost(power.lastIndex - 1)
        var peak = lo
        var bandPower = 0.0
        for (i in lo..hi) {
            bandPower += power[i]
            if (power[i] > power[peak]) peak = i
        }
        val l = power[peak - 1]
        val c = power[peak]
        val r = power[peak + 1]
        val denominator = l - 2 * c + r
        val offset = if (abs(denominator) > 1e-20f) (0.5f * (l - r) / denominator).coerceIn(-0.5f, 0.5f) else 0f
        // Do not report random broadband noise as a reliable cancellation target.
        val frequency = if (bandPower > 1e-7 && c / bandPower > 0.09 && db(rms) > -80f)
            (peak + offset) * hz else 0f
        val bands = EDGES.zipWithNext().map { (a, b) ->
            var sum = 0.0
            for (i in ceil(a / hz).toInt().coerceAtLeast(1) until ceil(b / hz).toInt().coerceAtMost(power.size)) sum += power[i]
            db(sum)
        }
        return NoiseReading(frequency, db(rms), bands)
    }

    @SuppressLint("MissingPermission")
    suspend fun scan(mode: NoiseMode): NoiseReading? = withContext(Dispatchers.IO) {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return@withContext null
        val record = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, max(min, SIZE * 4))
        } catch (_: Exception) { return@withContext null }
        val pcm = ShortArray(SIZE)
        val powers = FloatArray(SIZE / 2)
        var rms = 0.0
        var count = 0
        try {
            if (record.state != AudioRecord.STATE_INITIALIZED) return@withContext null
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) return@withContext null
            repeat(14) {
                coroutineContext.ensureActive()
                var offset = 0
                while (offset < SIZE) {
                    coroutineContext.ensureActive()
                    val n = record.read(pcm, offset, SIZE - offset)
                    if (n <= 0) return@withContext null
                    offset += n
                }
                val p = fft.spectralPower(pcm)
                for (i in p.indices) powers[i] += p[i]
                rms += rmsPower(pcm)
                count++
            }
            for (i in powers.indices) powers[i] /= count.toFloat()
            reading(powers, rms / count, RATE, mode)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { null }
        finally { runCatching { record.stop() }; record.release() }
    }

    fun fromNative(snapshot: FloatArray, mode: NoiseMode): NoiseReading? {
        if (snapshot.size != SIZE + 1) return null
        val rate = snapshot[0].toInt()
        if (rate !in 8000..192000) return null
        val pcm = ShortArray(SIZE) { (snapshot[it + 1].coerceIn(-1f, 0.999969f) * 32768).toInt().toShort() }
        val power = FastFourier(SIZE, rate).spectralPower(pcm)
        return reading(power, rmsPower(pcm), rate, mode)
    }
}
