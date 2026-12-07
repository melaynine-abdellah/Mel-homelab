package com.mel.jarvis

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import android.util.Log
import com.konovalov.vad.silero.VadSilero
import com.konovalov.vad.silero.config.FrameSize
import com.konovalov.vad.silero.config.Mode
import com.konovalov.vad.silero.config.SampleRate
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Full-duplex listening for calls: the microphone stays open for the whole call, echo-cancelled like a
 * phone call, while Lezrag talks too. A small on-device model (Silero VAD) finds where the owner's
 * sentences start and end; each finished sentence is handed over as 16 kHz PCM for transcription.
 * No system speech recognizer, so no start/stop beeps.
 *
 * While Lezrag is talking ([lezragTalking]) a louder voice is needed to count, so the leftover echo
 * of his own voice never interrupts him; the owner talking over him does ([onSpeechStart]).
 */
class Duplex(
    private val ctx: Context,
    private val onLevel: (Float) -> Unit,
    private val onSpeechStart: () -> Unit,
    /** The owner has been talking for a while (~0.7 s of speech): a real turn, not an "mm-hmm". */
    private val onLongSpeech: () -> Unit,
    /** A short pause (~0.3 s): the sentence may be over. Start transcribing now, to answer sooner. */
    private val onTentative: (pcm: ShortArray, seq: Int) -> Unit,
    /** The owner went on after that pause: the tentative sentence [seq] is not finished. */
    private val onResumed: (seq: Int) -> Unit,
    /** The sentence is over (~0.65 s of quiet). Same [seq] as its last tentative when nothing was added. */
    private val onUtterance: (pcm: ShortArray, seq: Int) -> Unit,
) {
    @Volatile var lezragTalking = false
    /** Muted: the microphone keeps running (so the call's audio path never changes mid-answer), but every
     *  frame is dropped on the phone: nothing is detected, transcribed or sent. */
    @Volatile var paused = false
    @Volatile private var running = false
    private var thread: Thread? = null
    private var vad: VadSilero? = null      // used only on the listening thread

    val active get() = running

    fun start() {
        if (running) return
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        thread?.join(500)
        running = true
        thread = Thread({ runCatching { loop() }.onFailure { Log.w(TAG, "listening stopped", it) } }, "duplex").apply { start() }
    }

    /** Releases the microphone before returning; a sentence in progress is dropped. */
    fun stop() {
        running = false
        thread?.join(600)
        thread = null
        onLevel(0f)
    }

    fun close() {
        stop()
        vad?.close(); vad = null
    }

    private fun loop() {
        val v = vad ?: VadSilero(ctx, sampleRate = SampleRate.SAMPLE_RATE_16K, frameSize = FrameSize.FRAME_SIZE_512,
            mode = Mode.NORMAL, speechDurationMs = 96, silenceDurationMs = 64).also { vad = it }
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, FRAME * 2 * 8))
        } catch (e: SecurityException) { running = false; return }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); running = false; return }
        val aec = if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } else null
        val ns = if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } else null
        val since = SystemClock.elapsedRealtime()
        val preRoll = ArrayDeque<ShortArray>()          // the start of a sentence, before the VAD was sure
        var speech: MutableList<ShortArray>? = null     // frames of the sentence being spoken
        var voiced = 0                                  // frames in it that were really speech
        var quiet = 0                                   // quiet frames in a row at its end
        var seq = 0                                     // id of the current sentence (bumped when it grows after a pause)
        var tentative = false                           // a tentative copy was handed out for this seq
        var long = false
        var n = 0
        Log.d(TAG, "microphone open (aec ${aec != null}, ns ${ns != null})")
        try {
            rec.startRecording()
            while (running) {
                val frame = ShortArray(FRAME)
                var got = 0
                while (got < FRAME && running) {
                    val r = rec.read(frame, got, FRAME - got)
                    if (r <= 0) { running = false; break }
                    got += r
                }
                if (!running) break
                if (SystemClock.elapsedRealtime() - since < SETTLE_MS) continue   // let the echo canceller adapt
                if (paused) {
                    if (speech != null || preRoll.isNotEmpty()) { speech = null; preRoll.clear(); onLevel(0f) }
                    continue
                }
                val level = rms(frame)
                if (++n % 2 == 0) onLevel((level / 2500.0).toFloat().coerceIn(0f, 1f))
                val isSpeech = v.isSpeech(frame)
                val cur = speech
                if (cur == null) {
                    preRoll.addLast(frame); if (preRoll.size > PRE_ROLL) preRoll.removeFirst()
                    if (isSpeech && level > (if (lezragTalking) TALKING_RMS else QUIET_RMS)) {
                        speech = preRoll.toMutableList(); preRoll.clear()
                        voiced = 1; quiet = 0; seq++; tentative = false; long = false
                        Log.d(TAG, "owner speaking (rms ${level.toInt()}, over Lezrag $lezragTalking)")
                        onSpeechStart()
                    }
                } else {
                    cur += frame
                    if (isSpeech) {
                        voiced++
                        if (quiet > 0 && tentative) { onResumed(seq); seq++; tentative = false }
                        quiet = 0
                        if (!long && voiced >= LONG_VOICED) { long = true; onLongSpeech() }
                    } else quiet++
                    val tooLong = cur.size >= MAX_FRAMES
                    if (quiet == TENTATIVE_QUIET && voiced >= MIN_VOICED && !tooLong) {
                        tentative = true
                        onTentative(pcmOf(cur), seq)
                    }
                    if (quiet >= END_QUIET || tooLong) {
                        speech = null
                        if (voiced >= MIN_VOICED) {
                            val pcm = pcmOf(cur)
                            Log.d(TAG, "sentence: ${pcm.size * 1000 / RATE} ms (tentative copy used: $tentative)")
                            onUtterance(pcm, seq)
                        }
                    }
                }
            }
        } finally {
            runCatching { rec.stop() }
            rec.release(); aec?.release(); ns?.release()
            Log.d(TAG, "microphone released")
        }
    }

    private fun pcmOf(frames: List<ShortArray>): ShortArray {
        val pcm = ShortArray(frames.size * FRAME)
        frames.forEachIndexed { i, f -> f.copyInto(pcm, i * FRAME) }
        return pcm
    }

    private fun rms(f: ShortArray): Double { var s = 0.0; for (x in f) s += x * x.toDouble(); return sqrt(s / f.size) }

    companion object {
        private const val TAG = "LezragDuplex"
        const val RATE = 16_000
        private const val FRAME = 512                 // 32 ms
        private const val SETTLE_MS = 300L
        private const val TENTATIVE_QUIET = 10        // ~320 ms of quiet: maybe done, start transcribing
        private const val END_QUIET = 20              // ~640 ms of quiet: the sentence is over
        private const val LONG_VOICED = 22            // ~700 ms of speech: a real turn
        private const val PRE_ROLL = 10               // ~320 ms kept before the start
        private const val MIN_VOICED = 8              // ~250 ms of real speech, or it was a noise
        private const val MAX_FRAMES = 25_000 / 32    // 25 s
        private const val QUIET_RMS = 70.0            // Lezrag silent: normal speech counts
        private const val TALKING_RMS = 220.0         // Lezrag talking: echo leftovers (rms ~10) never reach this

        /** 16-bit mono PCM as a WAV file. */
        fun wav(pcm: ShortArray): ByteArray {
            val data = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { pcm.forEach { putShort(it) } }.array()
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVE".toByteArray())
            h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
            h.put("data".toByteArray()).putInt(data.size)
            return ByteArrayOutputStream(44 + data.size).apply { write(h.array()); write(data) }.toByteArray()
        }
    }
}
