package com.mel.jarvis

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

const val CH_APPROVAL = "approvals"
const val CH_ALERT = "alerts"
const val CH_INFO = "info"
const val CH_SERVICE = "service"
const val CH_CALL = "call"

class JarvisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Lang.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(listOf(
            NotificationChannel(CH_APPROVAL, tr("Approval requests", "طلبات الموافقة"), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_ALERT, tr("Alerts", "التنبيهات"), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_INFO, tr("Lezrag messages", "رسائل لزرگ"), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_SERVICE, tr("Server connection", "الاتصال بالخادم"), NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
            },
            NotificationChannel(CH_CALL, tr("Lezrag calls", "اتصال لزرگ"), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE),
                    android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 600, 800, 600)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            },
        ))
    }
}

/** Notification levels: 0 = all, 1 = important (priority >= 4), 2 = urgent only (priority 5). */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    var server: String
        get() = normalizeServer(p.getString("server", "") ?: "")
        set(v) = p.edit().putString("server", normalizeServer(v)).apply()
    var token: String
        get() = p.getString("token", "")!!
        set(v) = p.edit().putString("token", v.trim()).apply()
    var dayLevel: Int
        get() = p.getInt("dayLevel", 0)
        set(v) = p.edit().putInt("dayLevel", v).apply()
    var nightLevel: Int
        get() = p.getInt("nightLevel", 2)
        set(v) = p.edit().putInt("nightLevel", v).apply()
    var nightFrom: Int
        get() = p.getInt("nightFrom", 23)
        set(v) = p.edit().putInt("nightFrom", v).apply()
    var nightTo: Int
        get() = p.getInt("nightTo", 7)
        set(v) = p.edit().putInt("nightTo", v).apply()
    var morningSummary: Boolean
        get() = p.getBoolean("morningSummary", true)
        set(v) = p.edit().putBoolean("morningSummary", v).apply()
    /** Jarvis calls: 0 = off, 1 = urgent alerts + approvals, 2 = important alerts + approvals */
    var callMode: Int
        get() = p.getInt("callMode", 2)
        set(v) = p.edit().putInt("callMode", v).apply()
    var biometric: Boolean
        get() = p.getBoolean("biometric", true)
        set(v) = p.edit().putBoolean("biometric", v).apply()
    var since: String
        get() = p.getString("since", "")!!
        set(v) = p.edit().putString("since", v).apply()

    /** Home sections in the owner's order: "id:size:visible", size 0 = minimized, 1 = medium, 2 = large. */
    var homeLayout: String
        get() = p.getString("homeLayout", "")!!
        set(v) = p.edit().putString("homeLayout", v).apply()
    /** Version of the shipped home design the saved layout was made from (a new design replaces older ones once). */
    var homeVersion: Int
        get() = p.getInt("homeVersion", 0)
        set(v) = p.edit().putInt("homeVersion", v).apply()
    /** The home drawing's arrangement (floor size, moved buildings) as JSON; empty = automatic. */
    var sceneLayout: String
        get() = p.getString("sceneLayout", "")!!
        set(v) = p.edit().putString("sceneLayout", v).apply()
    /** Bottom bar tabs in order, comma separated Tab names (missing ones are hidden). */
    var tabs: String
        get() = p.getString("tabs", "")!!
        set(v) = p.edit().putString("tabs", v).apply()
    /** Container ids in the owner's order. */
    var ctOrder: String
        get() = p.getString("ctOrder", "")!!
        set(v) = p.edit().putString("ctOrder", v).apply()

    val configured get() = token.isNotBlank()

    /** Read-only ntfy token, fetched from /api/app/ntfy (behind the API token); ntfy refuses readers without one. */
    var ntfyToken: String
        get() = p.getString("ntfyToken", "")!!
        set(v) = p.edit().putString("ntfyToken", v).apply()

    /** ntfy is on the same host as the Jarvis API: port 80 over plain HTTP, 8443 behind tailscale serve (HTTPS). */
    val ntfyBase: String
        get() {
            val u = Uri.parse(server)
            return if (u.scheme == "https") "https://${u.host}:8443" else "http://${u.host}"
        }

    /** The connection is encrypted end to end (HTTPS through tailscale serve). */
    val secure get() = server.startsWith("https://")
}

class ApiError(val code: Int, message: String) : Exception(message)

class Api(private val prefs: Prefs) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(150, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun req(path: String) = Request.Builder()
        .url(prefs.server + path)
        .header("Authorization", "Bearer ${prefs.token}")

    private suspend fun exec(r: Request): String = withContext(Dispatchers.IO) {
        http.newCall(r).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val detail = runCatching { JSONObject(body).optString("detail") }.getOrNull()
                throw ApiError(resp.code, detail?.takeIf { it.isNotBlank() } ?: "HTTP ${resp.code}")
            }
            body
        }
    }

    suspend fun get(path: String) = exec(req(path).get().build())
    private suspend fun send(method: String, path: String, body: String) =
        exec(req(path).method(method, body.toRequestBody(jsonType)).build())
    suspend fun post(path: String, body: JSONObject = JSONObject()) =
        exec(req(path).post(body.toString().toRequestBody(jsonType)).build())

    /** One spoken sentence (WAV) to text on the server; "" when it was only noise. */
    suspend fun transcribe(wav: ByteArray, lang: String): String {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("lang", lang)
            .addFormDataPart("audio", "sentence.wav", wav.toRequestBody("audio/wav".toMediaType()))
            .build()
        return JSONObject(exec(req("/api/transcribe").post(body).build())).optString("text")
    }

    suspend fun setLang(lang: String) = send("PUT", "/api/lang", JSONObject().put("lang", lang).toString())

    /** Lezrag's voice for [text] as MP3 (ElevenLabs / Unreal Speech on the server), or null: use the phone's voice. */
    suspend fun tts(text: String, lang: String): ByteArray? = withContext(Dispatchers.IO) {
        val r = req("/api/tts").post(JSONObject().put("text", text).put("lang", lang).toString().toRequestBody(jsonType)).build()
        runCatching { http.newCall(r).execute().use { if (it.isSuccessful) it.body?.bytes() else null } }.getOrNull()
    }

    suspend fun overview() = JSONObject(get("/api/app/overview"))
    suspend fun cpu() = JSONArray(get("/api/app/cpu"))
    suspend fun container(vmid: Int) = JSONObject(get("/api/app/containers/$vmid"))
    suspend fun logs(vmid: Int) = JSONObject(get("/api/app/containers/$vmid/logs?lines=30")).optString("text")
    suspend fun action(vmid: Int, action: String, name: String = "") =
        JSONObject(post("/api/app/containers/$vmid/$action", JSONObject().put("name", name)))
    /** The owner's terminal: one root command on "host" or a container id. */
    suspend fun exec(target: String, command: String, timeout: Int = 120) = JSONObject(
        exec(req("/api/app/exec").post(JSONObject().put("target", target).put("command", command)
            .put("timeout", timeout).toString().toRequestBody(jsonType)).build()))
    suspend fun events(limit: Int = 60) = JSONArray(get("/api/app/events?limit=$limit"))
    /** Network: "" = overview, "/devices", "/dns?client=…", "/captures/<name>", … (raw JSON text) */
    suspend fun net(path: String = "") = get("/api/app/network$path")
    suspend fun hardware(minutes: Int = 60) = JSONObject(get("/api/app/hardware?minutes=$minutes"))
    /** Every disk (with SMART), Proxmox storage, the thin pool, each container's disk and the backups. */
    suspend fun storage() = JSONObject(get("/api/app/storage"))
    /** {items: [{key, level, title, detail, series, proj, limit, eta_days, …}]}, refreshed hourly on the server. */
    suspend fun forecast(refresh: Boolean = false) = JSONObject(get("/api/app/forecast" + if (refresh) "?refresh=1" else ""))
    /** The time machine: one frame per minute (1–24 h) or half hour (7 days), and the events in that window. */
    suspend fun timeline(hours: Int) = JSONObject(get("/api/app/timeline?hours=$hours"))
    suspend fun setCooling(profile: String) = JSONObject(post("/api/app/hardware/profile", JSONObject().put("profile", profile)))
    suspend fun netPost(path: String, body: JSONObject) = JSONObject(post("/api/app/network$path", body))
    suspend fun approval(id: String) = JSONObject(get("/api/app/approvals/$id"))
    suspend fun decide(id: String, approve: Boolean) =
        JSONObject(post("/api/app/approvals/$id/${if (approve) "approve" else "deny"}"))
    /** {"answer", "approvals": [ids created while answering]} */
    suspend fun chat(text: String, session: String) =
        JSONObject(post("/api/chat", JSONObject().put("message", text).put("session", session)))
    /** Voice calls: the answer as it is written, one event per line: {"sentence"}, {"tool"}, {"error"}, then {"done", "answer", "approvals"}. */
    fun chatStream(text: String, session: String): Flow<JSONObject> = flow {
        val r = req("/api/chat/stream").post(JSONObject().put("message", text).put("session", session).toString().toRequestBody(jsonType)).build()
        http.newCall(r).execute().use { resp ->
            if (!resp.isSuccessful) {
                val detail = runCatching { JSONObject(resp.body?.string().orEmpty()).optString("detail") }.getOrNull()
                throw ApiError(resp.code, detail?.takeIf { it.isNotBlank() } ?: "HTTP ${resp.code}")
            }
            val src = resp.body!!.source()
            while (true) {
                val line = src.readUtf8Line() ?: break
                if (line.isNotBlank()) emit(JSONObject(line))
            }
        }
    }.flowOn(Dispatchers.IO)
    /** The owner's verdict on an answer (1 good, -1 bad, 0 clears): training data for a local model. */
    suspend fun feedback(run: String, rating: Int) =
        JSONObject(post("/api/app/feedback", JSONObject().put("run", run).put("rating", rating)))
    /** Approve/deny from inside the chat; Jarvis then reads the outcome and answers. */
    suspend fun chatDecide(session: String, id: String, approve: Boolean) =
        JSONObject(post("/api/chat/approval", JSONObject().put("session", session).put("id", id).put("approve", approve)))
    /** Saved conversations, newest first: [{id, title, updated, count, last, source}] */
    suspend fun chats(q: String = "") = JSONArray(get("/api/chats?limit=200&q=" + Uri.encode(q)))
    suspend fun chatGet(id: String) = JSONObject(get("/api/chats/" + Uri.encode(id)))
    suspend fun chatRename(id: String, title: String) = send("PATCH", "/api/chats/" + Uri.encode(id), JSONObject().put("title", title).toString())
    suspend fun chatDelete(id: String) = exec(req("/api/chats/" + Uri.encode(id)).delete().build())
    /** Quick command buttons, shared with the web page: [{label, command}] */
    suspend fun quick() = JSONArray(get("/api/web/quick"))
    suspend fun saveQuick(items: JSONArray) = JSONArray(send("PUT", "/api/web/quick", items.toString()))
    suspend fun resetChat(session: String) =
        post("/api/chat/reset", JSONObject().put("message", "-").put("session", session))

    suspend fun voice(file: File, session: String): JSONObject {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("session", session)
            .addFormDataPart("audio", file.name, file.asRequestBody("audio/mp4".toMediaType()))
            .build()
        return JSONObject(exec(req("/api/voice").post(body).build()))
    }
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

/** A command the owner typed in the chat, run on the server without the model (direct.py there):
 *  "$ command   [where]", then its output. Shown as a terminal shows it. */
fun isCommandReply(text: String): Boolean = text.startsWith("$ ")

/** The text of one of Lezrag's bubbles: a command's output as it is, anything else without Markdown. */
fun shown(text: String): String = if (isCommandReply(text)) text.trimEnd() else plain(text)

/** Strip the Markdown the model sometimes writes: the app shows plain text. */
fun plain(text: String): String = text
    .replace(Regex("(?m)^\\s*```[A-Za-z0-9_+-]*\\s*$"), "")   // code fences, with their language tag
    .replace(Regex("(\\*\\*|__|`{1,3})"), "")
    .replace(Regex("(?m)^\\s*\\|?\\s*:?-{3,}.*$"), "")
    .replace(Regex("(?m)^\\s*\\|(.*)\\|\\s*$")) { m -> m.groupValues[1].split("|").joinToString(" · ") { it.trim() } }
    .replace(Regex("(?m)^#{1,6}\\s*"), "")
    .replace(Regex("(?m)^\\s*[-*]\\s+"), "• ")
    .replace(Regex("\n{3,}"), "\n\n")
    .trim()

/**
 * Forgiving server address: "192.168.100.53", "192.168.100.53/8080", "http://192.168.100.53/jarvis"
 * all become http://192.168.100.53:8080. The API always listens on 8080 unless a port is given.
 * A tailnet name ("host.tailnet.ts.net") or an https:// address becomes https://name, with no port
 * (tailscale serve answers on 443).
 */
fun normalizeServer(raw: String): String {
    val s = raw.trim().replace('،', ',').replace(Regex("\\s"), "")
    if (s.isEmpty()) return "http://192.168.100.53:8080"
    val m = Regex("^(?:(https?)://)?([^/:]+)(?::(\\d+))?(?:/(\\d+))?").find(s) ?: return "http://192.168.100.53:8080"
    val host = m.groupValues[2].lowercase()
    val scheme = m.groupValues[1].lowercase().ifEmpty { if (host.endsWith(".ts.net")) "https" else "http" }
    val given = m.groupValues[3].ifEmpty { m.groupValues[4] }
    if (scheme == "https") return if (given.isEmpty() || given == "443") "https://$host" else "https://$host:$given"
    return "$scheme://$host:${given.ifEmpty { "8080" }}"
}
