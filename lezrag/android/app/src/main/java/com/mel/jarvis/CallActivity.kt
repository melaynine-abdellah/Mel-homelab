package com.mel.jarvis

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.mel.jarvis.ui.C
import com.mel.jarvis.ui.LezragIcon
import com.mel.jarvis.ui.OrbHighlight
import com.mel.jarvis.ui.GLOW
import com.mel.jarvis.ui.CodeBlock
import com.mel.jarvis.ui.OutlineButton
import com.mel.jarvis.ui.PrimaryButton
import com.mel.jarvis.ui.T
import com.mel.jarvis.ui.glow
import com.mel.jarvis.ui.screenBackground
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

/**
 * Jarvis's voice call. Ringing (over the lock screen) → answered → Jarvis reads the alert aloud,
 * then listens: the owner talks, the phone turns speech into text, Jarvis answers by voice.
 * Anything Jarvis wants to run still needs the fingerprint, right on this screen.
 * Speech is recognized and spoken on the phone itself; only the text goes to the Jarvis server.
 *
 * To feel like a real call: Jarvis's answer streams in sentence by sentence and each sentence is
 * spoken as soon as it arrives; the owner can talk over Jarvis at any moment ([BargeIn]) and the
 * call keeps listening by itself after every answer, hands-free. Audio runs in voice-call mode so
 * the phone's echo canceller keeps Jarvis from hearing his own voice.
 */
/** Google text-to-speech voices that are male (names are not labelled by gender). */
private val MALE_VOICES = listOf("en-us-x-iom", "en-us-x-iol", "en-us-x-tpd", "en-gb-x-rjs", "en-gb-x-gbd", "ar-xa-x-ard", "ar-xa-x-arz")

/** Short replies that only mean "go on" (Live 3-style backchannels): Lezrag keeps talking. */
private val BACKCHANNEL = Regex(
    "^[\\s\\p{P}]*((yeah|yes|yep|yup|mm+|m+-?hm+|uh-?huh|ok|okay|right|sure|got it|i see|cool|nice|alright|go on|" +
    "نعم|ايوه|أيوه|اه|آه|ايه|إيه|تمام|طيب|ماشي|صح|اوكي|أوكي|حسنا|حسناً|اكمل|أكمل)[\\s\\p{P}]*){1,3}$", RegexOption.IGNORE_CASE)
/** Words that stop Lezrag even when said quickly. */
private val STOP_WORDS = Regex("\\b(wait|stop|hold on|hang on|no no|sorry)\\b|انتظر|توقف|استنى|لحظة|لا لا", RegexOption.IGNORE_CASE)
/** Said at once when the real answer is slow to start, so the line is never dead. */
private fun ACKS() = if (Lang.ar) listOf("حسناً.", "طيب، لحظة.", "تمام.") else listOf("Okay.", "Sure.", "Got it, one sec.", "Mm, let me see.")
private const val CHECK_IN_MS = 12_000L

class CallActivity : FragmentActivity() {
    companion object {
        /** The owner calls Jarvis: straight into the conversation, no ringing. */
        fun start(ctx: android.content.Context) {
            com.mel.jarvis.ui.Intro.keep = true         // back from the call is not a reopening: no splash
            ctx.startActivity(Intent(ctx, CallActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("kind", Kind.CHAT.name)
                .putExtra("outgoing", true).putExtra("answer", true))
        }
    }

    enum class Phase { RINGING, SPEAKING, LISTENING, THINKING, IDLE, ENDED }

    private var phase by mutableStateOf(Phase.RINGING)
    private var heard by mutableStateOf("")          // live transcript of the owner
    private var said by mutableStateOf("")           // what Jarvis last said
    private var note by mutableStateOf<String?>(null)
    private var approval by mutableStateOf<JSONObject?>(null)   // a request waiting on this screen
    private var fromChat = false                                  // created during the call (decide through the chat)

    private lateinit var kind: Kind
    private var title = ""
    private var body = ""
    private val session = "call-" + System.currentTimeMillis().toString(36)
    private var firstTurn = true
    private var outgoing = false                                  // the owner called Jarvis

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private lateinit var api: Api

    private var turn = 0              // bumps whenever speech is cut off: late sentences of an old turn are dropped
    private var queued = 0            // sentences handed to the voice and not finished yet
    private var replyDone = true      // the server finished writing this turn's answer
    private val duplex by lazy {
        Duplex(this,
            onLevel = { v -> runOnUiThread { level = v } },
            onSpeechStart = { runOnUiThread { ownerStarted() } },
            onLongSpeech = { runOnUiThread { ownerKeepsTalking() } },
            onTentative = { pcm, seq -> runOnUiThread { ownerPaused(pcm, seq) } },
            onResumed = { seq -> runOnUiThread { early.remove(seq)?.cancel() } },
            onUtterance = { pcm, seq -> runOnUiThread { ownerFinished(pcm, seq) } })
    }
    private var hearing = 0            // sentences being transcribed
    private var micGen = 0             // bumped by mute/typing: transcriptions from before are dropped
    private val early = HashMap<Int, kotlinx.coroutines.Deferred<String>>()   // transcriptions started at a short pause
    private var lastVoiceAt = 0L       // when the owner last made a sound (for the silence check-in)
    private var checkedIn = false      // already asked "anything else?" since the owner last spoke
    private var routed = false

    // what the call screen shows (designs: listening / thinking / answering)
    class Step(val id: String, val label: String) { var done by mutableStateOf(false); var ok by mutableStateOf(true); var summary by mutableStateOf("") }
    private val steps = mutableStateListOf<Step>()
    private var lastOutput by mutableStateOf("")       // tail of the last tool's output (code box while thinking)
    private var question by mutableStateOf("")         // the owner's last sentence
    private var revealed by mutableIntStateOf(0)       // how much of the answer has been spoken so far
    private var answerDone by mutableStateOf(false)
    private var level by mutableFloatStateOf(0f)       // microphone level for the waveform
    private var muted by mutableStateOf(false)
    private var speaker by mutableStateOf(true)
    private var typing by mutableStateOf(false)
    private var startedAt by mutableLongStateOf(0L)
    private var host by mutableStateOf("mel")
    private var cts: List<JSONObject> = emptyList()
    private val segs = HashMap<String, IntArray>()     // utterance id -> [start in said, length, spoken length]
    private val voice by lazy {
        RemoteVoice(lifecycleScope, api, cacheDir,
            onProgress = { id, f -> segs[id]?.let { sg -> val at = sg[0] + (sg[1] * f).toInt(); if (at > revealed) revealed = minOf(at, said.length) } },
            onDone = { finished(it) },
            fallback = { text, id -> if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_ADD, null, id) else finished(id) })
    }

    /** Stop whichever voice is talking. */
    private fun hush() { tts?.stop(); voice.stop() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        api = Api(Prefs(this))
        load(intent)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides Lang.dir) {
                Box(Modifier.fillMaxSize().screenBackground().systemBarsPadding()) { Screen() }
            }
        }
        if (intent.getBooleanExtra("answer", false) || outgoing) answer()
        else lifecycleScope.launch { delay(46_000); if (phase == Phase.RINGING) finish() }   // missed
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (phase == Phase.RINGING) { load(intent); if (intent.getBooleanExtra("answer", false)) answer() }
    }

    private fun load(i: Intent) {
        outgoing = i.getBooleanExtra("outgoing", false) || i.action == "com.mel.jarvis.CALL"
        kind = runCatching { Kind.valueOf(i.getStringExtra("kind") ?: if (outgoing) "CHAT" else "ALERT") }.getOrDefault(Kind.ALERT)
        title = i.getStringExtra("title").orEmpty()
        body = i.getStringExtra("body").orEmpty()
        lifecycleScope.launch {
            runCatching { JSONObject(api.get("/api/lang")).optJSONArray("voice")?.length() ?: 0 }
                .onSuccess { voice.available = it > 0 }
        }
        i.getStringExtra("approval")?.let { id -> lifecycleScope.launch { runCatching { api.approval(id) }.onSuccess { approval = it } } }
    }

    override fun onDestroy() {
        InCall.now = false
        Caller.stopRinging(this)
        voice.stop()
        tts?.shutdown()
        duplex.close()
        route(false)
        super.onDestroy()
    }

    // --- call flow ------------------------------------------------------------------

    private fun answer() {
        InCall.now = true
        Caller.stopRinging(this)
        phase = Phase.THINKING
        startedAt = System.currentTimeMillis()
        route(true)
        if (!muted) duplex.start()       // open from the first second, so the owner can cut in on the greeting
        lifecycleScope.launch {
            runCatching { api.overview() }.onSuccess { o ->
                host = o.optJSONObject("node")?.optString("name")?.ifBlank { null } ?: host
                cts = o.optJSONArray("containers")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
            }
        }
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS &&
                tts?.setLanguage(Lang.locale).let { it != null && it >= TextToSpeech.LANG_AVAILABLE }
            // the phone's voice is only the fallback: still a calm male one when the phone has it
            runCatching {
                val lang = Lang.locale.language
                tts?.voices?.filter { it.locale.language == lang }
                    ?.firstOrNull { v -> MALE_VOICES.any { v.name.contains(it) } }
                    ?.let { tts?.voice = it; tts?.setPitch(0.95f) }
            }
            if (!ttsReady) note = tr("No English voice on this phone: install one in the text-to-speech settings. I'll write instead of speaking.", "لا يوجد صوت عربي على الهاتف: ثبّت «العربية» من إعدادات تحويل النص إلى كلام. سأكتب لك الكلام بدلاً من قوله.")
            tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            tts?.setSpeechRate(1.05f)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onRangeStart(id: String?, start: Int, end: Int, frame: Int) {
                    val sg = segs[id] ?: return
                    val at = sg[0] + (end.toLong() * sg[1] / maxOf(1, sg[2])).toInt()
                    runOnUiThread { if (at > revealed) revealed = minOf(at, said.length) }
                }
                override fun onDone(id: String?) { runOnUiThread { finished(id) } }
                @Deprecated("old API") override fun onError(id: String?) { runOnUiThread { finished(id) } }
            })
            speak(opening())
        }
    }

    private fun opening(): String {
        val text = plain(body)
        if (outgoing) return tr("Hi, I'm Lezrag. How can I help?", "أهلاً، أنا لزرگ. كيف أساعدك؟")
        if (kind == Kind.CALL) return tr("Hi, it's Lezrag. ", "أهلاً، أنا لزرگ. ") + text.take(400)
        return if (kind == Kind.APPROVAL) {
            val a = approval?.optJSONObject("args")
            val what = a?.optString("reason")?.takeIf { it.isNotBlank() }
                ?: text.lineSequence().firstOrNull { it.startsWith("Why") || it.startsWith("Tool") || it.startsWith("لماذا") || it.startsWith("الأداة") }?.substringAfter(":")?.trim()
                ?: tr("Run a command", "تنفيذ أمر")
            tr("Hi, it's Lezrag. I need your approval for: $what. The command is on the screen. Approve with your fingerprint, or tell me what you want.", "مرحباً، أنا لزرگ. أحتاج موافقتك على: $what. الأمر ظاهر على الشاشة. وافق ببصمتك، أو قل لي ما تريد.")
        } else {
            tr("Hi, it's Lezrag. ${cleanTitle(title)}: ${text.take(350)}. Do you want me to look into it?", "مرحباً، أنا لزرگ. ${cleanTitle(title)}: ${text.take(350)}. هل تريد أن أفحص الأمر؟")
        }
    }

    /** Say a whole message, cutting off anything still being said. */
    private fun speak(text: String) {
        turn++; queued = 0; replyDone = true
        said = text; revealed = 0; answerDone = true; segs.clear()
        hush()
        if (ttsReady || voice.available) say(text, 0) else { revealed = text.length; afterSpeaking() }
    }

    /** Queue one piece of this turn's speech (sentences of a streamed answer arrive one by one). */
    /** [at]: where this piece starts in [said] (to write the answer on screen as it is spoken); -1: not shown. */
    private fun say(text: String, at: Int = -1) {
        if ((!ttsReady && !voice.available) || phase == Phase.ENDED) { if (at >= 0) revealed = said.length; return }
        queued++
        phase = Phase.SPEAKING
        val id = "$turn:${System.nanoTime()}"
        val words = spoken(text)
        if (at >= 0) segs[id] = intArrayOf(at, text.length, words.length)
        if (voice.available) voice.speak(words, id) else tts?.speak(words, TextToSpeech.QUEUE_ADD, null, id)
        duplex.lezragTalking = true
    }

    private fun finished(id: String?) {
        if (id?.substringBefore(':') != turn.toString()) return     // cut off earlier
        segs.remove(id)?.let { revealed = maxOf(revealed, minOf(said.length, it[0] + it[1])) }
        queued = (queued - 1).coerceAtLeast(0)
        if (queued > 0) return
        if (replyDone) afterSpeaking() else if (phase == Phase.SPEAKING) phase = Phase.THINKING   // more is coming
    }

    /** The owner talked over Jarvis: stop at once and listen. */
    private fun interrupt() {
        turn++; queued = 0; replyDone = true
        hush()
        duplex.lezragTalking = false
        heard = ""
        phase = Phase.LISTENING
    }

    /** Voice-call audio (echo cancelled): a headset if one is connected, else the loudspeaker. */
    private fun route(on: Boolean) {
        val am = getSystemService(AudioManager::class.java)
        if (on) {
            volumeControlStream = AudioManager.STREAM_VOICE_CALL
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= 31) {
                val devs = am.availableCommunicationDevices
                val headset = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)
                (devs.firstOrNull { it.type in headset } ?: devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER })
                    ?.let { am.setCommunicationDevice(it) }
            } else @Suppress("DEPRECATION") { if (!am.isWiredHeadsetOn && !am.isBluetoothScoOn) am.isSpeakerphoneOn = true }
            routed = true
        } else if (routed) {
            routed = false
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else @Suppress("DEPRECATION") { am.isSpeakerphoneOn = false }
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    /** Read numbers and short code naturally; long commands are on the screen, not read out. */
    private fun spoken(text: String) = plain(text).replace(Regex("`[^`]{40,}`"), tr("the command on the screen", "الأمر الظاهر على الشاشة")).take(1200)

    private fun afterSpeaking() {
        duplex.lezragTalking = false; revealed = said.length
        if (phase == Phase.ENDED) return
        if (muted || typing) phase = Phase.IDLE else listen()
        val mine = turn
        val doneAt = System.currentTimeMillis()
        if (!checkedIn) lifecycleScope.launch {
            delay(CHECK_IN_MS)
            if (mine == turn && phase == Phase.LISTENING && !muted && !typing && hearing == 0 && lastVoiceAt < doneAt && !checkedIn) {
                checkedIn = true
                replyDone = true
                say(tr("Anything else you want me to check?", "هل تريد أن أفحص شيئاً آخر؟"))
            }
        }
    }

    /** Open the microphone for the rest of the call (full duplex): the owner can talk at any time. */
    private fun listen() {
        if (muted || typing) { phase = Phase.IDLE; return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            note = tr("Allow the microphone so you can talk to Lezrag.", "اسمح للتطبيق باستعمال الميكروفون حتى تكلّم لزرگ.")
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 3); phase = Phase.IDLE; return
        }
        duplex.paused = false
        duplex.start()
        if (phase != Phase.THINKING && phase != Phase.SPEAKING) { heard = ""; phase = Phase.LISTENING }
    }

    /**
     * Turn-taking, Live 3 style: the owner starting to talk over Lezrag first only lowers its voice.
     * A short "mm-hmm" / "yeah" lets it carry on; a real turn (talking on, or words like "wait") stops it.
     */
    private fun ownerStarted() {
        if (muted || typing || phase == Phase.ENDED || phase == Phase.RINGING) return
        note = null
        lastVoiceAt = System.currentTimeMillis(); checkedIn = false
        when (phase) {
            Phase.SPEAKING -> voice.duck(true)
            Phase.THINKING -> {}           // keep thinking; a real new request will replace the question
            else -> { heard = ""; phase = Phase.LISTENING }
        }
    }

    /** ~0.7 s of the owner's voice: not a backchannel. Over Lezrag, it stops at once and listens. */
    private fun ownerKeepsTalking() {
        lastVoiceAt = System.currentTimeMillis()
        if (phase == Phase.SPEAKING && !muted && !typing) { voice.duck(false); interrupt() }
    }

    private fun transcribeAsync(pcm: ShortArray) = lifecycleScope.async {
        runCatching { api.transcribe(Duplex.wav(pcm), Lang.code) }
            .onFailure { if (it !is kotlinx.coroutines.CancellationException) note = tr("Couldn't understand: ", "تعذّر الفهم: ") + it.message?.take(120) }
            .getOrNull().orEmpty().trim()
    }

    /** A short pause: start transcribing already; used if the owner doesn't go on. */
    private fun ownerPaused(pcm: ShortArray, seq: Int) {
        if (muted || typing || phase == Phase.ENDED || phase == Phase.RINGING) return
        early[seq] = transcribeAsync(pcm)
    }

    /** A finished sentence: to text (Whisper on the server, usually already started), then decide what it means. */
    private fun ownerFinished(pcm: ShortArray, seq: Int) {
        val pending = early.remove(seq)
        early.values.forEach { it.cancel() }; early.clear()
        if (muted || typing || phase == Phase.ENDED || phase == Phase.RINGING) { pending?.cancel(); return }
        lastVoiceAt = System.currentTimeMillis()
        val gen = micGen
        hearing++
        if (phase == Phase.LISTENING) heard = "…"
        lifecycleScope.launch {
            val text = runCatching { (pending ?: transcribeAsync(pcm)).await() }.getOrDefault("")
            hearing--
            if (phase == Phase.ENDED) return@launch
            if (gen != micGen || muted || typing) { if (heard == "…") heard = ""; voice.duck(false); return@launch }
            val words = text.split(Regex("\\s+")).count { it.any(Char::isLetter) }
            val stop = STOP_WORDS.containsMatchIn(text)
            when {
                text.isEmpty() -> { voice.duck(false); if (phase == Phase.LISTENING && heard == "…") heard = "" }
                // "mm-hmm", "yeah", "okay": the owner is following along; Lezrag carries on
                phase == Phase.SPEAKING && !stop && BACKCHANNEL.matches(text) -> voice.duck(false)
                // "wait" / "stop" with nothing else: stop and listen, nothing new to answer
                stop && words <= 2 && (phase == Phase.SPEAKING || phase == Phase.THINKING) -> {
                    voice.duck(false); interrupt()
                }
                // while thinking, a cough or "uh" doesn't replace the question; a real request does
                phase == Phase.THINKING && words < 3 -> {}
                else -> {
                    if (phase == Phase.SPEAKING) { voice.duck(false); turn++; queued = 0; replyDone = true; hush(); duplex.lezragTalking = false }
                    onOwnerSaid(text)
                }
            }
        }
    }

    private fun onOwnerSaid(text: String) {
        val t = text.trim()
        if (Regex("^(مع السلامة|سلام|انتهى|إنهاء|اقفل|أغلق|bye|goodbye|bye bye|that's all|that is all|hang up|end( the)? call)[.!]*$", RegexOption.IGNORE_CASE).matches(t)) {
            speak(tr("Okay, goodbye.", "حسناً، مع السلامة.")); lifecycleScope.launch { delay(2500); hangUp() }; return
        }
        note = null
        question = t; heard = t
        steps.clear(); lastOutput = ""; answerDone = false; revealed = 0; segs.clear()
        phase = Phase.THINKING
        val msg = when {
            !firstTurn -> t
            outgoing -> "[Voice call from the server owner: answer in short sentences that can be spoken]\n$t"
            else -> "[Voice call about: ${cleanTitle(title)} — ${plain(body).take(500)}]\n$t"
        }
        firstTurn = false
        val mine = ++turn
        queued = 0; replyDone = false; said = ""
        var waitSaid = false
        lifecycleScope.launch {
            delay(1300)
            if (mine == turn && said.isEmpty() && queued == 0 && !waitSaid && phase == Phase.THINKING) {
                waitSaid = true; say(ACKS().random())
            }
        }
        lifecycleScope.launch {
            try {
                api.chatStream(msg, session).collect { ev ->
                    when {
                        ev.has("sentence") -> if (mine == turn) {
                            val s = ev.optString("sentence").trim()
                            if (s.isNotEmpty()) {
                                val at = if (said.isEmpty()) 0 else said.length + 1
                                said = (said + " " + s).trim(); say(s, at)
                            }
                        }
                        // a tool is running and nothing was said yet: don't leave the owner in silence
                        ev.has("tool") -> if (mine == turn && !waitSaid && said.isEmpty() && queued == 0) {
                            waitSaid = true; say(tr("One moment, checking.", "لحظة، أتحقّق."))
                        }
                        ev.has("step") -> if (mine == turn) {
                            val st = ev.getJSONObject("step")
                            steps.add(Step(st.optString("id"), st.optString("label")))
                        }
                        ev.has("step_end") -> if (mine == turn) {
                            val st = ev.getJSONObject("step_end")
                            steps.firstOrNull { it.id == st.optString("id") }?.apply {
                                done = true; ok = st.optBoolean("ok", true); summary = st.optString("summary")
                            }
                            val out = st.optString("output").trim()
                            // log lines are worth showing; raw JSON from a tool isn't
                            lastOutput = if (out.isEmpty() || out.startsWith("{") || out.startsWith("[") || out.contains("\": ")) ""
                                else out.lines().takeLast(4).joinToString("\n").take(400)
                        }
                        ev.has("error") -> if (mine == turn) {
                            note = ev.optString("error").take(200); speak(tr("I can't answer right now. Try again.", "تعذّر عليّ الرد الآن. حاول مرة أخرى."))
                        }
                        ev.optBoolean("done") -> {
                            val ids = ev.optJSONArray("approvals")
                            if (ids != null && ids.length() > 0) {
                                runCatching { api.approval(ids.getString(0)) }.onSuccess { approval = it; fromChat = true }
                            }
                            if (mine == turn) {
                                replyDone = true; answerDone = true
                                val answer = ev.optString("answer").trim()
                                when {
                                    said.isEmpty() && answer.isNotEmpty() -> speak(answer)      // nothing came in sentences
                                    said.isEmpty() -> speak(tr("I didn't get an answer.", "لم يصلني رد."))
                                    queued == 0 -> afterSpeaking()
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (mine == turn) speak(friendlyError(e))
            }
        }
    }

    private suspend fun handleReply(r: JSONObject) {
        val ids = r.optJSONArray("approvals")
        if (ids != null && ids.length() > 0) {
            runCatching { api.approval(ids.getString(0)) }.onSuccess { approval = it; fromChat = true }
        }
        speak(r.optString("answer").ifBlank { tr("I didn't get an answer.", "لم يصلني رد.") })
    }

    private fun decide(approve: Boolean) {
        val a = approval ?: return
        val id = a.optString("id")
        val go = {
            turn++
            hush(); duplex.lezragTalking = false
            phase = Phase.THINKING
            lifecycleScope.launch {
                try {
                    if (fromChat || !firstTurn) {
                        handleReply(api.chatDecide(session, id, approve).also { approval = null })
                    } else {
                        val res = api.decide(id, approve)
                        approval = null
                        speak(if (!approve) tr("You denied it. I won't run anything.", "رفضت الطلب. لن أنفّذ شيئاً.") else resultText(res))
                    }
                } catch (e: Exception) {
                    speak(tr("Failed: ${e.message?.take(120)}", "تعذّر: ${e.message?.take(120)}"))
                }
            }
            Unit
        }
        if (!approve) { go(); return }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { go() }
        })
        val info = BiometricPrompt.PromptInfo.Builder().setTitle(tr("Approve Lezrag's request", "الموافقة على طلب لزرگ")).setSubtitle(id)
        if (Build.VERSION.SDK_INT >= 30) info.setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
        else @Suppress("DEPRECATION") info.setDeviceCredentialAllowed(true)
        prompt.authenticate(info.build())
    }

    private fun resultText(res: JSONObject): String {
        val status = res.optString("status")
        val out = runCatching { JSONObject(res.optString("result")) }.getOrNull()
        return when {
            status == "done" && out != null && out.has("exit_code") ->
                if (out.optInt("exit_code") == 0) tr("Done, it ran successfully.", "تمّ التنفيذ بنجاح.") else tr("The command ran but ended with an error, exit code ${out.optInt("exit_code")}.", "نُفّذ الأمر لكنه انتهى بخطأ، رمز الخروج ${out.optInt("exit_code")}.")
            status == "done" -> tr("Done.", "تمّ التنفيذ.")
            status == "failed" -> tr("It failed.", "فشل التنفيذ.")
            else -> tr("Request status: $status.", "حالة الطلب: $status.")
        }
    }

    /** Leave the call for the written conversation (the whole call is saved there). */
    private fun openConversation() {
        val opened = !firstTurn
        hangUp()
        if (opened) startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("chat", session))
    }

    /** Mute only silences the owner's side: Lezrag keeps thinking and answering. */
    private fun toggleMute() {
        muted = !muted
        micGen++                          // a sentence already being transcribed is dropped too
        duplex.paused = muted || typing
        if (muted) {
            level = 0f
            if (phase == Phase.LISTENING) { heard = ""; phase = Phase.IDLE }
        } else { note = null; listen() }
    }

    private fun toggleSpeaker() {
        speaker = !speaker
        val am = getSystemService(AudioManager::class.java)
        if (Build.VERSION.SDK_INT >= 31) {
            val want = if (speaker) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            am.availableCommunicationDevices.firstOrNull { it.type == want }?.let { am.setCommunicationDevice(it) }
        } else @Suppress("DEPRECATION") { am.isSpeakerphoneOn = speaker }
    }

    /** Typed instead of spoken (keyboard button). */
    private fun sendTyped(text: String) {
        if (text.isBlank() || phase == Phase.THINKING) return
        hush(); duplex.lezragTalking = false
        turn++
        onOwnerSaid(text)
    }

    private fun hangUp() {
        phase = Phase.ENDED
        turn++
        hush()
        duplex.stop()
        route(false)
        Caller.stopRinging(this)
        finish()
    }

    // --- UI (designs: listening / thinking / answering) ---------------------------------------

    @Composable
    private fun Screen() {
        val alarm = !outgoing && (kind == Kind.APPROVAL || kind == Kind.ALERT) && phase == Phase.RINGING
        val core = if (alarm) C.red else C.teal
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            TopBar()
            Spacer(Modifier.height(18.dp))
            Orb(core)
            Spacer(Modifier.height(14.dp))
            T(when (phase) {
                Phase.RINGING -> if (kind == Kind.APPROVAL) tr("Needs your approval…", "يطلب موافقتك…") else tr("Calling you…", "يتصل بك…")
                Phase.SPEAKING -> tr("Speaking…", "يتحدّث…")
                Phase.LISTENING -> tr("Listening…", "يستمع إليك…")
                Phase.THINKING -> tr("Thinking…", "يفكّر…")
                Phase.IDLE -> if (muted) tr("Microphone muted", "الميكروفون مكتوم") else tr("Tap the microphone to talk", "اضغط الميكروفون لتتكلم")
                Phase.ENDED -> tr("Call ended", "انتهت المكالمة")
            }, 16, core, weight = FontWeight.Medium)
            Spacer(Modifier.height(10.dp))
            Wave(core)
            Spacer(Modifier.height(14.dp))
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    phase == Phase.RINGING -> Ringing()
                    phase == Phase.LISTENING || (phase == Phase.IDLE && said.isBlank() && heard.isNotBlank()) -> Listening()
                    phase == Phase.THINKING && said.isBlank() -> Thinking()
                    else -> Answering()
                }
                note?.let { T(it, 14, C.amber, align = TextAlign.Center) }
            }
            if (typing && phase != Phase.RINGING) TypeBox()
            Spacer(Modifier.height(12.dp))
            Controls()
            Spacer(Modifier.height(14.dp))
        }
    }

    @Composable
    private fun TopBar() {
        val now by produceState(System.currentTimeMillis(), startedAt) {
            while (true) { value = System.currentTimeMillis(); delay(1000) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallRound(Icons.Outlined.ChevronRight, tr("Chat", "المحادثة")) { openConversation() }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                T(tr("Call with Lezrag", "مكالمة مع لزرگ"), 19, weight = FontWeight.Bold)
                val secs = if (startedAt > 0) ((now - startedAt) / 1000).coerceAtLeast(0) else 0
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    T(if (startedAt > 0) "%02d:%02d · %s".format(secs / 60, secs % 60, host) else host, 13, C.sub)
                }
            }
            SmallRound(Icons.Outlined.Keyboard, tr("Type", "اكتب"), if (typing) C.teal else C.sub) {
                if (phase != Phase.RINGING) {
                    typing = !typing
                    micGen++
                    duplex.paused = typing || muted
                    if (typing) { if (phase == Phase.LISTENING) phase = Phase.IDLE }
                    else if (!muted) listen()
                }
            }
        }
    }

    @Composable
    private fun Orb(core: Color) {
        val pulse by rememberInfiniteTransition(label = "p").animateFloat(0.96f, 1.05f,
            infiniteRepeatable(tween(if (phase == Phase.RINGING) 600 else 1500), RepeatMode.Reverse), label = "s")
        val s = if (phase == Phase.IDLE) 1f else pulse
        Box(Modifier.size(176.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(176.dp).scale(s).clip(CircleShape).border(1.dp, core.copy(alpha = 0.18f), CircleShape))
            Box(Modifier.size(146.dp).clip(CircleShape).background(core.copy(alpha = 0.06f)).border(1.5.dp, core.copy(alpha = 0.35f), CircleShape))
            Box(Modifier.size(116.dp).scale(s).glow(core, 26.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(OrbHighlight, core, core.copy(alpha = 0.75f)),
                    center = androidx.compose.ui.geometry.Offset(150f, 120f))),
                contentAlignment = Alignment.Center) {
                com.mel.jarvis.ui.SnapLogo(Modifier.size(50.dp), Color.White, loop = phase == Phase.RINGING || phase == Phase.THINKING, pause = 300)
            }
        }
    }

    /** Bars: the microphone while listening, a moving voice while Jarvis talks, quiet dots while thinking. */
    @Composable
    private fun Wave(core: Color) {
        val t by rememberInfiniteTransition(label = "w").animateFloat(0f, 6.2832f, infiniteRepeatable(tween(1400)), label = "t")
        val lv = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(level) { lv.animateTo(level, tween(120)) }
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth(0.82f).height(44.dp)) {
            val n = 41
            val gap = size.width / n
            val mid = size.height / 2
            for (i in 0 until n) {
                val x = gap * i + gap / 2
                val center = 1f - kotlin.math.abs(i - n / 2f) / (n / 2f)       // taller in the middle
                val wob = (kotlin.math.sin(t * 2 + i * 0.7f) * 0.5f + 0.5f)
                val h = when (phase) {
                    Phase.LISTENING -> (0.12f + lv.value * (0.35f + 0.65f * wob)) * center
                    Phase.SPEAKING -> (0.2f + 0.8f * wob * (0.6f + 0.4f * kotlin.math.sin(t + i * 0.31f))) * center
                    Phase.RINGING -> 0.15f + 0.3f * wob * center
                    else -> 0f
                }.coerceIn(0f, 1f)
                val bar = maxOf(size.height * h, 3.dp.toPx())
                val a = if (phase == Phase.THINKING) 0.25f + 0.55f * ((kotlin.math.sin(t * 2 - i * 0.35f) + 1) / 2) else 0.35f + 0.65f * center
                drawLine(core.copy(alpha = a), androidx.compose.ui.geometry.Offset(x, mid - bar / 2),
                    androidx.compose.ui.geometry.Offset(x, mid + bar / 2), strokeWidth = 3.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }

    @Composable
    private fun Ringing() {
        if (!outgoing) {
            T(cleanTitle(title), 20, weight = FontWeight.Bold, align = TextAlign.Center)
            T(plain(body).take(300), 16, C.sub, align = TextAlign.Center)
        }
    }

    @Composable
    private fun Listening() {
        Spacer(Modifier.height(18.dp))
        T(tr("You", "أنت"), 13, C.sub)
        T(if (heard.isBlank()) "…" else "«$heard»", 24, align = TextAlign.Center, lineHeight = 36,
            modifier = Modifier.padding(horizontal = 8.dp))
    }

    @Composable
    private fun Thinking() {
        if (question.isNotBlank()) Bubble(question)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(C.glass)
            .border(1.dp, C.teal.copy(alpha = 0.25f), RoundedCornerShape(26.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            T(tr("Lezrag's thinking", "تفكير لزرگ"), 13, C.sub)
            if (steps.isEmpty()) StepRow(null, tr("Reading your question…", "يقرأ سؤالك…"), "")
            steps.forEach { StepRow(if (it.done) it.ok else null, it.label, it.summary) }
            if (lastOutput.isNotBlank()) CodeBlock(lastOutput)
        }
    }

    @Composable
    private fun Answering() {
        var open by remember(question) { mutableStateOf(false) }
        if (steps.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.glass)
                .border(1.dp, C.stroke, RoundedCornerShape(20.dp)).clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Check, null, tint = C.teal, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    val n = steps.size
                    T(if (Lang.ar) "اكتمل التفكير · " + when (n) { 1 -> "خطوة واحدة"; 2 -> "خطوتان"; in 3..10 -> "$n خطوات"; else -> "$n خطوة" }
                        else "Done thinking · $n step" + (if (n == 1) "" else "s"),
                        14, C.teal, modifier = Modifier.weight(1f))
                    T(if (open) tr("Hide ▴", "إخفاء ▴") else tr("Show ▾", "عرض ▾"), 13, C.sub)
                }
                if (open) {
                    steps.forEach { StepRow(if (it.done) it.ok else null, it.label, it.summary) }
                    if (lastOutput.isNotBlank()) CodeBlock(lastOutput)
                }
            }
        }
        val shown = if (said.isBlank()) "" else said.take(revealed.coerceIn(0, said.length))
        if (said.isNotBlank()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(C.glass)
                .border(1.dp, C.stroke, RoundedCornerShape(26.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                T(plain(shown).ifBlank { "…" }, 17, lineHeight = 28, modifier = Modifier.fillMaxWidth())
                if (revealed >= said.length) mentioned().forEach { ContainerChip(it) }
            }
        }
        val a = approval?.takeIf { it.optString("status") == "pending" }
        if (a != null) ApprovalCard(a)
        else if (answerDone && revealed >= said.length && steps.isNotEmpty() && offersFix()) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(C.teal, Color(0xFF8FF1E0))))
                .clickable { sendTyped(tr("Carry out the fix you suggested", "نفّذ الحل الذي اقترحته")) }.padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                T(tr("Ask Lezrag to do it", "اطلب من لزرگ التنفيذ"), 17, C.ink, weight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Icon(LezragIcon, null, tint = C.ink, modifier = Modifier.size(20.dp))
            }
            T(tr("Risky actions need approval on screen, not by voice", "الأفعال الخطيرة تحتاج موافقة على الشاشة، لا بالصوت"), 12, C.sub, align = TextAlign.Center)
        }
    }

    /** The answer suggests something to do (then the "ask Jarvis to do it" button makes sense). */
    private fun offersFix() = !Regex("لم أقدّم|لا يوجد حل|لا حاجة|no fix|nothing to fix|no need|no action needed", RegexOption.IGNORE_CASE).containsMatchIn(said) &&
        Regex("أقترح|اقتراح|الحل|أصلح|إصلاح|أعيد تشغيل|إعادة تشغيل|إعادة تحميل|\\b(suggest|recommend|fix|restart|reboot|reload|redeploy)", RegexOption.IGNORE_CASE).containsMatchIn(said)

    /** Containers this answer is about: the ones its steps touched or that it names. */
    private fun mentioned(): List<JSONObject> {
        val ids = steps.mapNotNull { Regex("(?:الحاوية|container) (\\d+)", RegexOption.IGNORE_CASE).find(it.label)?.groupValues?.get(1)?.toIntOrNull() }.toMutableSet()
        cts.forEach { c ->
            val name = c.optString("name")
            if ((name.isNotBlank() && said.contains(name, ignoreCase = true)) || Regex("(?:الحاوية|container) ${c.optInt("vmid")}\\b", RegexOption.IGNORE_CASE).containsMatchIn(said)) ids += c.optInt("vmid")
        }
        return cts.filter { it.optInt("vmid") in ids }.take(2)
    }

    @Composable
    private fun ContainerChip(c: JSONObject) {
        val up = c.optString("status") == "running"
        val col = if (up) C.teal else C.red
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.code)
            .border(1.dp, col.copy(alpha = 0.45f), RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(C.glassStrong), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Dns, null, tint = C.sub, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                T(c.optString("name"), 15, weight = FontWeight.Bold)
                T(tr("Container", "الحاوية") + " ${c.optInt("vmid")} · " + if (up) tr("Running · RAM", "تعمل · رام") + " ${"%.1f".format(c.optDouble("ram_pct"))}%" else tr("Stopped", "متوقفة"), 12, C.sub)
            }
            Box(Modifier.size(9.dp).glow(col, 6.dp).clip(CircleShape).background(col))
        }
    }

    @Composable
    private fun ApprovalCard(a: JSONObject) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(C.glass)
            .border(1.dp, C.amber.copy(alpha = 0.45f), RoundedCornerShape(26.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val args = a.optJSONObject("args") ?: JSONObject()
            T(tr("🔒 Needs your approval", "🔒 يحتاج موافقتك"), 14, C.amber, weight = FontWeight.Medium)
            if (a.optString("tool") == "run_command") {
                T(if (args.optString("target") == "host") tr("Command on the server (root)", "أمر على السيرفر (root)") else tr("In container ${args.optString("target")} (root)", "داخل الحاوية ${args.optString("target")} (root)"), 14, C.sub)
                CodeBlock(args.optString("command"))
            } else T(a.optString("tool"), 15, C.sub)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(tr("Approve", "موافقة"), Icons.Outlined.Fingerprint, { decide(true) }, Modifier.weight(1.2f))
                OutlineButton(tr("Deny", "رفض"), C.red, Icons.Outlined.Close, { decide(false) }, Modifier.weight(1f))
            }
            T(tr("Risky actions need approval on screen, not by voice", "الأفعال الخطيرة تحتاج موافقة على الشاشة، لا بالصوت"), 12, C.sub)
        }
    }

    @Composable
    private fun Bubble(text: String) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.clip(RoundedCornerShape(22.dp)).background(C.glassStrong)
                .border(1.dp, C.teal.copy(alpha = 0.35f), RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 11.dp)) {
                T(text, 16)
            }
        }
    }

    /** ok: null = still running. */
    @Composable
    private fun StepRow(ok: Boolean?, label: String, summary: String) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                when (ok) {
                    null -> androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = C.teal, strokeWidth = 2.dp,
                        trackColor = C.teal.copy(alpha = 0.2f))
                    true -> Box(Modifier.size(22.dp).clip(CircleShape).border(1.5.dp, C.teal, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Check, null, tint = C.teal, modifier = Modifier.size(14.dp)) }
                    false -> Box(Modifier.size(22.dp).clip(CircleShape).border(1.5.dp, C.red, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, null, tint = C.red, modifier = Modifier.size(14.dp)) }
                }
            }
            Spacer(Modifier.width(10.dp))
            T(label + when { summary.isNotBlank() -> ": $summary"; ok == null -> "…"; else -> "" }, 15,
                if (ok == null) C.teal else C.text, modifier = Modifier.weight(1f))
        }
    }

    @Composable
    private fun TypeBox() {
        var text by remember { mutableStateOf("") }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(C.glass)
            .border(1.dp, C.stroke, RoundedCornerShape(50)).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (text.isEmpty()) T(tr("Message Lezrag…", "اكتب للزرگ…"), 16, C.sub)
                androidx.compose.foundation.text.BasicTextField(text, { text = it }, singleLine = true,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(C.teal),
                    textStyle = androidx.compose.ui.text.TextStyle(color = C.text, fontSize = 16.sp), modifier = Modifier.fillMaxWidth())
            }
            Box(Modifier.size(44.dp).clip(CircleShape).background(C.teal).clickable { sendTyped(text.trim()); text = "" },
                contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.Send, tr("Send", "إرسال"), tint = C.ink, modifier = Modifier.size(20.dp))
            }
        }
    }

    @Composable
    private fun Controls() {
        if (phase == Phase.RINGING) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                RoundAction(Icons.Outlined.Call, tr("Answer", "ردّ"), C.teal, filled = true, big = true) { answer() }
                RoundAction(Icons.Outlined.CallEnd, tr("Deny", "رفض"), C.red, filled = true, big = true) { hangUp() }
            }
            return
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
            RoundAction(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, if (muted) tr("Muted", "مكتوم") else tr("Mute", "كتم"),
                if (muted) C.ink else C.text, filled = muted, fill = Color.White) { toggleMute() }
            RoundAction(Icons.Outlined.CallEnd, tr("End", "إنهاء"), C.red, filled = true, big = true) { hangUp() }
            @Suppress("DEPRECATION")
            RoundAction(if (speaker) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff, tr("Speaker", "مكبر الصوت"), if (speaker) C.ink else C.text,
                filled = speaker, fill = Color.White) { toggleSpeaker() }
        }
    }

    @Composable
    private fun SmallRound(icon: ImageVector, label: String, tint: Color = C.sub, onClick: () -> Unit) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(C.glass).border(1.dp, C.stroke, CircleShape).clickable(onClick = onClick),
            contentAlignment = Alignment.Center) { Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp)) }
    }

    @Composable
    private fun RoundAction(icon: ImageVector, label: String, color: Color, filled: Boolean = false, big: Boolean = false,
                            fill: Color = color, onClick: () -> Unit) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val sz = if (big) 78.dp else 62.dp
            Box(Modifier.size(sz).then(if (filled && big) Modifier.glow(fill, 14.dp) else Modifier).clip(CircleShape)
                .background(if (filled) fill else C.glass)
                .border(1.dp, if (filled) Color.Transparent else C.stroke, CircleShape).clickable(onClick = onClick),
                contentAlignment = Alignment.Center) {
                Icon(icon, label, tint = if (filled && big) Color.White else color, modifier = Modifier.size(if (big) 32.dp else 26.dp))
            }
            Spacer(Modifier.height(6.dp))
            T(label, 13, C.sub)
        }
    }
}
