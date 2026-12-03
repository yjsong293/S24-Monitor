package dev.s24monitor

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class Conn { IDLE, CONNECTED }

data class Ui(
    val theme: ThemeKind = ThemeKind.ONE_UI,
    val conn: Conn = Conn.IDLE,
    val demo: Boolean = false,
    val busy: Boolean = false,
    val message: String = "",
    val metrics: Metrics = Metrics(),
    val fpsHistory: List<Float> = emptyList(),
    val pairHost: String = "",
    val pairPort: String = "",
    val pairCode: String = "",
    val connHost: String = "",
    val connPort: String = "",
    val pkg: String = "com.pubg.krmobile",
    val autoOpt: Boolean = false,
    val log: List<String> = emptyList(),
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _ui = MutableStateFlow(
        Ui(
            theme = if (prefs.getString("theme", "oneui") == "ios") ThemeKind.IOS else ThemeKind.ONE_UI,
            connHost = prefs.getString("host", "") ?: "",
            connPort = prefs.getString("cport", "") ?: "",
        )
    )
    val ui: StateFlow<Ui> = _ui

    private var client: AdbShellClient? = null
    private var link: PhoneLink? = null
    private var pollJob: Job? = null
    private val nsd = Nsd(app)

    fun edit(f: (Ui) -> Ui) { _ui.update(f) }

    fun setTheme(k: ThemeKind) {
        prefs.edit().putString("theme", if (k == ThemeKind.IOS) "ios" else "oneui").apply()
        _ui.update { it.copy(theme = k) }
    }

    fun startDiscovery() {
        nsd.start(
            onPair = { h, p -> _ui.update { it.copy(pairHost = h, pairPort = p.toString()) } },
            onConnect = { h, p -> _ui.update { it.copy(connHost = h, connPort = p.toString()) } },
        )
    }

    fun stopDiscovery() { nsd.stop() }

    private fun msg(s: String) { _ui.update { it.copy(message = s) } }

    private fun adb(): AdbShellClient =
        client ?: AdbShellClient(getApplication<Application>()).also { client = it }

    private fun runBusy(label: String, block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            _ui.update { it.copy(busy = true, message = label) }
            try {
                block()
            } catch (e: Throwable) {
                msg("오류: ${e.message ?: e.javaClass.simpleName}")
            }
            _ui.update { it.copy(busy = false) }
        }
    }

    fun pair() {
        val s = _ui.value
        val port = s.pairPort.trim().toIntOrNull()
        if (s.pairHost.isBlank() || port == null || s.pairCode.trim().length != 6) {
            msg("IP, 포트, 6자리 코드를 확인하세요.")
            return
        }
        runBusy("페어링 중…") {
            val ok = adb().pair(s.pairHost.trim(), port, s.pairCode.trim())
            msg(if (ok) "페어링 성공. 아래에서 연결하세요." else "페어링 실패. 코드와 포트를 확인하세요.")
        }
    }

    fun connect() {
        val s = _ui.value
        val port = s.connPort.trim().toIntOrNull()
        if (s.connHost.isBlank() || port == null) {
            msg("IP와 연결 포트를 확인하세요. (무선 디버깅 화면의 IP 주소 및 포트)")
            return
        }
        runBusy("연결 중…") {
            val c = adb()
            if (!c.connect(s.connHost.trim(), port)) {
                msg("연결 실패. 무선 디버깅이 켜져 있고 페어링됐는지 확인하세요.")
                return@runBusy
            }
            prefs.edit().putString("host", s.connHost.trim()).putString("cport", s.connPort.trim()).apply()
            val l = AdbLink(c)
            l.prepare()
            startLink(l, false)
        }
    }

    fun demo() { startLink(DemoLink(), true) }

    fun disconnect() {
        pollJob?.cancel()
        try { link?.close() } catch (_: Throwable) {}
        link = null
        _ui.update { it.copy(conn = Conn.IDLE, demo = false, metrics = Metrics(), fpsHistory = emptyList()) }
    }

    private fun startLink(l: PhoneLink, demo: Boolean) {
        pollJob?.cancel()
        link = l
        _ui.update { it.copy(conn = Conn.CONNECTED, demo = demo, metrics = Metrics(), fpsHistory = emptyList(), message = "") }
        pollJob = viewModelScope.launch(Dispatchers.IO) {
            var n = 0
            var fails = 0
            var lastFg: String? = null
            while (isActive) {
                val t0 = SystemClock.elapsedRealtime()
                try {
                    val m = l.poll(n % 3 == 0)
                    n++
                    fails = 0
                    val prev = _ui.value.metrics
                    val merged = m.copy(
                        cpuTemp = m.cpuTemp ?: prev.cpuTemp,
                        skinTemp = m.skinTemp ?: prev.skinTemp,
                        thermalStatus = m.thermalStatus ?: prev.thermalStatus,
                        fgPkg = m.fgPkg ?: prev.fgPkg,
                    )
                    _ui.update { s ->
                        s.copy(
                            metrics = merged,
                            fpsHistory = if (merged.fps != null) (s.fpsHistory + merged.fps).takeLast(90) else s.fpsHistory,
                        )
                    }
                    val s = _ui.value
                    if (s.autoOpt && merged.fgPkg == cleanPkg() && lastFg != merged.fgPkg) optimize()
                    lastFg = merged.fgPkg
                } catch (e: Throwable) {
                    fails++
                    if (fails >= 3) {
                        msg("연결이 끊겼어요. S24의 무선 디버깅 상태를 확인하고 다시 연결하세요.")
                        disconnect()
                        return@launch
                    }
                }
                delay((1000 - (SystemClock.elapsedRealtime() - t0)).coerceAtLeast(100))
            }
        }
    }

    private fun cleanPkg(): String = _ui.value.pkg.filter { it.isLetterOrDigit() || it == '.' || it == '_' }

    private fun appendLog(s: String) { _ui.update { it.copy(log = (it.log + s).takeLast(14)) } }

    private fun runCmds(title: String, cmds: List<String>) {
        val l = link ?: return
        viewModelScope.launch(Dispatchers.IO) {
            appendLog("▶ $title")
            for (c in cmds) {
                val out = try { l.exec(c).trim() } catch (e: Throwable) { "오류: ${e.message}" }
                appendLog("$ $c\n" + out.take(500).ifBlank { "(출력 없음)" })
            }
        }
    }

    fun optimize() { runCmds("최적화 실행", Cmd.optimize(cleanPkg())) }
    fun fpsCap(fps: Int?) { runCmds(if (fps == null) "FPS 제한 해제" else "FPS $fps 제한", Cmd.fpsCap(cleanPkg(), fps)) }
    fun resetGame() { runCmds("게임 설정 초기화", Cmd.reset(cleanPkg())) }
    fun clearLog() { _ui.update { it.copy(log = emptyList()) } }

    override fun onCleared() {
        nsd.stop()
        pollJob?.cancel()
        try { link?.close() } catch (_: Throwable) {}
    }
}
