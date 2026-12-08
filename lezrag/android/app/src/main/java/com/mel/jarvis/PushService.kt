package com.mel.jarvis

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Keeps one streaming connection to the self-hosted ntfy server (topic "jarvis")
 * and turns Jarvis's messages into native notifications. Replaces the ntfy app.
 */
class PushService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(100, TimeUnit.SECONDS)   // ntfy sends a keepalive every 45 s
        .retryOnConnectionFailure(true)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = NotificationCompat.Builder(this, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(tr("Lezrag connected", "لزرگ متصل"))
            .setContentText(tr("Receiving alerts from the server", "يستقبل التنبيهات من الخادم"))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openApp(this, null, 0))
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
        if (loop?.isActive != true) loop = scope.launch { run() }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun run() {
        val prefs = Prefs(this)
        if (prefs.since.isBlank()) prefs.since = (System.currentTimeMillis() / 1000).toString()
        while (scope.isActive) {
            try {
                if (prefs.ntfyToken.isBlank())
                    prefs.ntfyToken = JSONObject(Api(prefs).get("/api/app/ntfy")).optString("token")
                val url = "${prefs.ntfyBase}/jarvis/json?since=${prefs.since}"
                val req = Request.Builder().url(url)
                if (prefs.ntfyToken.isNotBlank()) req.header("Authorization", "Bearer ${prefs.ntfyToken}")
                http.newCall(req.build()).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) prefs.ntfyToken = ""   // fetch a fresh one next time
                    if (!resp.isSuccessful) throw ApiError(resp.code, "ntfy ${resp.code}")
                    val src = resp.body!!.source()
                    while (scope.isActive) {
                        val line = src.readUtf8Line() ?: break
                        if (line.isBlank()) continue
                        val msg = JSONObject(line)
                        if (msg.optString("event") != "message") continue
                        prefs.since = msg.optString("id")
                        handle(prefs, msg)
                    }
                }
            } catch (e: Exception) {
                delay(5000)
            }
        }
    }

    private fun handle(prefs: Prefs, msg: JSONObject) {
        val tags = msg.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        if ("jarvis-bot" !in tags) return                       // the owner's own messages to Jarvis
        val priority = msg.optInt("priority", 3)
        val title = msg.optString("title")
        val body = msg.optString("message")
        val kind = Kind.of(title, tags)
        if (kind == Kind.SUMMARY && !prefs.morningSummary) return
        if (kind == Kind.CALL) { Caller.ring(this, kind, title, body, null); return }   // asked for: always rings
        if (kind != Kind.APPROVAL && "telephone" !in tags && !allowed(prefs, priority)) return
        notify(this, msg.optString("id").hashCode(), kind, title, body, priority, approvalId(msg))
        if (Caller.shouldCall(this, kind, priority, tags)) Caller.ring(this, kind, title, body, approvalId(msg))
    }

    private fun allowed(prefs: Prefs, priority: Int): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val night = if (prefs.nightFrom > prefs.nightTo) h >= prefs.nightFrom || h < prefs.nightTo
        else h in prefs.nightFrom until prefs.nightTo
        val level = if (night) prefs.nightLevel else prefs.dayLevel
        return when (level) { 0 -> true; 1 -> priority >= 4; else -> priority >= 5 }
    }

    private fun approvalId(msg: JSONObject): String? {
        val actions = msg.optJSONArray("actions") ?: return null
        for (i in 0 until actions.length()) {
            val m = Regex("/approvals/([0-9a-f]+)/approve").find(actions.getJSONObject(i).optString("url"))
            if (m != null) return m.groupValues[1]
        }
        return null
    }

    companion object {
        fun start(ctx: Context) {
            if (!Prefs(ctx).configured) return
            ContextCompat.startForegroundService(ctx, Intent(ctx, PushService::class.java))
        }
    }
}

enum class Kind(val label: String, val color: Int) {
    APPROVAL(tr("Approval request", "طلب موافقة"), 0xFFF26B6B.toInt()),
    ALERT(tr("Fault alert", "تنبيه عطل"), 0xFFF26B6B.toInt()),
    DIAGNOSIS(tr("Diagnosis", "تشخيص"), 0xFFF5C26B.toInt()),
    RECOVERY(tr("Recovery", "تعافٍ"), 0xFF3FE0C5.toInt()),
    ACTION(tr("Lezrag ran", "لزرگ نفّذ"), 0xFF3FE0C5.toInt()),
    REBOOT(tr("Restart", "إعادة تشغيل"), 0xFFA98BF5.toInt()),
    SUMMARY(tr("Morning summary", "ملخص الصباح"), 0xFFA98BF5.toInt()),
    CHAT(tr("Lezrag's reply", "رد لزرگ"), 0xFF3FE0C5.toInt()),
    CALL(tr("Call from Lezrag", "اتصال من لزرگ"), 0xFF3FE0C5.toInt());

    companion object {
        fun of(title: String, tags: List<String>) = when {
            "telephone_receiver" in tags -> CALL      // the owner asked Lezrag to call
            "lock" in tags -> APPROVAL
            "warning" in tags || "hourglass" in tags || "x" in tags -> ALERT
            "stethoscope" in tags -> DIAGNOSIS
            "white_check_mark" in tags -> RECOVERY
            "hammer_and_wrench" in tags -> ACTION
            "arrows_counterclockwise" in tags -> REBOOT
            "sunny" in tags -> SUMMARY
            else -> if (title.contains("نفّذ") || title.contains(" ran") || title.contains("✅") || title.contains("❌")) ACTION else CHAT
        }
    }
}

/** Drop the emoji and the "Lezrag:" prefix (in English or Arabic) the server puts in titles: the app styles them itself. */
fun cleanTitle(title: String): String =
    title.replace(Regex("^[^\\p{L}]*"), "").removePrefix("Lezrag").removePrefix("لزرگ").trimStart(':', ' ').ifBlank { tr("Lezrag", "لزرگ") }

fun openApp(ctx: Context, approval: String?, code: Int, screen: String? = null): PendingIntent {
    val i = Intent(ctx, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    approval?.let { i.putExtra("approval", it) }
    screen?.let { i.putExtra("screen", it) }
    return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

fun notify(ctx: Context, id: Int, kind: Kind, title: String, body: String, priority: Int, approval: String?) {
    val channel = when (kind) {
        Kind.APPROVAL -> CH_APPROVAL
        Kind.ALERT, Kind.REBOOT -> if (priority >= 4) CH_ALERT else CH_INFO
        else -> CH_INFO
    }
    val text = plain(body)
    val heading = when (kind) {
        Kind.APPROVAL -> "${kind.label} · ${text.lineSequence().firstOrNull { it.startsWith("Tool") || it.startsWith("الأداة") }?.substringAfter(":")?.trim() ?: ""}"
        else -> "${kind.label} · ${cleanTitle(title)}".trimEnd(' ', '·')
    }
    val b = NotificationCompat.Builder(ctx, channel)
        .setSmallIcon(R.drawable.ic_notify)
        .setColor(kind.color)
        .setContentTitle(heading)
        .setContentText(text.lineSequence().firstOrNull().orEmpty())
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setAutoCancel(true)
        .setPriority(if (priority >= 4 || kind == Kind.APPROVAL) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(openApp(ctx, approval, id, if (kind == Kind.ALERT || kind == Kind.DIAGNOSIS) "alerts" else null))
    if (kind == Kind.APPROVAL && approval != null) {
        b.setCategory(NotificationCompat.CATEGORY_REMINDER)
        b.addAction(0, tr("Approve", "موافقة"), openApp(ctx, approval, id + 1))   // approval needs the fingerprint: open the app
        val deny = Intent(ctx, ActionReceiver::class.java).putExtra("deny", approval).putExtra("nid", id)
        b.addAction(0, tr("Deny", "رفض"), PendingIntent.getBroadcast(ctx, id + 2, deny,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
    }
    runCatching { ctx.getSystemService(NotificationManager::class.java).notify(id, b.build()) }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = PushService.start(context)
}

/** "Deny" straight from the notification: no fingerprint needed to say no. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("deny") ?: return
        val nid = intent.getIntExtra("nid", 0)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            val ok = runCatching { Api(Prefs(context)).decide(id, false) }.isSuccess
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.cancel(nid)
            if (!ok) {
                nm.notify(nid, NotificationCompat.Builder(context, CH_INFO).setSmallIcon(R.drawable.ic_notify)
                    .setContentTitle(tr("Could not deny request $id", "تعذّر رفض الطلب $id")).setContentText(tr("Open the app and try again", "افتح التطبيق وحاول مجدداً")).build())
            }
            pending.finish()
        }
    }
}
