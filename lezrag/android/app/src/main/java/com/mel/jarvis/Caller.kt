package com.mel.jarvis

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import java.util.Calendar

/**
 * "Jarvis is calling": for urgent alerts and approval requests the app rings like a phone call
 * (full-screen over the lock screen, ringtone until answered, declined, or 45 seconds pass).
 * Answering opens [CallActivity], where Jarvis speaks the alert and listens to the owner.
 */
object Caller {
    const val CALL_NID = 7001
    private const val RING_MS = 45_000L

    /** Whether this push should ring. Never while the owner is already looking at the app. */
    fun shouldCall(ctx: Context, kind: Kind, priority: Int, tags: List<String>): Boolean {
        if (InCall.now) return false                                  // never ring over a call in progress
        if ("telephone" in tags) return true                          // critical outage: always a call
        val p = Prefs(ctx)
        if (p.callMode == 0 || AppVisible.now) return false
        if ("hourglass" in tags) return false                         // "still firing" reminders: a notification is enough
        val wanted = when (kind) {
            Kind.APPROVAL -> true
            Kind.ALERT -> priority >= (if (p.callMode == 1) 5 else 4)
            else -> false
        }
        if (!wanted) return false
        // quiet hours: only what the night level lets through
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val night = if (p.nightFrom > p.nightTo) h >= p.nightFrom || h < p.nightTo else h in p.nightFrom until p.nightTo
        return !night || priority >= 5 || p.nightLevel == 0
    }

    fun canRingFullScreen(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun ring(ctx: Context, kind: Kind, title: String, body: String, approval: String?) {
        val call = Intent(ctx, CallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("kind", kind.name).putExtra("title", title).putExtra("body", body)
            .putExtra("approval", approval).putExtra("at", System.currentTimeMillis())
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val full = PendingIntent.getActivity(ctx, 71, call, flags)
        val answer = PendingIntent.getActivity(ctx, 72, Intent(call).putExtra("answer", true), flags)
        val decline = PendingIntent.getBroadcast(ctx, 73, Intent(ctx, CallReceiver::class.java), flags)
        val jarvis = Person.Builder().setName(tr("Lezrag", "لزرگ")).setImportant(true)
            .setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_launcher)).build()
        val line = if (kind == Kind.APPROVAL) tr("Needs your approval", "يطلب موافقتك") else plain(body).lineSequence().firstOrNull().orEmpty()
        val n = NotificationCompat.Builder(ctx, CH_CALL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(kind.color)
            .setContentTitle(tr("Lezrag is calling", "لزرگ يتصل"))
            .setContentText(line)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(jarvis, decline, answer))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .setOngoing(true)
            .setTimeoutAfter(RING_MS)
            .build()
        n.flags = n.flags or Notification.FLAG_INSISTENT           // keep ringing until answered
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(CALL_NID, n) }
    }

    fun stopRinging(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(CALL_NID)
}

/** Whether the app is on screen (no call then: the owner already sees it). */
object AppVisible { @Volatile var now = false }
object InCall { @Volatile var now = false }

/** "Decline" from the ringing notification. The regular notification stays, so nothing is lost. */
class CallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Caller.stopRinging(context)
}
