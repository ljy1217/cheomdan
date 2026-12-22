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
    private var commandDialog: AlertDialog? = null
    private var pendingDocRoom: Int? = null
    private var pendingScriptRoom: Int? = null
    private data class PendingExport(val selection: CheomdanAi.ExportSelection, val payload: ExportTools.Payload)
    private var pendingExport: PendingExport? = null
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
        if (code == NOTIFY) { Home.io.execute { ReminderJob.schedule(this) }; toast(if (ReminderJob.notificationsAllowed(this)) "알림 권한이 허용되었습니다." else "알림이 꺼져 있습니다. 예약 목록에서 확인하세요."); return }
        if (code != MIC) return
        if (r.firstOrNull() == PackageManager.PERMISSION_GRANTED) show(JSONObject().put("type", "listenEnd").put("text", "마이크가 허용되었습니다. 듣기를 시작하려면 마이크를 다시 눌러 주세요."))
        else show(JSONObject().put("type", "listenEnd").put("text", "마이크를 허용해야 말로 할 수 있습니다. 키보드의 마이크를 쓰셔도 됩니다."))
    }
    override fun onResume() { super.onResume(); voice.enter(); Home.io.execute { ReminderJob.schedule(this) } }
    override fun onPause() { voice.leave(); super.onPause() }
    override fun onStop() { voice.leave(); super.onStop() }
    override fun onDestroy() { pendingExport = null; shareDialog?.dismiss(); commandDialog?.dismiss(); closePort(); bridgeThread.quitSafely(); voice.close(); if (Home.screen === this) Home.screen = null; super.onDestroy() }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); shared(i) }

    @Deprecated("안드로이드 구버전 호환") override fun onBackPressed() {
        web.evaluateJavascript("UI.back()") { if (it != "true") moveTaskToBack(true) }
    }

    fun show(e: JSONObject) {
        if (e.optString("type") == "state") {
            val work = e.optString("status") in setOf("testing", "fetching", "copying", "opening", "answering", "studying", "tooling")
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
                "ask" -> { val text = a.getString("text"); val cmd = ToolCommand.parse(text); if (cmd == null) j.ask(text, a.optString("doc").ifEmpty { null }) else dispatchTool(j, text, cmd) }
                "loadProgramDraft" -> {
                    val room = a.getInt("room")
                    val request = a.getInt("request")
                    val event = JSONObject().put("type", "programDraft").put("room", room).put("request", request)
                    try { event.put("source", j.programDraft(room)) }
                    catch (_: Exception) { event.put("error", "코드를 불러오지 못했습니다. 분야를 확인하고 다시 열어 주세요.") }
                    runOnUiThread { show(event) }
                }
                "saveProgramDraft" -> {
                    val room = a.getInt("room")
                    try {
                        j.saveProgramDraft(room, a.getString("source"))
                        toast("현재 전문 분야에 코드를 저장했습니다.")
                    } catch (_: Exception) { toast("코드를 저장하지 못했습니다. 분야와 8192바이트 제한을 확인하세요.") }
                }
                "runProgramDraft" -> {
                    val room = a.getInt("room")
                    if (room != j.currentRoom()) toast("전문 분야가 바뀌었습니다.")
                    else {
                        val source = a.getString("source")
                        if (source.isBlank()) toast("실행할 코드를 입력하세요.")
                        else try {
                            j.saveProgramDraft(room, source)
                            confirmJavaScript(j, "/개발실실행", source, room) { show(JSONObject().put("type", "programRunApproved").put("room", room).put("request", a.getInt("request"))) }
                        } catch (_: Exception) { toast("코드를 저장하지 못했습니다. 실행하지 않았습니다.") }
                    }
                }
                "labAction" -> {
                    val room = a.getInt("room")
                    if (room != j.currentRoom()) toast("전문 분야가 바뀌었습니다.")
                    else try {
                        val command = FeatureLab.command(a.getString("action"), a.optString("value"), a.optString("extra"))
                        val parsed = ToolCommand.parse(command) ?: error("잘못된 명령")
                        dispatchTool(j, command, parsed)
                    } catch (e: IllegalArgumentException) { toast(e.message ?: "입력 내용을 확인하세요.") }
                }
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
                "exportAnswer" -> {
                    val selection = j.exportSelection(a.getString("chat"), a.getInt("index"), a.getLong("time"))
                    runOnUiThread { chooseExport(j, selection) }
                }
                "researchLink" -> ExportTools.researchUrl(a.getString("url"))?.let { safe ->
                    runOnUiThread { start(Intent(Intent.ACTION_VIEW, Uri.parse(safe)).addCategory(Intent.CATEGORY_BROWSABLE), 0) }
                }
                "copy" -> runOnUiThread { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("첨단 AI", a.getString("text"))) }
                "link" -> LINKS[a.getString("id")]?.let { u -> runOnUiThread { start(Intent(Intent.ACTION_VIEW, Uri.parse(u)), 0) } }
            }
        }
    }

    /** Native confirmation for operations sending data outside the device or enabling automation. */
    private fun confirmTool(title: String, message: String, action: () -> Unit) = runOnUiThread {
        if (isFinishing || isDestroyed || commandDialog != null) return@runOnUiThread
        commandDialog = AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton("취소", null).setPositiveButton("확인") { _, _ -> action() }
            .create().apply { setOnDismissListener { commandDialog = null }; show() }
    }

    private fun dispatchTool(j: CheomdanAi, text: String, cmd: ToolCommand) {
        val a = cmd.argument
        fun run(op: () -> String, after: (() -> Unit)? = null) { j.runTool(text, op, after) }
        when (cmd.kind) {
            ToolCommand.Kind.HELP, ToolCommand.Kind.INVALID -> run({ ToolCommand.help })
            ToolCommand.Kind.FILE_PICK -> run({ "파일 선택 요청입니다. 선택 후 저장된 파일은 /파일목록에서 확인하세요." }, { pick(DOC) })
            ToolCommand.Kind.FILE_LIST -> run({ j.documentList() })
            ToolCommand.Kind.FILE_READ -> run({ j.documentRead(a) })
            ToolCommand.Kind.LIBRARY_SEARCH -> run({ j.librarySearch(a) })
            ToolCommand.Kind.LIBRARY_READ -> run({ j.libraryRead(a) })
            ToolCommand.Kind.COMBINED_SEARCH -> {
                val room = j.currentRoom()
                if (a.length > 160) { run({ "검색어는 160자까지 입력하세요." }); return }
                confirmTool("통합 검색", "한국어/영어 위키백과와 Crossref에 다음 검색어만 전송합니다. 파일이나 대화는 전송하지 않습니다.\n\n$a") { Home.io.execute { j.combinedSearch(text, a, room) } }
            }
            ToolCommand.Kind.FILE_ANALYSIS -> run({ j.documentAnalysis(a) })
            ToolCommand.Kind.WORKBENCH -> show(JSONObject().put("type", "programOpen"))
            ToolCommand.Kind.WORKBENCH_RUN -> toast("개발실에서 직접 코드를 선택하여 실행하세요.")
            ToolCommand.Kind.JAVASCRIPT -> confirmJavaScript(j,text,a,j.currentRoom())
            ToolCommand.Kind.JAVASCRIPT_PICK -> run({ "JavaScript 파일을 선택하세요. 원문 확인 후 격리된 실행기에서 실행합니다." }, { pick(JS_DOC) })
            ToolCommand.Kind.SCRIPT_PICK -> run({ "스크립트 파일 선택. UTF-8 원문을 확인하고 승인해야 실행합니다." }, { pick(SCRIPT_DOC) })
            ToolCommand.Kind.SCRIPT -> run({ ScriptTools.run(a) })
            ToolCommand.Kind.ACADEMIC_SEARCH -> {
                if (a.length > AcademicSearch.MAX_QUERY_CHARS) { run({ "검색어는 160자까지 입력하세요." }); return }
                confirmTool("논문 검색", "Crossref 학술 서지정보 검색에 다음 검색어만 전송합니다. 전문 또는 최신성을 보장하지 않습니다.\n\n$a") { run({ AcademicSearch.search(a) }) }
            }
            ToolCommand.Kind.COLLABORATE -> {
                if (j.currentRoom() != 0 || j.state().optString("status") != "ready") { run({ "총사령관 분야에서 두뇌를 연결한 후 /협업 을 실행하세요." }); return }
                confirmTool("전문가 협업", "같은 로컬 모델이 11개 분야 의견과 총사령관 종합을 순차 생성합니다. 시간이 걸릴 수 있습니다. 외부 검색·파일 전송·실행은 하지 않습니다.") { Home.io.execute { j.collaborate(text,a) } }
            }
            ToolCommand.Kind.VOICE_CHECK -> runOnUiThread { val report = voice.diagnostics(); Home.io.execute { j.runTool(text, { report }) } }
            ToolCommand.Kind.PROGRAM -> run({ ProgramTools.run(a) })
            ToolCommand.Kind.SEARCH -> {
                if (a.length > 160) { run({ "검색어는 160자까지 입력하세요." }); return }
                confirmTool("인터넷 검색", "한국어 위키백과로 다음 검색어만 보냅니다.\n\n$a") { run({ ResearchTools.search(a) }) }
            }
            ToolCommand.Kind.REMINDER_LIST -> run({ ReminderJob.store(this).list() })
            ToolCommand.Kind.REMINDER_CANCEL -> run({ ReminderJob.store(this).cancel(a) + if (ReminderJob.schedule(this)) "\n예약 일정 갱신 요청 완료." else "\n일정 갱신 실패. 앱을 다시 여세요." })
            ToolCommand.Kind.REMINDER_ADD -> run({
                val result = ReminderJob.store(this).add(a)
                if (result.startsWith("예약 저장 완료")) {
                    val scheduled = ReminderJob.schedule(this)
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        runOnUiThread { if (!isFinishing && !isDestroyed) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFY) }
                    result + (if (scheduled) "\n시스템 일정 등록 요청 완료. 시각은 보장되지 않습니다." else "\n시스템 일정 등록 실패. 앱을 다시 여세요.") +
                        (if (ReminderJob.notificationsAllowed(this)) "" else "\n알림 허용 필요. 예약 기록은 앱에 보관됩니다.")
                } else result
            })
            ToolCommand.Kind.DAILY_STATUS -> { val state = j.state(); run({ DailyTools.status(state) }) }
            ToolCommand.Kind.DAILY_TOPICS -> run({ val topics = DailyTools.topics(a); j.setOption("topics", topics.joinToString(",")); val actual = j.state().optJSONArray("topics"); if (actual != null && topics.all { t -> (0 until actual.length()).any { actual.optString(it) == t } }) "연구 분야 저장: " + topics.joinToString(", ") else "연구 분야 저장 확인 실패." })
            ToolCommand.Kind.DAILY_COLLECT -> {
                val room = j.currentRoom()
                if (getSystemService(ConnectivityManager::class.java).activeNetwork == null) { toast("인터넷 연결이 없습니다."); return }
                confirmTool("공개 자료 수집", "선택한 분야의 등록된 공개 뉴스 및 논문 출처를 읽습니다. 대화와 파일은 전송하지 않으며 AI 분석은 실행하지 않습니다.") {
                    Home.io.execute { j.collectOnly(text, room) }
                }
            }
            ToolCommand.Kind.DAILY_START -> {
                if (j.state().optString("status") != "ready") { run({ "매일 공부는 모델 연결 후 시작할 수 있습니다. /공부상태에서 확인하세요." }); return }
                if (getSystemService(ConnectivityManager::class.java).activeNetwork == null) { run({ "인터넷 연결이 없습니다." }); return }
                confirmTool("매일 공부", "등록된 공개 연구 출처를 수집합니다. 모델이 준비되어 있어야 합니다.") { run({ "공부 시작 요청입니다. 실제 수집·노트 결과는 /공부상태에서 확인하세요." }, { j.daily(true) }) }
            }
            ToolCommand.Kind.DAILY_AUTO -> when (a) {
                "켜기" -> confirmTool("자동 공부 켜기", "충전 및 와이파이 조건에서 공개 자료를 수집하도록 예약합니다. 재부팅한 뒤 앱을 열어야 합니다.") { run({ j.setOption("daily","true"); val r = Night.plan(this); if (j.dailyOn && r.isSuccess) "자동 공부 설정 켜짐. 시스템 예약 요청 완료. 실제 연구 결과는 /공부상태에서 확인하세요." else "자동 연구 예약 실패. 설정을 확인하세요." }) }
                "끄기" -> run({ j.setOption("daily","false"); Night.cancel(this); if (!j.dailyOn) "자동 공부를 껐습니다." else "설정 변경에 실패했습니다." })
                else -> run({ "/자동공부 켜기 또는 /자동공부 끄기 를 입력하세요." })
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

    private fun confirmJavaScript(j: CheomdanAi, text: String, source: String, room: Int, onConfirm: (() -> Unit)? = null) {
        if (source.isBlank() || source.toByteArray(Charsets.UTF_8).size > JavaScriptEngine.MAX_SOURCE_BYTES) {
            toast("JavaScript 코드는 1~8192바이트까지 가능합니다."); return
        }
        confirmTool("JavaScript 프로그램 실행", "격리된 실행기에서 아래 코드만 실행합니다. 브라우저·Node.js·파일·인터넷 접근은 제공하지 않습니다.\n\n$source") {
            onConfirm?.invoke()
            Home.io.execute { j.executeJavaScript(text,source,room) { code, cancelled -> JavaScriptClient.run(applicationContext,code,cancelled) } }
        }
    }

    private fun chooseExport(j: CheomdanAi, selection: CheomdanAi.ExportSelection) {
        if (isFinishing || isDestroyed || commandDialog != null || pendingExport != null) return
        if (!j.exportStillCurrent(selection)) { toast("현재 대화에서 다시 선택하세요."); return }
        val choices = selection.items.mapIndexed { i, p ->
            if (i == 0) "전체 답변 저장 (.txt)" else "코드 $i 저장 (.${p.filename.substringAfterLast('.')})"
        }.toTypedArray()
        commandDialog = AlertDialog.Builder(this).setTitle("첨단 AI 파일 저장")
            .setItems(choices) { _, which ->
                if (!j.exportStillCurrent(selection)) { toast("대화가 바뀌었습니다. 다시 선택하세요."); return@setItems }
                val payload = selection.items[which]
                pendingExport = PendingExport(selection, payload)
                try {
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType(payload.mime)
                        .putExtra(Intent.EXTRA_TITLE, payload.filename), EXPORT_DOC)
                } catch (_: Exception) { pendingExport = null; toast("파일을 저장할 앱을 찾지 못했습니다.") }
            }.setNegativeButton("취소", null).create().apply {
                setOnDismissListener { commandDialog = null }; show()
            }
    }

    private fun start(i: Intent, code: Int) { try { startActivityForResult(i, code) } catch (_: Exception) { toast("이 일을 할 앱을 찾지 못했습니다.") } }
    private fun pick(code: Int) = runOnUiThread { if (code in setOf(DOC, CHAT_DOC)) pendingDocRoom = Home.ai(this).currentRoom(); if (code == SCRIPT_DOC || code == JS_DOC) pendingScriptRoom = Home.ai(this).currentRoom(); start(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")), code) }

    private fun info(u: Uri): Pair<String, Long> = contentResolver.query(u, null, null, null, null)?.use { c ->
        if (!c.moveToFirst()) return@use null
        val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); val s = c.getColumnIndex(OpenableColumns.SIZE)
        (if (n >= 0) c.getString(n) else null).orEmpty() to (if (s >= 0 && !c.isNull(s)) c.getLong(s) else -1L)
    } ?: (u.lastPathSegment.orEmpty() to -1L)

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val export = if (code == EXPORT_DOC) pendingExport.also { pendingExport = null } else null
        val scriptRoom = if (code == SCRIPT_DOC || code == JS_DOC) pendingScriptRoom.also { pendingScriptRoom = null } else null
        val u = data?.data; if (result != RESULT_OK || u == null || u.scheme != "content") return
        val j = Home.ai(this)
        val selectedRoom = pendingDocRoom; if (code in setOf(DOC, CHAT_DOC)) pendingDocRoom = null
        Home.io.execute {
            try {
                when (code) {
                    EXPORT_DOC -> {
                        require(export != null && j.exportStillCurrent(export.selection)) { "대화가 변경되거나 저장 요청이 만료되었습니다. 다시 선택하세요." }
                        val bytes = export.payload.text.toByteArray(Charsets.UTF_8)
                        require(bytes.size <= ExportTools.MAX_BYTES) { "저장할 내용이 너무 큽니다." }
                        (contentResolver.openOutputStream(u, "wt") ?: error("파일을 만들지 못했습니다.")).use { it.write(bytes) }
                        toast("선택한 파일에 저장했습니다.")
                    }
                    JS_DOC -> {
                        require(scriptRoom != null && j.currentRoom() == scriptRoom) { "분야가 변경되었습니다. 파일을 다시 선택하세요." }
                        val source = ScriptFile.decode(contentResolver.openInputStream(u)!!.use { it.readLimited(JavaScriptEngine.MAX_SOURCE_BYTES, "JavaScript 파일은 8192바이트까지 가능합니다.") })
                        confirmJavaScript(j,"/자바스크립트파일",source,scriptRoom)
                    }
                    SCRIPT_DOC -> {
                        require(scriptRoom != null && j.currentRoom() == scriptRoom) { "스크립트 선택이 중단되었습니다. 현재 분야에서 다시 선택하세요." }
                        val source = ScriptFile.decode(contentResolver.openInputStream(u)!!.use { it.readLimited(ScriptTools.MAX_SOURCE_BYTES, "스크립트 파일은 8192바이트까지 가능합니다.") })
                        confirmTool("선택한 스크립트 실행", "이 파일은 제한 언어로만 실행됩니다. 아래 원문을 확인하세요. 파일·인터넷·운영체제 접근은 하지 않습니다.\n\n$source") {
                            Home.io.execute {
                                if (j.currentRoom() != scriptRoom) toast("분야가 바뀌었습니다. 다시 선택하세요.")
                                else j.runTool("/스크립트파일", { ScriptTools.run(source) }, expectedRoom = scriptRoom)
                            }
                        }
                    }
                    MODEL -> { val (n, s) = info(u); j.importModel(n, s, filesDir.usableSpace) { contentResolver.openInputStream(u) ?: error("파일을 열지 못했습니다.") } }
                    DOC, CHAT_DOC -> { val (n, _) = info(u); val id = j.addDoc(n, read(u, n), selectedRoom); if (id != null && code == CHAT_DOC) runOnUiThread { show(JSONObject().put("type", "attach").put("id", id).put("name", n)) } }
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
        const val MODEL = 1; const val DOC = 2; const val CHAT_DOC = 3; const val SAVE = 4; const val LOAD = 5; const val MIC = 6; const val NOTIFY = 7; const val SCRIPT_DOC = 8; const val EXPORT_DOC = 9; const val JS_DOC = 10
        val LINKS = mapOf("e4b" to "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm?download=true", "e2b" to (CheomdanAi.BRAIN_URL + "?download=true"))
    }
}
