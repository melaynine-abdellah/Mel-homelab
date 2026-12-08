package com.mel.jarvis

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mel.jarvis.ui.AlertsScreen
import com.mel.jarvis.ui.ApprovalScreen
import com.mel.jarvis.ui.ChatScreen
import com.mel.jarvis.ui.ChatsScreen
import com.mel.jarvis.ui.CtOrder
import com.mel.jarvis.ui.CustomizeScreen
import com.mel.jarvis.ui.HomeItem
import com.mel.jarvis.ui.HomeSection
import com.mel.jarvis.ui.Tab
import com.mel.jarvis.ui.formatHome
import com.mel.jarvis.ui.formatTabs
import com.mel.jarvis.ui.parseHome
import com.mel.jarvis.ui.parseTabs
import com.mel.jarvis.ui.ContainerScreen
import com.mel.jarvis.ui.ContainersScreen
import com.mel.jarvis.ui.HomeScreen
import com.mel.jarvis.ui.NetworkScreen
import com.mel.jarvis.ui.BrowserScreen
import com.mel.jarvis.ui.HardwareScreen
import com.mel.jarvis.ui.OverviewScreen
import com.mel.jarvis.ui.SettingsScreen
import com.mel.jarvis.ui.TerminalScreen
import com.mel.jarvis.ui.Toast
import com.mel.jarvis.ui.screenBackground
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

sealed class Screen {
    data object Home : Screen()
    data class Chat(val prefill: String? = null) : Screen()
    data class Approval(val id: String) : Screen()
    data object Overview : Screen()
    data object Alerts : Screen()
    data object Containers : Screen()
    data class Container(val vmid: Int) : Screen()
    data object Settings : Screen()
    data class Terminal(val target: String? = null) : Screen()
    data object Chats : Screen()
    data object Customize : Screen()
    data object Network : Screen()
    data class Browser(val url: String? = null) : Screen()
    data object Hardware : Screen()
    data object Storage : Screen()
    data object Forecast : Screen()
}

data class ChatMsg(val mine: Boolean, val text: String, val error: Boolean = false,
                   val approval: String? = null,   // an approval card instead of text
                   val run: String = "",           // Lezrag's run id: the 👍/👎 under the answer rates it
                   val rating: Int = 0)

data class TermEntry(val target: String, val command: String, val running: Boolean = true,
                     val output: String = "", val exit: Int = 0, val error: String? = null)

class AppState(val activity: MainActivity) {
    val prefs = Prefs(activity)
    val api = Api(prefs)
    var overview by mutableStateOf<JSONObject?>(null)
    var error by mutableStateOf<String?>(null)
    var lastOk by mutableStateOf(0L)
    val stack = mutableStateListOf<Screen>(if (prefs.configured) Screen.Home else Screen.Settings)
    val chat = mutableStateListOf<ChatMsg>()
    var chatBusy by mutableStateOf(false)
    var chatStatus by mutableStateOf("")
    var session by mutableStateOf(newSession())
    var chatTitle by mutableStateOf<String?>(null)
    val recentChats = mutableStateListOf<JSONObject>()

    // the owner's layout: home sections, bottom bar tabs, container order (saved on the phone)
    /** Stretch the shipped layout to this phone's screen once the grid knows its height. */
    var fitPending = prefs.homeLayout.isBlank()
    val home = mutableStateListOf<HomeItem>().apply {
        // the decluttered design (v2): the drawing big in the middle; replaces layouts saved before it, once
        if (prefs.homeVersion < com.mel.jarvis.ui.HOME_VERSION) {
            prefs.homeLayout = ""; prefs.homeVersion = com.mel.jarvis.ui.HOME_VERSION; fitPending = true
        }
        addAll(parseHome(prefs.homeLayout))
    }
    val tabs = mutableStateListOf<Pair<Tab, Boolean>>().apply { addAll(parseTabs(prefs.tabs)) }
    fun saveLayout() {
        prefs.homeLayout = formatHome(home)
        prefs.tabs = formatTabs(tabs)
        prefs.ctOrder = CtOrder.ids.joinToString(",")
    }
    fun resetLayout() {
        home.clear(); home.addAll(parseHome(""))
        tabs.clear(); tabs.addAll(parseTabs(""))
        CtOrder.ids.clear()
        saveLayout()
    }
    // undo / redo for the home layout editor: a snapshot of the whole layout before each change
    val undoStack = mutableStateListOf<List<HomeItem>>()
    val redoStack = mutableStateListOf<List<HomeItem>>()
    /** Record the layout as it is now, before a change (a drag records once, at its start). */
    fun checkpoint() { undoStack.add(home.toList()); if (undoStack.size > 60) undoStack.removeAt(0); redoStack.clear() }
    fun undo() { val prev = undoStack.removeLastOrNull() ?: return; redoStack.add(home.toList()); home.clear(); home.addAll(prev); saveLayout() }
    fun redo() { val next = redoStack.removeLastOrNull() ?: return; undoStack.add(home.toList()); home.clear(); home.addAll(next); saveLayout() }
    var homeRowsFit = 0            // grid rows that fit on the screen (set by the home grid)
    /** Scale every visible block's position and height so the layout fills the screen exactly. */
    fun fitHome() {
        val shown = home.filter { it.visible }
        val rows = shown.maxOfOrNull { it.row + it.h } ?: return
        if (rows <= 0 || homeRowsFit <= 0) return
        checkpoint()
        val f = homeRowsFit.toFloat() / rows
        for (i in home.indices) if (home[i].visible) {
            val it = home[i]
            val top = (it.row * f).toInt(); val bottom = ((it.row + it.h) * f).toInt()
            home[i] = it.copy(row = top, h = (bottom - top).coerceAtLeast(3))
        }
        saveLayout()
    }
    fun resetHome() { home.clear(); home.addAll(com.mel.jarvis.ui.parseHome("")); saveLayout(); fitHome(); undoStack.removeLastOrNull() }
    private fun bottomRow() = home.filter { it.visible }.maxOfOrNull { it.row + it.h } ?: 0
    /** Show a hidden section, or add another copy of it; placed at the bottom. Returns its id. */
    fun addSection(s: HomeSection): String {
        checkpoint()
        val hidden = home.indexOfFirst { it.section == s && !it.visible }
        if (hidden >= 0) { home[hidden] = home[hidden].copy(visible = true, row = bottomRow()); saveLayout(); return home[hidden].id }
        val id = generateSequence(2) { it + 1 }.map { "${s.name}#$it" }.first { n -> home.none { it.id == n } }
        home.add(HomeItem(s, id = id, row = bottomRow())); saveLayout(); return id
    }
    fun duplicate(id: String): String? {
        val src = home.firstOrNull { it.id == id } ?: return null
        val nid = generateSequence(2) { it + 1 }.map { "${src.section.name}#$it" }.first { n -> home.none { it.id == n } }
        home.add(src.copy(id = nid, row = src.row + src.h)); saveLayout(); return nid
    }
    fun hide(id: String) {
        val i = home.indexOfFirst { it.id == id }; if (i < 0) return
        home[i] = home[i].copy(visible = false)
        val c = com.mel.jarvis.ui.compact(home.toList()); home.clear(); home.addAll(c); saveLayout()
    }
    fun remove(id: String) {
        home.removeAll { it.id == id }
        val c = com.mel.jarvis.ui.compact(home.toList()); home.clear(); home.addAll(c); saveLayout()
    }
    /** Layer order: +1 / -1 one step, +99 / -99 to the front / back. */
    fun moveLayer(id: String, by: Int) {
        val i = home.indexOfFirst { it.id == id }; if (i < 0) return
        val to = (i + by).coerceIn(0, home.lastIndex)
        home.add(to, home.removeAt(i)); saveLayout()
    }
    /** Change one block (by id) without recording: for the steps of a drag. */
    fun setItem(id: String, save: Boolean = true, f: (HomeItem) -> HomeItem) {
        val i = home.indexOfFirst { it.id == id }
        if (i >= 0) { home[i] = f(home[i]); if (save) saveLayout() }
    }

    // quick command buttons, shared with the web page
    val quick = mutableStateListOf<JSONObject>()
    fun loadQuick() = activity.lifecycleScope.launch {
        runCatching { api.quick() }.onSuccess { a -> quick.clear(); quick.addAll(a.objects()) }
    }
    fun saveQuick() = activity.lifecycleScope.launch {
        runCatching { api.saveQuick(org.json.JSONArray(quick.toList())) }
            .onSuccess { a -> quick.clear(); quick.addAll(a.objects()) }
            .onFailure { toast = tr("Could not save quick commands: ${it.message}", "تعذّر حفظ الأوامر السريعة: ${it.message}") }
    }
    var toast by mutableStateOf<String?>(null)

    // terminal: unlocked by the fingerprint, locked again when the app leaves the screen
    val term = mutableStateListOf<TermEntry>()
    var termTarget by mutableStateOf("host")
    var termBusy by mutableStateOf(false)
    var termUnlocked by mutableStateOf(false)

    fun unlockTerminal() = authenticate(tr("Open the terminal (root commands)", "فتح الطرفية (أوامر root)"), force = true) { termUnlocked = true }

    suspend fun runCommand(cmd: String) {
        val target = termTarget
        term.add(TermEntry(target, cmd))
        val i = term.lastIndex
        termBusy = true
        try {
            val r = api.exec(target, cmd)
            term[i] = term[i].copy(running = false, output = r.optString("output"), exit = r.optInt("exit_code"))
        } catch (e: Exception) {
            term[i] = term[i].copy(running = false, error = e.message ?: e.javaClass.simpleName)
        } finally {
            termBusy = false
        }
    }

    val top get() = stack.last()
    fun go(s: Screen) { if (stack.last() != s) stack.add(s) }
    fun tab(s: Screen) { stack.clear(); stack.add(Screen.Home); if (s != Screen.Home) stack.add(s) }
    /** Set by a tap in the home scene: that screen opens by zooming into the tapped building, and zooms back out to it. */
    /** The home screen's layout editor is open. */
    var homeEditing by mutableStateOf(false)
    /** What is opened in place on the home screen (the camera zoomed onto its building): "host", "power",
     *  "router" or "ct:<vmid>"; null when nothing is. */
    var homeFocus by mutableStateOf<String?>(null)
    var zoom: Pair<Screen, androidx.compose.ui.graphics.TransformOrigin>? = null
    var navOrigin = androidx.compose.ui.geometry.Offset.Zero
    var navSize = androidx.compose.ui.unit.IntSize.Zero
    fun zoomTo(s: Screen, at: androidx.compose.ui.geometry.Offset) {
        if (navSize.width == 0 || navSize.height == 0) return
        zoom = s to androidx.compose.ui.graphics.TransformOrigin(
            ((at.x - navOrigin.x) / navSize.width).coerceIn(0f, 1f), ((at.y - navOrigin.y) / navSize.height).coerceIn(0f, 1f))
    }

    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) else activity.moveTaskToBack(true) }

    suspend fun refresh() {
        if (!prefs.configured) return
        try {
            overview = api.overview()
            error = null
            lastOk = System.currentTimeMillis()
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        }
    }

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty() || chatBusy) return
        chat.add(ChatMsg(true, t))
        if (chatTitle == null) chatTitle = t.take(60)
        chatBusy = true
        chatStatus = tr("Thinking…", "يفكّر…")
        activity.lifecycleScope.launch {
            try {
                addReply(api.chat(t, session))
            } catch (e: Exception) {
                chat.add(ChatMsg(false, friendlyError(e), error = true))
            } finally {
                chatBusy = false
                launch { refresh() }
            }
        }
    }

    fun sendVoice(file: java.io.File) {
        chatBusy = true
        chatStatus = tr("Turning your voice into text…", "يحوّل صوتك إلى نص…")
        activity.lifecycleScope.launch {
            try {
                val r = api.voice(file, session)
                chat.add(ChatMsg(true, r.optString("text")))
                addReply(r)
            } catch (e: Exception) {
                chat.add(ChatMsg(false, tr("Could not understand the voice message: ${e.message}", "تعذّر فهم الرسالة الصوتية: ${e.message}"), error = true))
            } finally {
                chatBusy = false
                file.delete()
            }
        }
    }

    /** Jarvis's text, then one card per approval request it created while answering. */
    private fun addReply(r: JSONObject) {
        r.optString("answer").takeIf { it.isNotBlank() }?.let { chat.add(ChatMsg(false, shown(it), run = r.optString("run"))) }
        r.optJSONArray("approvals")?.let { a -> for (i in 0 until a.length()) chat.add(ChatMsg(false, "", approval = a.getString(i))) }
        if ((r.optJSONArray("approvals")?.length() ?: 0) > 0) activity.lifecycleScope.launch { refresh() }
    }

    /** 👍/👎 on an answer: labels that run as training data on the server. Tapping the same one again clears it. */
    fun rate(m: ChatMsg, rating: Int) {
        val i = chat.indexOf(m).takeIf { it >= 0 } ?: return
        val value = if (m.rating == rating) 0 else rating
        chat[i] = m.copy(rating = value)
        activity.lifecycleScope.launch {
            try {
                api.feedback(m.run, value)
            } catch (e: Exception) {
                chat.indexOfFirst { it.run == m.run && !it.mine }.takeIf { it >= 0 }?.let { j -> chat[j] = chat[j].copy(rating = m.rating) }
            }
        }
    }

    /** Approve (after the fingerprint) or deny a request right from its card in the chat. */
    fun decideInChat(id: String, approve: Boolean, onDone: () -> Unit) {
        val go = {
            chatBusy = true
            chatStatus = if (approve) tr("Running…", "ينفّذ…") else tr("Denying the request…", "يرفض الطلب…")
            activity.lifecycleScope.launch {
                try {
                    addReply(api.chatDecide(session, id, approve))
                } catch (e: Exception) {
                    chat.add(ChatMsg(false, friendlyError(e), error = true))
                } finally {
                    chatBusy = false
                    onDone()
                    refresh()
                }
            }
            Unit
        }
        if (approve) authenticate(tr("Approve Lezrag's request $id", "الموافقة على طلب لزرگ $id")) { go() } else go()
    }

    /** A fresh conversation; the previous one stays in the history. */
    fun newChat() {
        chat.clear()
        session = newSession()
        chatTitle = null
    }

    /** Reopen a saved conversation: its messages and approval cards, and Jarvis remembers it. */
    fun openChat(id: String) {
        if (chatBusy) return
        activity.lifecycleScope.launch {
            try {
                val c = api.chatGet(id)
                chat.clear()
                c.optJSONArray("messages")?.objects()?.forEach { m ->
                    val mine = m.optString("role") == "user"
                    m.optString("text").takeIf { it.isNotBlank() }?.let { chat.add(ChatMsg(mine, if (mine) it else shown(it))) }
                    m.optJSONArray("approvals")?.let { a -> for (i in 0 until a.length()) chat.add(ChatMsg(false, "", approval = a.getString(i))) }
                }
                session = id
                chatTitle = c.optString("title")
                if (top is Screen.Chats) back()
                go(Screen.Chat())
            } catch (e: Exception) {
                toast = tr("Could not open the conversation: ${e.message}", "تعذّر فتح المحادثة: ${e.message}")
            }
        }
    }

    suspend fun loadRecent(q: String = "") {
        runCatching { api.chats(q) }.onSuccess { a -> recentChats.clear(); recentChats.addAll(a.objects()) }
    }

    /** Fingerprint (or the phone's PIN) before anything that needs the owner. */
    fun authenticate(reason: String, force: Boolean = false, onOk: () -> Unit) {
        if (!prefs.biometric && !force) { onOk(); return }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
                override fun onAuthenticationError(code: Int, msg: CharSequence) { toast = msg.toString() }
            })
        val info = BiometricPrompt.PromptInfo.Builder().setTitle(if (force) tr("Lezrag", "لزرگ") else tr("Confirm approval", "تأكيد الموافقة")).setSubtitle(reason)
        if (Build.VERSION.SDK_INT >= 30) info.setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
        else info.setDeviceCredentialAllowed(true)
        prompt.authenticate(info.build())
    }
}

fun newSession() = "app-" + System.currentTimeMillis().toString(36) + (1000..9999).random()

class MainActivity : FragmentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        state = AppState(this)
        state.prefs.ctOrder.split(",").mapNotNull { it.toIntOrNull() }.let { CtOrder.ids.addAll(it) }
        handle(intent)
        askPermissions()
        PushService.start(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    state.refresh()
                    delay(if (state.error == null) 10_000 else 5_000)
                }
            }
        }
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides Lang.dir) {
                Box(Modifier.fillMaxSize().screenBackground().systemBarsPadding()) {
                    BackHandler { state.back() }
                    AnimatedContent(state.top, Modifier.fillMaxSize().onGloballyPositioned { state.navOrigin = it.positionInRoot(); state.navSize = it.size },
                        transitionSpec = { navTransition(state.zoom, initialState, targetState) }, label = "nav") { s ->
                        when (s) {
                            Screen.Home -> HomeScreen(state)
                            is Screen.Chat -> ChatScreen(state, s.prefill)
                            is Screen.Approval -> ApprovalScreen(state, s.id)
                            Screen.Overview -> OverviewScreen(state)
                            Screen.Alerts -> AlertsScreen(state)
                            Screen.Containers -> ContainersScreen(state)
                            is Screen.Container -> ContainerScreen(state, s.vmid)
                            Screen.Settings -> SettingsScreen(state)
                            is Screen.Terminal -> TerminalScreen(state, s.target)
                            Screen.Chats -> ChatsScreen(state)
                            Screen.Customize -> CustomizeScreen(state)
                            Screen.Network -> NetworkScreen(state)
                            is Screen.Browser -> BrowserScreen(state, s.url)
                            Screen.Hardware -> HardwareScreen(state)
                            Screen.Storage -> com.mel.jarvis.ui.StorageScreen(state)
                            Screen.Forecast -> com.mel.jarvis.ui.ForecastScreen(state)
                        }
                    }
                    Toast(state)
                    if (com.mel.jarvis.ui.Intro.showingSplash) com.mel.jarvis.ui.Splash(state)
                }
            }
            LaunchedEffect(Unit) { state.refresh() }
        }
    }

    override fun onResume() { super.onResume(); AppVisible.now = true }
    override fun onPause() { super.onPause(); AppVisible.now = false }

    override fun onStart() { super.onStart(); com.mel.jarvis.ui.Intro.resumed() }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) com.mel.jarvis.ui.Intro.stopped()
        state.termUnlocked = false      // the terminal needs the fingerprint again next time
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent?.getStringExtra("approval")?.let { state.go(Screen.Approval(it)) }
        if (intent?.getStringExtra("screen") == "alerts") state.go(Screen.Alerts)
        intent?.getStringExtra("chat")?.let { state.openChat(it) }      // from a call: its written conversation
        intent?.removeExtra("approval"); intent?.removeExtra("screen"); intent?.removeExtra("chat")
    }

    private fun askPermissions() {
        val need = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
    }

    /** The push connection dies if Android puts the app to sleep: ask to be exempted (once). */
    fun askBatteryExemption() {
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            runCatching {
                com.mel.jarvis.ui.Intro.keep = true
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }
        }
    }

    fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    fun askMic() = requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
}

/** The server's raw LLM error is a wall of JSON: say what it means instead. */
fun friendlyError(e: Exception): String {
    val m = e.message ?: e.javaClass.simpleName
    return when {
        "LLM providers failed" in m || "RateLimit" in m ->
            tr("Lezrag can't think right now: the AI models are busy or hit their free limit. Try again in a minute.", "لزرگ لا يستطيع التفكير الآن: نماذج الذكاء الاصطناعي مشغولة أو بلغت حدّها المجاني. حاول بعد دقيقة.")
        "timeout" in m.lowercase() -> tr("Lezrag took too long and didn't answer. Try again.", "لزرگ استغرق وقتاً طويلاً ولم يرد. حاول مجدداً.")
        "401" in m -> tr("The access token is wrong. Check it in Settings.", "رمز الدخول غير صحيح. راجعه في الإعدادات.")
        else -> tr("Could not reach Lezrag: ${m.take(160)}", "تعذّر الوصول إلى لزرگ: ${m.take(160)}")
    }
}

/** Plain cross-fade, except into and out of a building tapped in the home scene: the camera flies into it. */
private fun navTransition(
    zoom: Pair<Screen, androidx.compose.ui.graphics.TransformOrigin>?, from: Screen, to: Screen,
): androidx.compose.animation.ContentTransform {
    val ease = androidx.compose.animation.core.FastOutSlowInEasing
    fun <T> t(ms: Int, delay: Int = 0) = androidx.compose.animation.core.tween<T>(ms, delay, ease)
    val o = zoom?.second
    return when {
        o != null && from == Screen.Home && to == zoom.first ->
            (androidx.compose.animation.scaleIn(t(520, 40), initialScale = 0.18f, transformOrigin = o) + fadeIn(t(360, 120))) togetherWith
                (androidx.compose.animation.scaleOut(t(520), targetScale = 3.2f, transformOrigin = o) + fadeOut(t(380)))
        o != null && to == Screen.Home && from == zoom.first ->
            (androidx.compose.animation.scaleIn(t(520), initialScale = 3.2f, transformOrigin = o) + fadeIn(t(380, 80))) togetherWith
                (androidx.compose.animation.scaleOut(t(480), targetScale = 0.18f, transformOrigin = o) + fadeOut(t(320)))
        else -> fadeIn(t(220)) togetherWith fadeOut(t(180))
    }
}
