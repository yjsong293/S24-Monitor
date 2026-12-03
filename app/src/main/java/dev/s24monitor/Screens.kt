package dev.s24monitor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

private fun f0(v: Float?) = v?.let { String.format(Locale.US, "%.0f", it) } ?: "-"
private fun tmp(v: Float?) = v?.let { String.format(Locale.US, "%.1f°C", it) } ?: "-"
private fun ghz(mhz: Int?) = mhz?.let { String.format(Locale.US, "%.2f GHz", it / 1000f) } ?: "-"

@Composable
fun App(vm: MainViewModel) {
    val s by vm.ui.collectAsStateWithLifecycle()
    val style = buildStyle(s.theme, isSystemInDarkTheme())
    CompositionLocalProvider(LocalStyle provides style) {
        AppBackground {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                TopBar(s, vm)
                if (s.conn == Conn.CONNECTED) Dashboard(s, vm) else ConnectScreen(s, vm)
            }
        }
    }
}

@Composable
fun TopBar(s: Ui, vm: MainViewModel) {
    var open by remember { mutableStateOf(false) }
    val p = LocalStyle.current.p
    val status = when {
        s.conn != Conn.CONNECTED -> "연결 필요"
        s.demo -> "데모 모드"
        else -> "S24 연결됨"
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            T("S24 모니터", 26.sp, FontWeight.Bold)
            T(status, 13.sp, color = p.sub)
        }
        if (s.conn == Conn.CONNECTED) {
            AppButton("연결 해제", { vm.disconnect() }, kind = BtnKind.SECONDARY)
        }
        Box {
            AppButton("🎨 테마", { open = true }, kind = BtnKind.SECONDARY)
            if (open) {
                ThemePopup(s.theme, onPick = { vm.setTheme(it); open = false }, onDismiss = { open = false })
            }
        }
    }
}

@Composable
fun ThemePopup(current: ThemeKind, onPick: (ThemeKind) -> Unit, onDismiss: () -> Unit) {
    val dy = with(LocalDensity.current) { 58.dp.roundToPx() }
    Popup(
        alignment = Alignment.TopEnd,
        offset = IntOffset(0, dy),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        AppCard(Modifier.width(340.dp), "테마 설정") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ThemeOption("One UI", ThemeKind.ONE_UI, current == ThemeKind.ONE_UI, { onPick(ThemeKind.ONE_UI) }, Modifier.weight(1f))
                ThemeOption("iOS 26", ThemeKind.IOS, current == ThemeKind.IOS, { onPick(ThemeKind.IOS) }, Modifier.weight(1f))
            }
            AppButton("닫기", onDismiss, Modifier.fillMaxWidth(), BtnKind.SECONDARY)
        }
    }
}

@Composable
fun ThemeOption(label: String, kind: ThemeKind, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val cur = LocalStyle.current
    val prev = buildStyle(kind, isSystemInDarkTheme())
    val ring = if (selected) cur.p.accent else Color.Transparent
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.clip(shape).border(2.dp, ring, shape).clickable(onClick = onClick).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val bg: Brush = prev.p.bgBrush ?: SolidColor(prev.p.bg)
        Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(14.dp)).background(bg).padding(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                var card = Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(12.dp)).background(prev.p.card)
                val b = prev.p.border
                if (b != null) card = card.border(1.dp, b, RoundedCornerShape(12.dp))
                Box(card)
                Box(Modifier.fillMaxWidth(0.6f).height(20.dp).clip(RoundedCornerShape(50)).background(prev.p.accent))
            }
        }
        T(label, 15.sp, FontWeight.SemiBold)
        T(if (selected) "✓ 선택됨" else " ", 12.sp, color = cur.p.accent)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectScreen(s: Ui, vm: MainViewModel) {
    DisposableEffect(Unit) {
        vm.startDiscovery()
        onDispose { vm.stopDiscovery() }
    }
    val p = LocalStyle.current.p
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AppCard(Modifier.fillMaxWidth(), "1. 페어링 (처음 한 번만)") {
                T(
                    "S24: 설정 → 개발자 옵션 → 무선 디버깅 → ‘페어링 코드로 기기 페어링’을 열어 두세요. 같은 Wi‑Fi면 IP와 포트가 자동으로 채워집니다.",
                    13.sp, color = p.sub,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppField("S24 IP", s.pairHost, { v -> vm.edit { u -> u.copy(pairHost = v) } }, Modifier.weight(2f), KeyboardType.Uri)
                    AppField("페어링 포트", s.pairPort, { v -> vm.edit { u -> u.copy(pairPort = v) } }, Modifier.weight(1f), KeyboardType.Number)
                }
                AppField("페어링 코드 (6자리)", s.pairCode, { v -> vm.edit { u -> u.copy(pairCode = v) } }, Modifier.fillMaxWidth(), KeyboardType.Number)
                AppButton("페어링", { vm.pair() }, enabled = !s.busy)
            }
            AppCard(Modifier.fillMaxWidth(), "2. 연결") {
                T(
                    "무선 디버깅 첫 화면에 보이는 ‘IP 주소 및 포트’를 입력하세요. 페어링 포트와는 다른 번호입니다.",
                    13.sp, color = p.sub,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppField("S24 IP", s.connHost, { v -> vm.edit { u -> u.copy(connHost = v) } }, Modifier.weight(2f), KeyboardType.Uri)
                    AppField("연결 포트", s.connPort, { v -> vm.edit { u -> u.copy(connPort = v) } }, Modifier.weight(1f), KeyboardType.Number)
                }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppButton("연결", { vm.connect() }, enabled = !s.busy)
                    AppButton("데모 모드로 보기", { vm.demo() }, kind = BtnKind.SECONDARY)
                }
            }
            if (s.message.isNotBlank()) {
                AppCard(Modifier.fillMaxWidth()) { T(s.message, 14.sp, color = p.accent) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Dashboard(s: Ui, vm: MainViewModel) {
    val m = s.metrics
    val p = LocalStyle.current.p
    LazyVerticalGrid(
        columns = GridCells.Adaptive(340.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            AppCard(Modifier.fillMaxWidth(), "화면 프레임") {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.width(150.dp)) {
                        T(f0(m.fps), 60.sp, FontWeight.Bold)
                        T("FPS", 13.sp, color = p.sub)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Spark(s.fpsHistory, p.accent, Modifier.fillMaxWidth().height(90.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Stat("1% low", f0(m.fpsLow))
                        }
                        T("실행 중: ${m.fgPkg ?: "-"}", 13.sp, color = p.sub)
                    }
                }
            }
        }
        item {
            AppCard(Modifier.fillMaxWidth(), "CPU") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Stat("온도", tmp(m.cpuTemp), color = tempColor(m.cpuTemp, 55f, 70f))
                    Stat("최고 코어 클럭", ghz(m.cpuMhz.maxOrNull()))
                }
                Row(
                    Modifier.fillMaxWidth().height(64.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    m.cpuMhz.forEach { f ->
                        Box(
                            Modifier.weight(1f).fillMaxHeight((f / 3300f).coerceIn(0.05f, 1f))
                                .clip(RoundedCornerShape(6.dp)).background(p.accent)
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.cpuMhz.indices.forEach { i ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { T("$i", 11.sp, color = p.sub) }
                    }
                }
            }
        }
        item {
            AppCard(Modifier.fillMaxWidth(), "GPU") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Stat("온도", tmp(m.gpuTemp), color = tempColor(m.gpuTemp, 55f, 70f))
                    Stat("클럭", m.gpuMhz?.let { "$it MHz" } ?: "-")
                }
                Meter((m.gpuMhz ?: 0) / 1000f, p.accent)
            }
        }
        item {
            AppCard(Modifier.fillMaxWidth(), "배터리 · 충전") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Stat("잔량", m.level?.let { "$it%" } ?: "-")
                    Stat("배터리 온도", tmp(m.batTemp), color = tempColor(m.batTemp, 38f, 42f))
                    Stat("본체 표면", tmp(m.skinTemp), color = tempColor(m.skinTemp, 40f, 45f))
                }
                val plugged = m.plug.isNotEmpty() && m.plug != "연결 안 됨"
                val state = when {
                    !plugged -> "방전 중"
                    (m.battA ?: 0f) < 0f -> "${m.plug} 연결 · 충전 중이지만 실제로는 방전 중"
                    else -> "${m.plug} 충전 중"
                }
                T(state, 15.sp, FontWeight.SemiBold, if (plugged && (m.battA ?: 0f) < 0f) p.warn else p.text)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Stat("전압", m.battV?.let { String.format(Locale.US, "%.2f V", it) } ?: "-")
                    Stat("전류", m.battA?.let { String.format(Locale.US, "%.2f A", it) } ?: "-")
                    Stat("전력", m.battW?.let { String.format(Locale.US, "%.1f W", it) } ?: "-")
                }
                if (m.chgV != null || m.chgA != null) {
                    T(
                        "충전기 협상값: ${m.chgV?.let { String.format(Locale.US, "%.1f V", it) } ?: "-"} · ${m.chgA?.let { String.format(Locale.US, "%.2f A", it) } ?: "-"}",
                        13.sp, color = p.sub,
                    )
                } else {
                    T("표시된 V·A·W는 배터리 기준입니다. 충전기 입력값은 이 폰이 제공하지 않아요.", 12.sp, color = p.sub)
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            AppCard(Modifier.fillMaxWidth(), "게임 최적화") {
                AppField("게임 패키지", s.pkg, { v -> vm.edit { u -> u.copy(pkg = v) } }, Modifier.fillMaxWidth())
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppButton("최적화 실행", { vm.optimize() })
                    AppButton("FPS 60 제한", { vm.fpsCap(60) }, kind = BtnKind.SECONDARY)
                    AppButton("FPS 90 제한", { vm.fpsCap(90) }, kind = BtnKind.SECONDARY)
                    AppButton("FPS 제한 해제", { vm.fpsCap(null) }, kind = BtnKind.SECONDARY)
                    AppButton("게임 설정 초기화", { vm.resetGame() }, kind = BtnKind.DANGER)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        T("게임 실행 감지 시 자동 최적화", 15.sp, FontWeight.SemiBold)
                        T("위 패키지가 화면에 뜨면 한 번 실행합니다", 12.sp, color = p.sub)
                    }
                    Switch(
                        checked = s.autoOpt,
                        onCheckedChange = { v -> vm.edit { u -> u.copy(autoOpt = v) } },
                        colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = p.onAccent),
                    )
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            AppCard(Modifier.fillMaxWidth(), "실행 결과") {
                Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    T(
                        if (s.log.isEmpty()) "아직 실행한 명령이 없어요." else s.log.joinToString("\n\n"),
                        12.sp, color = p.sub, mono = true,
                    )
                }
                if (s.log.isNotEmpty()) AppButton("지우기", { vm.clearLog() }, kind = BtnKind.SECONDARY)
            }
        }
    }
}
