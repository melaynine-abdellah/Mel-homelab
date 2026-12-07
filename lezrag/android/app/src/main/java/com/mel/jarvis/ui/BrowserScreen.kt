package com.mel.jarvis.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.webkit.ConsoleMessage
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mel.jarvis.AppState
import com.mel.jarvis.Screen
import com.mel.jarvis.tr

/** Addresses on the home network, the server's Tailscale net or this phone: their self-signed certificates are accepted. */
private fun isPrivate(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    if (host == "localhost" || host.endsWith(".ts.net") || host.endsWith(".local") || host.endsWith(".lan")) return true
    val p = host.split(".").mapNotNull { it.toIntOrNull() }
    if (p.size != 4) return false
    return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) || (p[0] == 100 && p[1] in 64..127)
}

/** "192.168.100.49:8000" → "http://192.168.100.49:8000" */
fun toUrl(s: String): String {
    val t = s.trim()
    return if (t.isEmpty() || t.contains("://")) t else "http://$t"
}

/** What the browser saw while loading the current page. */
private class Inspect {
    var url by mutableStateOf("")
    var title by mutableStateOf("")
    var status by mutableStateOf<Int?>(null)          // main page HTTP error code (null = no error)
    var error by mutableStateOf<String?>(null)         // main page failed to load at all
    var loadMs by mutableStateOf<Long?>(null)
    var tls by mutableStateOf("plain")                 // plain | secure | untrusted
    var resources by mutableIntStateOf(0)
    val failed = mutableStateListOf<String>()
    val console = mutableStateListOf<String>()
    var started = 0L
    fun reset(u: String) {
        url = u; status = null; error = null; loadMs = null; resources = 0; failed.clear(); console.clear()
        tls = if (u.startsWith("https")) "secure" else "plain"; started = System.currentTimeMillis()
    }
    val problems get() = (if (status != null || error != null) 1 else 0) + failed.size + console.size
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(state: AppState, start: String?) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val ins = remember { Inspect() }
    var address by remember { mutableStateOf(start.orEmpty()) }
    var onStart by remember { mutableStateOf(start.isNullOrBlank()) }
    var progress by remember { mutableIntStateOf(0) }
    var canBack by remember { mutableStateOf(false) }
    var canFwd by remember { mutableStateOf(false) }
    var showInspect by remember { mutableStateOf(false) }

    val web = remember {
        WebView(context).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#17181B"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    if (url != ins.url) ins.reset(url) else ins.started = System.currentTimeMillis()
                    address = url
                }
                override fun onPageFinished(view: WebView, url: String) {
                    ins.loadMs = System.currentTimeMillis() - ins.started
                    ins.title = view.title.orEmpty()
                    canBack = view.canGoBack(); canFwd = view.canGoForward()
                }
                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    address = url; canBack = view.canGoBack(); canFwd = view.canGoForward()
                }
                override fun onLoadResource(view: WebView, url: String) { ins.resources++ }
                override fun onReceivedHttpError(view: WebView, req: WebResourceRequest, resp: WebResourceResponse) {
                    if (req.isForMainFrame) ins.status = resp.statusCode
                    else ins.failed.add("${resp.statusCode}  ${req.url}")
                }
                override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                    if (req.isForMainFrame) ins.error = err.description.toString()
                    else ins.failed.add("${err.description}  ${req.url}")
                }
                @SuppressLint("WebViewClientOnReceivedSslError")
                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                    // the home lab's own services (Proxmox…) use self-signed certificates: accepted there only
                    if (isPrivate(Uri.parse(error.url).host)) { ins.tls = "untrusted"; handler.proceed() }
                    else { handler.cancel(); ins.error = tr("The site's certificate isn't trusted", "شهادة الموقع غير موثوقة") }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, p: Int) { progress = p }
                override fun onReceivedTitle(view: WebView, title: String?) { ins.title = title.orEmpty() }
                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR)
                        ins.console.add("${m.message()}  (${m.sourceId().substringAfterLast('/')}:${m.lineNumber()})")
                    return true
                }
            }
            if (!start.isNullOrBlank()) loadUrl(toUrl(start))
        }
    }
    DisposableEffect(Unit) { onDispose { web.stopLoading(); web.destroy() } }

    fun open(u: String) {
        val url = toUrl(u)
        if (url.isBlank()) return
        focus.clearFocus(); onStart = false; showInspect = false; address = url
        ins.reset(url); web.loadUrl(url)
    }
    BackHandler(showInspect || (!onStart && canBack)) { if (showInspect) showInspect = false else web.goBack() }

    Column(Modifier.fillMaxSize()) {
        // address bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Icons.Outlined.Close, { state.back() }, size = 46.dp)
            Spacer(Modifier.width(8.dp))
            Row(Modifier.weight(1f).height(46.dp).glass(RoundedCornerShape(50)).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (!onStart) {
                    val (icon, col) = when (ins.tls) {
                        "secure" -> Icons.Outlined.Lock to C.teal
                        "untrusted" -> Icons.Outlined.LockOpen to C.amber
                        else -> Icons.Outlined.LockOpen to C.sub
                    }
                    Icon(icon, null, tint = col, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                }
                BasicTextField(address, { address = it }, singleLine = true, cursorBrush = SolidColor(C.teal),
                    textStyle = TextStyle(color = C.text, fontSize = 15.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { open(address) }),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (address.isEmpty()) T(tr("Address, e.g. 192.168.100.49:8000", "العنوان، مثل 192.168.100.49:8000"), 15, C.sub, maxLines = 1)
                        inner()
                    })
            }
            Spacer(Modifier.width(8.dp))
            CircleButton(if (progress in 1..99) Icons.Outlined.Close else Icons.Outlined.Refresh,
                { if (progress in 1..99) web.stopLoading() else if (onStart) open(address) else { ins.reset(web.url ?: address); web.reload() } },
                size = 46.dp)
        }
        // progress
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (!onStart && progress in 1..99) Box(Modifier.fillMaxWidth(progress / 100f).fillMaxHeight().background(LocalAccent.current))
        }
        // the page is a native view that draws over anything stacked on it: everything else goes beside it
        if (!onStart && (ins.error != null || ins.status != null)) ErrorBanner(ins, Modifier.align(Alignment.CenterHorizontally)) { showInspect = true }
        if (onStart) StartPage(state, Modifier.weight(1f).fillMaxWidth()) { open(it) }
        AndroidView({ web }, Modifier.fillMaxWidth().then(if (onStart) Modifier.height(0.dp) else Modifier.weight(1f)),
            update = { it.visibility = if (onStart) android.view.View.GONE else android.view.View.VISIBLE })
        if (showInspect && !onStart) InspectPanel(state, ins, Modifier) { showInspect = false }
        // toolbar
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            ToolButton(Icons.AutoMirrored.Outlined.ArrowBack, !onStart && canBack) { web.goBack() }
            ToolButton(Icons.AutoMirrored.Outlined.ArrowForward, !onStart && canFwd) { web.goForward() }
            ToolButton(Icons.Outlined.Home, true) { onStart = true; showInspect = false; address = "" }
            Box {
                ToolButton(Icons.Outlined.ManageSearch, !onStart, on = showInspect) { showInspect = !showInspect }
                if (!onStart && ins.problems > 0) Box(Modifier.align(Alignment.TopEnd).size(12.dp).clip(CircleShape).background(C.red))
            }
            ToolButton(LezragIcon, !onStart) { state.go(Screen.Chat(askText(ins))) }
        }
    }
}

@Composable
private fun ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, on: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(50.dp).clip(CircleShape).background(if (on) Color.White else C.glass).border(1.dp, if (on) Color.White else C.stroke, CircleShape)
        .clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = when { on -> C.ink; enabled -> C.text; else -> C.sub.copy(alpha = 0.4f) }, modifier = Modifier.size(24.dp))
    }
}

private fun askText(ins: Inspect): String {
    val facts = buildList {
        ins.status?.let { add("HTTP $it") }
        ins.error?.let { add(tr("load error: $it", "خطأ تحميل: $it")) }
        ins.loadMs?.let { add(tr("loaded in $it ms", "حُمّلت في $it ms")) }
        if (ins.failed.isNotEmpty()) add(tr("${ins.failed.size} failed resources: ", "${ins.failed.size} موارد فشلت: ") + ins.failed.take(5).joinToString("; "))
        if (ins.console.isNotEmpty()) add(tr("console errors: ", "أخطاء الكونسول: ") + ins.console.take(5).joinToString("; "))
    }.joinToString(" · ")
    return tr("Check the service at ${ins.url}. In the app's browser: ${facts.ifEmpty { "it loaded without errors" }}. Find out if anything is wrong on the server side (container, service, logs) and suggest a fix.",
        "افحص الخدمة على ${ins.url}. في متصفح التطبيق: ${facts.ifEmpty { "حُمّلت بلا أخطاء" }}. اعرف هل هناك مشكلة من جهة السيرفر (الحاوية، الخدمة، السجلات) واقترح حلاً.")
}

@Composable
private fun ErrorBanner(ins: Inspect, modifier: Modifier, onOpen: () -> Unit) {
    Row(modifier.padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(50)).background(Color(0xF21C1D21)).border(1.dp, C.red.copy(alpha = 0.6f), RoundedCornerShape(50))
        .clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(C.red, 8.dp); Spacer(Modifier.width(10.dp))
        T(ins.status?.let { tr("The page answered $it", "الصفحة ردّت بـ $it") } ?: ins.error.orEmpty(), 14, C.text, maxLines = 1)
    }
}

/** The page's health: what loaded, how fast, what failed. */
@Composable
private fun InspectPanel(state: AppState, ins: Inspect, modifier: Modifier, close: () -> Unit) {
    Column(modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
        .background(Color(0xF7202226)).border(1.dp, C.stroke, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
        .verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T(tr("Inspect", "فحص"), 19, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Icon(Icons.Outlined.Close, null, tint = C.sub, modifier = Modifier.size(24.dp).clickable(onClick = close))
        }
        T(ins.title.ifEmpty { ins.url }, 15, maxLines = 2)
        T(ins.url, 12, C.sub, mono = true, maxLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val ok = ins.status == null && ins.error == null
            Fact(tr("Status", "الحالة"), when { ins.error != null -> tr("failed", "فشل"); ins.status != null -> "${ins.status}"; ins.loadMs == null -> "…"; else -> "OK" },
                if (ok) LocalAccent.current else C.red, Modifier.weight(1f))
            Fact(tr("Load", "التحميل"), ins.loadMs?.let { if (it < 1000) "$it ms" else "%.1f s".format(it / 1000.0) } ?: "…",
                if ((ins.loadMs ?: 0) > 3000) C.amber else C.text, Modifier.weight(1f))
            Fact(tr("Security", "الأمان"), when (ins.tls) { "secure" -> "HTTPS"; "untrusted" -> tr("self-signed", "ذاتية"); else -> "HTTP" },
                when (ins.tls) { "secure" -> LocalAccent.current; "untrusted" -> C.amber; else -> C.sub }, Modifier.weight(1f))
            Fact(tr("Requests", "الطلبات"), "${ins.resources}", C.text, Modifier.weight(1f))
        }
        if (ins.tls == "plain") T(tr("Plain HTTP: what's sent (passwords too) is readable on the network.", "HTTP غير مشفّر: ما يُرسل (وكلمات المرور) مقروء على الشبكة."), 13, C.sub)
        if (ins.tls == "untrusted") T(tr("Self-signed certificate, accepted because the address is on your own network.", "شهادة ذاتية التوقيع، قُبلت لأن العنوان على شبكتك."), 13, C.sub)
        ins.error?.let { CardLabel(tr("Load error", "خطأ التحميل")); T(it, 14, C.red) }
        if (ins.failed.isNotEmpty()) {
            CardLabel(tr("Failed resources (${ins.failed.size})", "موارد فشلت (${ins.failed.size})"))
            CodeBlock(ins.failed.take(20).joinToString("\n"))
        }
        if (ins.console.isNotEmpty()) {
            CardLabel(tr("Console errors (${ins.console.size})", "أخطاء الكونسول (${ins.console.size})"))
            CodeBlock(ins.console.take(20).joinToString("\n"))
        }
        if (ins.problems == 0 && ins.loadMs != null) T(tr("No errors on this page ✓", "لا أخطاء في هذه الصفحة ✓"), 14, LocalAccent.current)
        Spacer(Modifier.height(4.dp))
        PrimaryButton(tr("Ask Lezrag to check it", "اطلب من لزرگ فحصها"), LezragIcon, { state.go(Screen.Chat(askText(ins))) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun Fact(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier.glass(RoundedCornerShape(12.dp)).padding(vertical = 10.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        T(value, 15, color, FontWeight.Bold, maxLines = 1)
        T(label, 11, C.sub, maxLines = 1)
    }
}

/** The start page: the server's own web pages, ready to open. */
@Composable
private fun StartPage(state: AppState, modifier: Modifier, open: (String) -> Unit) {
    val o = state.overview
    // only services with a web page (not database ports)
    val svcs = services(o).filter { it.address.substringAfterLast(':') !in setOf("3306", "5432", "6379", "9000", "443") }
    val cts = containers(o)
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(tr("Services", "الخدمات"), tr("open one to check it", "افتح واحدة لفحصها"), Modifier.padding(start = 4.dp, top = 6.dp, bottom = 4.dp))
        svcs.forEach { s -> Link(s.name, s.address, if (s.up) LocalAccent.current else C.red,
            if (s.up) (s.ms?.let { if (it < 1) "<1 ms" else "%.0f ms".format(it) } ?: "") else tr("down", "متوقفة")) { open(s.address) } }
        Link("Proxmox", "https://192.168.100.42:8006", LocalAccent.current, tr("server panel", "لوحة السيرفر")) { open("https://192.168.100.42:8006") }
        SectionTitle(tr("Containers", "الحاويات"), tr("their web port 80", "منفذ الويب 80"), Modifier.padding(start = 4.dp, top = 10.dp, bottom = 4.dp))
        cts.filter { it.ip != null }.forEach { c ->
            Link(c.name, c.ip!!, if (c.running) C.sub else C.red, "CT ${c.vmid}") { open(c.ip) }
        }
    }
}

@Composable
private fun Link(name: String, address: String, color: Color, right: String, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(horizontal = 16.dp, vertical = 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Dns, null, tint = color, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                T(name, 16, weight = FontWeight.Medium, maxLines = 1)
                T(address, 13, C.sub, mono = true, maxLines = 1)
            }
            T(right, 13, if (color == C.red) C.red else C.sub)
        }
    }
}
