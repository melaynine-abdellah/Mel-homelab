package com.mel.jarvis

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lezrag's server voice in calls (ElevenLabs, or Unreal Speech for English). Each sentence is fetched
 * from /api/tts as soon as it is queued, so the next one is ready while the current one plays, and
 * they play in order on the voice-call audio path (echo cancelled, like the phone voice was).
 * The first time the server has no voice (no key, out of credit), [available] turns off and every
 * piece still waiting goes to [fallback], the phone's own text-to-speech, for the rest of the call.
 * Use from the main thread only.
 */
class RemoteVoice(
    private val scope: CoroutineScope,
    private val api: Api,
    private val dir: File,
    private val onProgress: (id: String, fraction: Float) -> Unit,
    private val onDone: (id: String) -> Unit,
    private val fallback: (text: String, id: String) -> Unit,
) {
    var available = false
    private class Piece(val id: String, val text: String, val audio: Deferred<ByteArray?>)
    private val queue = ArrayDeque<Piece>()
    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private var playing = false
    private var gen = 0

    fun speak(text: String, id: String) {
        val lang = Lang.code
        queue.addLast(Piece(id, text, scope.async(Dispatchers.IO) { api.tts(text, lang) }))
        if (!playing) next()
    }

    private var ducked = false

    /** Lower Lezrag's voice while the owner says something short ("mm-hmm"), back up when it was only that. */
    fun duck(on: Boolean) {
        ducked = on
        val v = if (on) DUCK else 1f
        player?.setVolume(v, v)
    }

    fun stop() {
        gen++
        queue.forEach { it.audio.cancel() }; queue.clear()
        ticker?.cancel(); ticker = null
        player?.let { runCatching { it.stop() }; it.release() }; player = null
        playing = false
    }

    private fun next() {
        val p = queue.removeFirstOrNull() ?: run { playing = false; return }
        playing = true
        val g = gen
        scope.launch {
            val bytes = runCatching { p.audio.await() }.getOrNull()
            if (g != gen) return@launch
            if (bytes == null || bytes.isEmpty()) {
                Log.d(TAG, "no server voice, using the phone's")
                available = false; playing = false
                fallback(p.text, p.id)
                while (queue.isNotEmpty()) queue.removeFirst().let { it.audio.cancel(); fallback(it.text, it.id) }
                return@launch
            }
            val f = File(dir, "voice-${g}-${p.id.hashCode()}.mp3")
            withContext(Dispatchers.IO) { f.writeBytes(bytes) }
            if (g != gen) { f.delete(); return@launch }
            fun done() {
                ticker?.cancel(); ticker = null
                player?.release(); player = null; f.delete()
                if (g != gen) return
                onDone(p.id); next()
            }
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                setDataSource(f.path)
                setOnPreparedListener { mp ->
                    if (g != gen) return@setOnPreparedListener
                    if (ducked) mp.setVolume(DUCK, DUCK)
                    mp.start()
                    ticker = scope.launch {
                        while (isActive) {
                            val d = runCatching { mp.duration }.getOrDefault(0)
                            if (d > 0) onProgress(p.id, runCatching { mp.currentPosition }.getOrDefault(0).toFloat() / d)
                            delay(80)
                        }
                    }
                }
                setOnCompletionListener { done() }
                setOnErrorListener { _, what, extra -> Log.w(TAG, "player error $what/$extra"); done(); true }
                prepareAsync()
            }
        }
    }

    companion object { private const val TAG = "LezragVoice"; private const val DUCK = 0.25f }
}
