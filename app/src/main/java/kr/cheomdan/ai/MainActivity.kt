package kr.cheomdan.ai

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceResponse
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** 화면을 껐다 켜도 두뇌와 대화가 살아 있도록 첨단 AI는 앱에 하나만 둔다. */
object Home {
    private val main = Handler(Looper.getMainLooper())
    private var ai: CheomdanAi? = null
    @Volatile var screen: MainActivity? = null
    val io = Executors.newSingleThreadExecutor()

    @Synchronized fun ai(a: android.content.Context): CheomdanAi = ai ?: run {
        val app = a.applicationContext
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> runCatching { File(app.filesDir, "crash.txt").writeText("오류 ${java.util.Date()} ${t.name}\n${e.stackTraceToString()}") }; before?.uncaughtException(t, e) }
        CheomdanAi(File(app.filesDir, "cheomdan-ai"), LiteRtBrain(File(app.cacheDir, "brain").apply { mkdirs() })) { e -> main.post {
            if (e.optString("type") == "state") Keep.set(app, when (e.optString("status")) {
                "fetching" -> "두뇌를 받는 중 ${e.optString("detail")}%"; "copying" -> "두뇌를 옮기는 중 ${e.optString("detail")}%"; "opening" -> "두뇌를 여는 중"; "studying" -> "공부하는 중"; "testing" -> "시험 보는 중"; else -> null
            })
            screen?.show(e)
        } }.also { ai = it; it.boot() }
    }
}

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var frame: FrameLayout
    private val voice by lazy { Voice(this) { show(it) } }
    private var backupPassword = ""
    private var pending: ByteArray? = null
    private val bridgeThread = HandlerThread("cheomdan-ui").apply { start() }
    @Volatile private var port: WebMessagePort? = null
    private var shareDialog: AlertDialog? = null
    private fun closePort() { val p = port; port = null; runCatching { p?.close() } }
    private fun connectPort(v: WebView) {
        closePort()
        val pair = v.createWebMessageChannel(); port = pair[0]
        pair[0].setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(sender: WebMessagePort, message: WebMessage) {
                if (port !== sender || isFinishing || isDestroyed) return
                try {
                    val raw = message.data ?: return
                    if (raw.length > 65_536) return
                    val obj = JSONObject(raw)
                    Bridge().call(obj.getString("name"), obj.getJSONObject("args").toString())
                } catch (_: Exception) { toast("화면 요청을 처리하지 못했습니다.") }
            }
        }, Handler(bridgeThread.looper))
        try { v.postWebMessage(WebMessage("cheomdan-native-v1", arrayOf(pair[1])), Uri.parse(APP_ORIGIN)) }
        catch (_: Exception) { closePort(); runCatching { pair[1].close() }; toast("화면 연결에 실패했습니다. 앱을 다시 열어 주세요.") }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val paper = Color.parseColor(if (dark) "#101512" else "#F4F6F2")
        frame = FrameLayout(this).apply { setBackgroundColor(paper) }
        web = WebView(this).apply {
            setBackgroundColor(paper)
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.textZoom = (resources.configuration.fontScale * 100).toInt().coerceIn(85, 130)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse =
                    if (r.isForMainFrame && r.url.toString() == APP_URL) WebResourceResponse("text/html", "UTF-8", assets.open("ui.html")) else WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream(byteArrayOf()))
                override fun onPageFinished(v: WebView, url: String) { if (url == APP_URL) { if (port == null) connectPort(v) } else closePort() }
                override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { closePort(); frame.removeAllViews(); v.destroy(); recreate(); return true }
            }
        }
        frame.addView(web, FrameLayout.LayoutParams(-1, -1))
        setContentView(frame)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            frame.setOnApplyWindowInsetsListener { v, i ->
                val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(s.left, s.top, s.right, s.bottom); WindowInsets.CONSUMED
            }
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
        }
        window.statusBarColor = Color.TRANSPARENT; window.navigationBarColor = Color.TRANSPARENT
        Home.screen = this
        web.loadDataWithBaseURL(APP_URL, assets.open("ui.html").use { String(it.readBytes()) }, "text/html", "utf-8", APP_URL)
        if (b == null) shared(intent)
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        if (code != MIC) return
        if (r.firstOrNull() == PackageManager.PERMISSION_GRANTED) voice.listen()
        else show(JSONObject().put("type", "listenEnd").put("text", "마이크를 허용해야 말로 할 수 있습니다. 키보드의 마이크를 쓰셔도 됩니다."))
    }
    override fun onStop() { voice.leave(); super.onStop() }
    override fun onDestroy() { shareDialog?.dismiss(); closePort(); bridgeThread.quitSafely(); voice.close(); if (Home.screen === this) Home.screen = null; super.onDestroy() }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); shared(i) }

    @Deprecated("안드로이드 구버전 호환") override fun onBackPressed() {
        web.evaluateJavascript("UI.back()") { if (it != "true") moveTaskToBack(true) }
    }

    fun show(e: JSONObject) {
        if (e.optString("type") == "state") {
            val work = e.optString("status") in setOf("testing", "fetching", "copying", "opening", "answering", "studying")
            if (work) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        runCatching { port?.postMessage(WebMessage(e.toString())) }
    }
    private fun toast(t: String) = runOnUiThread { show(JSONObject().put("type", "toast").put("text", t)) }

    inner class Bridge {
        fun call(name: String, args: String) {
            val a = JSONObject(args); val j = Home.ai(this@MainActivity)
            when (name) {
                "hello" -> { j.wake(); j.refresh(); if (j.dailyOn) Night.plan(this@MainActivity) else Night.cancel(this@MainActivity) }
                "daily" -> {
                    val net = getSystemService(ConnectivityManager::class.java)
                    if (net.activeNetwork == null) toast("인터넷이 안 됩니다. 와이파이를 켜 주세요.") else j.daily(true)
                }
                "exam" -> j.exam()
                "openUrl" -> { val u = Uri.parse(a.getString("url")); if (u.scheme == "https") runOnUiThread { start(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE), 0) } }
                "ask" -> j.ask(a.getString("text"), a.optString("doc").ifEmpty { null })
                "stop" -> j.stop()
                "again" -> j.again()
                "newChat" -> j.newChat()
                "openChat" -> j.openChat(a.getString("id"))
                "deleteChat" -> j.deleteChat(a.getString("id"))
                "remember" -> j.addMemory(a.getString("text"))
                "forget" -> j.deleteMemory(a.getString("id"))
                "fix" -> j.fix(a.getString("question"), a.getString("right"))
                "clearUnknowns" -> j.clearUnknowns()
                "source" -> j.source(a.getString("doc"), a.getInt("chunk"))
                "setRoom" -> j.setRoom(a.getInt("room"))
                "moveDoc" -> j.moveDoc(a.getString("id"), a.getInt("room"))
                "notes" -> j.notes(a.getString("id"))
                "deleteNote" -> j.deleteNote(a.getString("id"), a.getString("text"))
                "deleteDoc" -> j.deleteDoc(a.getString("id"))
                "study" -> j.study()
                "open" -> j.open()
                "set" -> { j.setOption(a.getString("key"), a.getString("value")); if (a.getString("key") == "daily") { if (j.dailyOn) Night.plan(this@MainActivity) else Night.cancel(this@MainActivity) } }
                "fetchModel" -> {
                    val net = getSystemService(ConnectivityManager::class.java)
                    if (net.activeNetwork == null) toast("인터넷이 안 됩니다. 와이파이를 켜 주세요.")
                    else if (net.isActiveNetworkMetered && !a.optBoolean("anyway")) runOnUiThread { show(JSONObject().put("type", "metered")) }
                    else j.fetchModel(filesDir.usableSpace)
                }
                "pickModel" -> pick(MODEL)
                "pickDoc" -> pick(if (a.optBoolean("chat")) CHAT_DOC else DOC)
                "backup" -> { backupPassword = a.optString("password"); runOnUiThread { start(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, "첨단 AI-백업-${java.time.LocalDate.now()}.cheomdan-ai"), SAVE) } }
                "pickBackup" -> pick(LOAD)
                "restore" -> { val p = pending; if (p != null) Home.io.execute { j.restore(p, a.optString("password")) } }
                "diagnose" -> { val t = diagnose(j); runOnUiThread { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("첨단 AI 진단", t)) }; toast("진단을 복사했습니다. 붙여 넣어 보내 주세요.") }
                "listen" -> runOnUiThread { if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) voice.listen() else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MIC) }
                "listenStop" -> runOnUiThread { voice.stopListening() }
                "speak" -> runOnUiThread { voice.say(a.getString("text")) }
                "copy" -> runOnUiThread { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("첨단 AI", a.getString("text"))) }
                "link" -> LINKS[a.getString("id")]?.let { u -> runOnUiThread { start(Intent(Intent.ACTION_VIEW, Uri.parse(u)), 0) } }
            }
        }
    }

    /** 대화나 기억의 내용은 넣지 않는다. */
    private fun diagnose(j: CheomdanAi): String = buildString {
        val am = getSystemService(ActivityManager::class.java); val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        appendLine("첨단 AI ${packageManager.getPackageInfo(packageName, 0).versionName} · ${Build.MODEL} · 안드로이드 ${Build.VERSION.RELEASE} · 메모리 ${mem.availMem shr 20}/${mem.totalMem shr 20}MB · 빈 공간 ${filesDir.usableSpace shr 20}MB")
        appendLine(j.diagnosis())
        if (Build.VERSION.SDK_INT >= 30) am.getHistoricalProcessExitReasons(null, 0, 4).forEach { e ->
            appendLine("꺼짐 ${java.util.Date(e.timestamp)} 이유 ${e.reason} 상태 ${e.status} ${e.description.orEmpty().take(200)}")
            if (e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) runCatching { e.traceInputStream?.use { s -> appendLine(String(s.readLimited(4_000_000, "")).replace(Regex("[^\\x20-\\x7E\\n]+"), " ").take(2500)) } }
        }
        File(filesDir, "crash.txt").takeIf { it.isFile }?.let { appendLine(it.readText().take(3000)) }
    }

    private fun start(i: Intent, code: Int) { try { startActivityForResult(i, code) } catch (_: Exception) { toast("이 일을 할 앱을 찾지 못했습니다.") } }
    private fun pick(code: Int) = runOnUiThread { start(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")), code) }

    private fun info(u: Uri): Pair<String, Long> = contentResolver.query(u, null, null, null, null)?.use { c ->
        if (!c.moveToFirst()) return@use null
        val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); val s = c.getColumnIndex(OpenableColumns.SIZE)
        (if (n >= 0) c.getString(n) else null).orEmpty() to (if (s >= 0 && !c.isNull(s)) c.getLong(s) else -1L)
    } ?: (u.lastPathSegment.orEmpty() to -1L)

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val u = data?.data; if (result != RESULT_OK || u == null || u.scheme != "content") return
        val j = Home.ai(this)
        Home.io.execute {
            try {
                when (code) {
                    MODEL -> { val (n, s) = info(u); j.importModel(n, s, filesDir.usableSpace) { contentResolver.openInputStream(u) ?: error("파일을 열지 못했습니다.") } }
                    DOC, CHAT_DOC -> { val (n, _) = info(u); val id = j.addDoc(n, read(u, n)); if (id != null && code == CHAT_DOC) runOnUiThread { show(JSONObject().put("type", "attach").put("id", id).put("name", n)) } }
                    SAVE -> { val b = j.backup(backupPassword); backupPassword = ""; (contentResolver.openOutputStream(u, "wt") ?: error("파일을 만들지 못했습니다.")).use { it.write(b) }; j.backupDone() }
                    LOAD -> { val b = contentResolver.openInputStream(u)!!.use { it.readLimited(300 * 1024 * 1024, "백업 파일이 너무 큽니다.") }; pending = b; runOnUiThread { show(JSONObject().put("type", "restore").put("locked", Backup.isLocked(b))) } }
                }
            } catch (t: Throwable) { toast(t.message?.takeIf { m -> m.any { Tokens.isHangul(it) } } ?: "파일을 처리하지 못했습니다.") }
        }
    }

    private fun read(u: Uri, name: String): String {
        if (!name.lowercase().endsWith(".pdf")) return DocText.extract(name, contentResolver.openInputStream(u)!!.use { it.readLimited(DocText.MAX_FILE, "파일이 너무 큽니다(30MB까지).") })
        check(Build.VERSION.SDK_INT >= 35) { "PDF 읽기는 안드로이드 15부터 됩니다. TXT나 DOCX로 바꿔 넣어 주세요." }
        val out = StringBuilder()
        contentResolver.openFileDescriptor(u, "r")!!.use { fd ->
            PdfRenderer(fd).use { r ->
                for (i in 0 until r.pageCount) { r.openPage(i).use { p -> p.textContents.forEach { out.append(it.text) } }; out.append("\n\n"); if (out.length > DocText.MAX_CHARS) break }
            }
        }
        return DocText.clean(out.toString())
    }

    /** Explicit consent is required before untrusted external content enters private memory. */
    private fun shared(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND) return
        val mime = i.type.orEmpty()
        if (!mime.startsWith("text/") && mime != "application/pdf") return
        val text = runCatching { i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(DocText.MAX_CHARS) }.getOrNull()
        @Suppress("DEPRECATION") val u = runCatching { i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) }.getOrNull()
        if (u != null && u.scheme != "content") return
        if (u == null && text.isNullOrBlank()) return
        val subject = runCatching { i.getStringExtra(Intent.EXTRA_SUBJECT)?.take(40) }.getOrNull()
        shareDialog?.dismiss()
        shareDialog = AlertDialog.Builder(this).setTitle("외부 자료 가져오기")
            .setMessage("다른 앱에서 전달된 자료입니다. 첨단 AI의 현재 전문 분야에 저장하시겠습니까?")
            .setNegativeButton("취소", null).setPositiveButton("저장") { _, _ ->
                val j = Home.ai(this)
                Home.io.execute {
                    try {
                        if (u != null) { val (n, _) = info(u); j.addDoc(n, read(u, n)) }
                        else if (!text.isNullOrBlank()) j.addDoc((subject ?: text.trim().lineSequence().first()).take(40), text)
                    } catch (t: Throwable) { toast(t.message?.takeIf { m -> m.any { Tokens.isHangul(it) } } ?: "공유한 것을 읽지 못했습니다.") }
                }
            }.show()
    }

    private companion object {
        const val APP_ORIGIN = "https://cheomdan-ai.invalid"
        const val APP_URL = "$APP_ORIGIN/"
        const val MODEL = 1; const val DOC = 2; const val CHAT_DOC = 3; const val SAVE = 4; const val LOAD = 5; const val MIC = 6
        val LINKS = mapOf("e4b" to "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm?download=true", "e2b" to (CheomdanAi.BRAIN_URL + "?download=true"))
    }
}
