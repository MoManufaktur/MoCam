package com.momanufaktur.mocam

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Rauschentfernung für den Ton (Hintergrundgeräusche wie Lüfter, Brummen, Wind, Straße).
 * Spektrale Rauschunterdrückung: STFT (sqrt-Hann, 50 % Überlappung), Rauschprofil per
 * Minimum-Verfolgung (lernt laufend), Wiener-Verstärkung mit Glättung gegen „Blubbern“.
 *
 * Stufe 1 = leicht, 2 = mittel, 3 = stark. Arbeitet auf 16-Bit-PCM, beliebig viele Kanäle,
 * ohne Zeitversatz (die Verzögerung des Verfahrens wird ausgeglichen).
 */
class Denoiser(private val level: Int) : BaseAudioProcessor() {

    private var channels = 1
    private var procs: Array<Chan> = emptyArray()
    private var n = 1024

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        if (level <= 0) return AudioProcessor.AudioFormat.NOT_SET
        channels = inputAudioFormat.channelCount
        n = if (inputAudioFormat.sampleRate >= 32000) 1024 else 512
        return inputAudioFormat
    }

    override fun onFlush() {
        procs = Array(channels) { Chan(n, level) }
    }

    override fun onReset() { procs = emptyArray() }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (procs.size != channels) procs = Array(channels) { Chan(n, level) }
        val frames = inputBuffer.remaining() / (2 * channels)
        if (frames == 0) return
        val sb = inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) for (c in 0 until channels) procs[c].push(sb.short / 32768f)
        emit()
    }

    override fun onQueueEndOfStream() {
        // Rest durch das Verfahren schieben (Stille anhängen), damit nichts am Ende fehlt
        procs.forEach { it.flushTail() }
        emit()
    }

    /** Fertige Proben aller Kanäle verschachtelt ausgeben (so viele, wie jeder Kanal hat). */
    private fun emit() {
        val avail = procs.minOfOrNull { it.ready() } ?: 0
        if (avail == 0) return
        val out = replaceOutputBuffer(avail * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until avail) for (c in 0 until channels) {
            val v = (procs[c].pop() * 32767f).coerceIn(-32768f, 32767f)
            out.putShort(v.toInt().toShort())
        }
        out.flip()
    }

    /** Ein Kanal: Eingangspuffer, STFT, Ausgangs-Queue. */
    private class Chan(val n: Int, level: Int) {
        private val hop = n / 2
        private val win = FloatArray(n) { sqrt(0.5f - 0.5f * cos(2.0 * PI * it / n).toFloat()) }
        private val inBuf = FloatArray(n)
        private var inFill = hop            // erste Hälfte = Stille (Vorlauf)
        private val ola = FloatArray(n)
        private val re = FloatArray(n)
        private val im = FloatArray(n)
        private val bins = n / 2 + 1
        private val psd = FloatArray(bins)
        private val noise = FloatArray(bins)
        private val gain = FloatArray(bins) { 1f }
        private var frames = 0
        private var out = FloatArray(8192)
        private var outHead = 0
        private var outTail = 0
        /** Verzögerung des Verfahrens, die am Anfang verworfen wird */
        private var skip = hop
        private var pushed = 0L
        private var emitted = 0L

        private val alpha: Float = when (level) { 1 -> 1.0f; 2 -> 1.7f; else -> 2.6f }
        private val floor: Float = when (level) { 1 -> 0.32f; 2 -> 0.18f; else -> 0.08f }

        fun push(x: Float) {
            pushed++
            inBuf[inFill++] = x
            if (inFill == n) {
                process()
                System.arraycopy(inBuf, hop, inBuf, 0, hop)
                inFill = hop
            }
        }

        fun flushTail() {
            val need = pushed - emitted
            var guard = 0
            while (emitted + ready() < pushed && guard < 8) {
                repeat(hop) { if (inFill < n) inBuf[inFill++] = 0f }
                if (inFill == n) { process(); System.arraycopy(inBuf, hop, inBuf, 0, hop); inFill = hop }
                guard++
            }
            // Überschuss abschneiden: genau so viele Proben ausgeben wie hereinkamen
            val extra = (emitted + ready()) - pushed
            if (extra > 0) outTail = ((outTail - extra.toInt()) % out.size + out.size) % out.size
            if (need < 0) outTail = outHead
        }

        fun ready(): Int = ((outTail - outHead) % out.size + out.size) % out.size

        fun pop(): Float {
            val v = out[outHead]
            outHead = (outHead + 1) % out.size
            emitted++
            return v
        }

        private fun put(v: Float) {
            if (skip > 0) { skip--; return }
            if (ready() >= out.size - 1) {
                val bigger = FloatArray(out.size * 2)
                val r = ready()
                for (i in 0 until r) bigger[i] = out[(outHead + i) % out.size]
                out = bigger; outHead = 0; outTail = r
            }
            out[outTail] = v
            outTail = (outTail + 1) % out.size
        }

        private fun process() {
            for (i in 0 until n) { re[i] = inBuf[i] * win[i]; im[i] = 0f }
            fft(re, im, false)
            frames++
            for (k in 0 until bins) {
                val p = re[k] * re[k] + im[k] * im[k]
                psd[k] = if (frames == 1) p else 0.75f * psd[k] + 0.25f * p
                // Rauschprofil: folgt dem Minimum sofort, steigt nur langsam (≈ +3 dB/s)
                noise[k] = if (frames <= 3) psd[k] else min(psd[k], noise[k] * 1.0035f + 1e-12f)
                val g = max(floor, 1f - alpha * noise[k] / (p + 1e-12f))
                // Glätten: schnell öffnen (Sprache), langsam schließen (kein „Blubbern“)
                gain[k] = if (g > gain[k]) 0.35f * gain[k] + 0.65f * g else 0.75f * gain[k] + 0.25f * g
            }
            // leichte Glättung über die Frequenz
            var prev = gain[0]
            for (k in 1 until bins - 1) {
                val cur = gain[k]
                val sm = 0.25f * prev + 0.5f * cur + 0.25f * gain[k + 1]
                prev = cur
                re[k] *= sm; im[k] *= sm
                if (k != 0 && k != n / 2) { re[n - k] = re[k]; im[n - k] = -im[k] }
            }
            re[0] *= gain[0]; im[0] *= gain[0]
            re[n / 2] *= gain[bins - 1]; im[n / 2] *= gain[bins - 1]
            fft(re, im, true)
            for (i in 0 until n) ola[i] += re[i] * win[i]
            for (i in 0 until hop) put(ola[i])
            System.arraycopy(ola, hop, ola, 0, hop)
            java.util.Arrays.fill(ola, hop, n, 0f)
        }

        /** Radix-2-FFT (in place); inverse inkl. 1/n. */
        private fun fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j xor bit
                if (i < j) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var len = 2
            while (len <= n) {
                val ang = 2.0 * PI / len * (if (inverse) 1 else -1)
                val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
                var i = 0
                while (i < n) {
                    var cr = 1f; var ci = 0f
                    for (k in 0 until len / 2) {
                        val ar = re[i + k]; val ai = im[i + k]
                        val br = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                        val bi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                        re[i + k] = ar + br; im[i + k] = ai + bi
                        re[i + k + len / 2] = ar - br; im[i + k + len / 2] = ai - bi
                        val ncr = cr * wr - ci * wi
                        ci = cr * wi + ci * wr; cr = ncr
                    }
                    i += len
                }
                len = len shl 1
            }
            if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
        }
    }
}
