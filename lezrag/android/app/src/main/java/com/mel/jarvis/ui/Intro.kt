package com.mel.jarvis.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mel.jarvis.AppState
import com.mel.jarvis.tr
import kotlinx.coroutines.delay

/**
 * The app's opening: the splash, then the home screen coming in, piece by piece.
 * [startedAt] is 0 while the splash shows; when it ends everything that waits on the intro starts its
 * entrance, timed from that moment. Anything composed long after (another visit to home) shows at once.
 */
object Intro {
    var startedAt by mutableLongStateOf(0L)
        private set
    fun start() { if (startedAt == 0L) startedAt = SystemClock.uptimeMillis() }
    /** Set before the app opens a screen of its own (a call, a system setting): coming back is not a reopening. */
    var keep = false
    private var stoppedAt = 0L
    /** The app left the screen (closed, sent to the background). */
    fun stopped() { stoppedAt = SystemClock.uptimeMillis() }
    /** The app is back: the splash and the entrance play again, unless it was only a moment or our own screen. */
    fun resumed() {
        if (stoppedAt != 0L && !keep && SystemClock.uptimeMillis() - stoppedAt > 800) { startedAt = 0L; showingSplash = true }
        keep = false; stoppedAt = 0L
    }
    /** The splash is on screen (it keeps fading for a moment after the intro starts). */
    var showingSplash by mutableStateOf(true)
}

/** 0 → 1 over [dur] ms, [delayMs] after the intro started (1 at once if that moment has passed). */
@Composable
fun introProgress(delayMs: Int, dur: Int): Float {
    val start = Intro.startedAt
    fun now() = if (start == 0L) 0f else ((SystemClock.uptimeMillis() - start - delayMs).toFloat() / dur).coerceIn(0f, 1f)
    val a = remember { Animatable(now()) }
    LaunchedEffect(start) {
        if (start == 0L) { a.snapTo(0f); return@LaunchedEffect }       // the splash is back: wait hidden under it
        val wait = start + delayMs - SystemClock.uptimeMillis()
        if (wait > 0) { a.snapTo(0f); delay(wait) }
        val from = now()
        if (from < 1f) { a.snapTo(from); a.animateTo(1f, tween(((1 - from) * dur).toInt(), easing = LinearEasing)) }
        else a.snapTo(1f)
    }
    return a.value
}

private fun ease(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
private fun outBack(x: Float): Float { val t = x.coerceIn(0f, 1f) - 1; return 1 + t * t * (2.6f * t + 1.6f) }

/** Step between two buttons coming in, ms. */
const val POP_STEP = 110

/** The control pops in on its turn ([order] 0, 1, 2…): rises, grows past its size and settles. */
fun Modifier.popIn(order: Int): Modifier = composed {
    val k = introProgress(INTRO_BUTTONS + order * POP_STEP, 560)
    val lift = with(LocalDensity.current) { 26.dp.toPx() }
    graphicsLayer {
        alpha = ease(k * 1.6f)
        val b = outBack(k)
        translationY = (1 - b) * lift
        scaleX = 0.6f + 0.4f * b; scaleY = scaleX
    }
}

/** When the buttons begin (after the splash has faded), and when the drawing's scan begins. */
const val INTRO_BUTTONS = 350
const val INTRO_SCAN = 200
const val INTRO_SCAN_MS = 2200

/** The splash: the logo snapping, the name, a slow line filling. Stays at least [MIN_MS], and until the
 *  server's first answer (or [MAX_MS]); then it fades away and the intro starts. */
private const val MIN_MS = 3000L
private const val MAX_MS = 6500L

@Composable
fun Splash(state: AppState) {
    var leaving by remember { mutableStateOf(false) }
    val t0 = remember { SystemClock.uptimeMillis() }
    val out = remember { Animatable(0f) }
    val fill = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        fill.animateTo(0.8f, tween(MIN_MS.toInt(), easing = androidx.compose.animation.core.FastOutSlowInEasing))
        while (state.overview == null && state.error == null && SystemClock.uptimeMillis() - t0 < MAX_MS) delay(100)
        fill.animateTo(1f, tween(350))
        leaving = true
        Intro.start()           // the home screen starts coming in while the splash fades over it
        out.animateTo(1f, tween(750, easing = LinearEasing))
        Intro.showingSplash = false
    }
    val inK = introSelf(0, 900)
    val nameK = introSelf(500, 900)
    val breathe by rememberInfiniteTransition(label = "splash").animateFloat(0.4f, 0.85f,
        infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "b")
    val o = out.value
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1 - ease(o) }.screenBackground(), contentAlignment = Alignment.Center) {
        Column(Modifier.graphicsLayer { val s = 1f + 0.12f * ease(o); scaleX = s; scaleY = s },
            horizontalAlignment = Alignment.CenterHorizontally) {
            SnapLogo(Modifier.size(132.dp).graphicsLayer { alpha = ease(inK); val s = 0.7f + 0.3f * outBack(inK); scaleX = s; scaleY = s }
                .glow(C.teal, 60.dp), C.teal, pause = 380, stroke = 4.6f)
            Spacer(Modifier.height(22.dp))
            Column(Modifier.graphicsLayer { alpha = ease(nameK); translationY = (1 - ease(nameK)) * 30f },
                horizontalAlignment = Alignment.CenterHorizontally) {
                T(tr("Lezrag", "لزرگ"), 34, weight = FontWeight.Bold)
                T(if (leaving) tr("Ready", "جاهز") else tr("Connecting to the server…", "جارٍ الاتصال بالسيرفر…"), 14, C.sub.copy(alpha = breathe))
                Spacer(Modifier.height(18.dp))
                Box(Modifier.width(150.dp).height(3.dp).clip(RoundedCornerShape(50)).background(C.track)) {
                    Box(Modifier.fillMaxWidth(fill.value).height(3.dp).clip(RoundedCornerShape(50)).background(C.teal))
                }
            }
        }
    }
}

/** Like [introProgress] but timed from the splash's own first frame. */
@Composable
private fun introSelf(delayMs: Int, dur: Int): Float {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(delayMs.toLong()); a.animateTo(1f, tween(dur, easing = LinearEasing)) }
    return a.value
}
