package dev.s24monitor

import kotlin.math.abs

enum class ThemeKind { ONE_UI, IOS }

data class Metrics(
    val fps: Float? = null,
    val fpsLow: Float? = null,
    val fgPkg: String? = null,
    val cpuTemp: Float? = null,
    val cpuMhz: List<Int> = emptyList(),
    val gpuTemp: Float? = null,
    val gpuMhz: Int? = null,
    val skinTemp: Float? = null,
    val batTemp: Float? = null,
    val level: Int? = null,
    val charging: Boolean = false,
    val plug: String = "",
    val battV: Float? = null,
    val battA: Float? = null,
    val battW: Float? = null,
    val chgV: Float? = null,
    val chgA: Float? = null,
    val thermalStatus: Int? = null,
)

class SfLayer(val name: String, val total: Int, val avg: Float, val hist: Map<Int, Int>)

/** 폰에서 실행하는 셸 명령 모음 (점검 스크립트와 같은 소스) */
object Cmd {
    const val ENABLE =
        "dumpsys SurfaceFlinger --timestats -enable; dumpsys SurfaceFlinger --timestats -clear"

    fun poll(slow: Boolean): String {
        val sb = StringBuilder()
        // SF 덤프를 맨 앞에 둬야 폴링 간격 = 프레임 집계 구간이 됩니다
        sb.append("echo @@SF; dumpsys SurfaceFlinger --timestats -dump; dumpsys SurfaceFlinger --timestats -clear >/dev/null 2>&1; ")
        sb.append("echo @@CPU; grep . /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq 2>/dev/null; ")
        sb.append("echo @@GPU; echo gpuclk=\$(cat /sys/kernel/gpu/gpu_clock 2>/dev/null); echo gputmu=\$(cat /sys/kernel/gpu/gpu_tmu 2>/dev/null); ")
        sb.append("echo @@BATT; dumpsys battery; ")
        if (slow) {
            sb.append("echo @@THERMAL; dumpsys thermalservice | sed -n '/^Thermal Status/p;/Current temperatures from HAL/,/Current cooling devices/p'; ")
            sb.append("echo @@TOP; dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'; ")
        }
        sb.append("echo @@END")
        return sb.toString()
    }

    fun optimize(pkg: String) = listOf(
        "cmd game mode performance $pkg",
        "cmd game list-modes $pkg",
        "am kill-all",
    )

    fun fpsCap(pkg: String, fps: Int?) = listOf(
        "cmd game set --mode 2 --fps ${fps ?: "disable"} $pkg",
        "cmd game list-configs $pkg",
    )

    fun reset(pkg: String) = listOf(
        "cmd game reset $pkg",
        "cmd game list-modes $pkg",
    )
}

object Parsers {
    fun sections(raw: String): Map<String, String> {
        val map = HashMap<String, String>()
        var cur: String? = null
        val sb = StringBuilder()
        for (line in raw.replace("\r", "").lineSequence()) {
            if (line.startsWith("@@")) {
                cur?.let { map[it] = sb.toString() }
                cur = line.substring(2).trim()
                sb.clear()
            } else if (cur != null) {
                sb.append(line).append('\n')
            }
        }
        cur?.let { map[it] = sb.toString() }
        return map
    }

    fun battery(t: String): Metrics {
        fun num(k: String): Long? =
            Regex("^\\s*" + k + ":\\s*(-?\\d+)", RegexOption.MULTILINE)
                .find(t)?.groupValues?.get(1)?.toLongOrNull()
        fun flag(k: String) = Regex("$k powered:\\s*true").containsMatchIn(t)

        val volt = num("voltage")?.let { it / 1000f }
        // 삼성은 mA, 일부 기기는 µA로 출력 → 크기로 판별
        val mA = num("current now")?.let { if (abs(it) > 20000) it / 1000f else it.toFloat() }
        val amp = mA?.let { it / 1000f }
        val watt = if (volt != null && amp != null) volt * amp else null
        val status = num("status")
        val plug = when {
            flag("AC") -> "AC 충전기"
            flag("Wireless") -> "무선"
            flag("USB") -> "USB"
            else -> "연결 안 됨"
        }
        return Metrics(
            batTemp = num("temperature")?.let { it / 10f },
            level = num("level")?.toInt(),
            charging = status == 2L,
            plug = plug,
            battV = volt,
            battA = amp,
            battW = watt,
            chgV = num("Max charging voltage")?.takeIf { it > 0 }?.let { it / 1_000_000f },
            chgA = num("Max charging current")?.takeIf { it > 0 }?.let { it / 1_000_000f },
        )
    }

    fun cpu(t: String): List<Int> =
        Regex("cpu(\\d+)/cpufreq/scaling_cur_freq:(\\d+)").findAll(t)
            .map { it.groupValues[1].toInt() to it.groupValues[2].toInt() / 1000 }
            .sortedBy { it.first }
            .map { it.second }
            .toList()

    fun gpu(t: String): Pair<Int?, Float?> {
        val clk = Regex("gpuclk=(\\d+)").find(t)?.groupValues?.get(1)?.toLongOrNull()
            ?.let { if (it > 10000) (it / 1000).toInt() else it.toInt() }
        val tmp = Regex("gputmu=([\\d.]+)").find(t)?.groupValues?.get(1)?.toFloatOrNull()
        return clk to tmp
    }

    fun thermal(t: String): Metrics {
        val temps = Regex("mValue=(-?[\\d.]+),\\s*mType=\\d+,\\s*mName=(\\w+)").findAll(t)
            .associate { it.groupValues[2] to (it.groupValues[1].toFloatOrNull() ?: 0f) }
        val st = Regex("Thermal Status:\\s*(\\d+)").find(t)?.groupValues?.get(1)?.toIntOrNull()
        return Metrics(cpuTemp = temps["AP"], skinTemp = temps["SKIN"], thermalStatus = st)
    }

    fun top(t: String): String? = Regex("u\\d+ ([\\w.]+)/").find(t)?.groupValues?.get(1)

    private fun parseHist(line: String?): Map<Int, Int> =
        if (line == null) emptyMap()
        else Regex("(\\d+)ms=(\\d+)").findAll(line)
            .associate { it.groupValues[1].toInt() to it.groupValues[2].toInt() }

    fun layers(text: String): List<SfLayer> {
        val lines = text.lines()
        val out = ArrayList<SfLayer>()
        var i = 0
        while (i < lines.size) {
            val l = lines[i].trim()
            if (l.startsWith("layerName = ")) {
                val name = l.removePrefix("layerName = ")
                var total = -1
                var avg = 0f
                var h: Map<Int, Int> = emptyMap()
                var j = i + 1
                while (j < lines.size && !lines[j].trim().startsWith("layerName = ")) {
                    val x = lines[j].trim()
                    if (x.startsWith("totalFrames = ") && total < 0) {
                        total = x.removePrefix("totalFrames = ").trim().toIntOrNull() ?: 0
                    } else if (x.startsWith("averageFPS = ")) {
                        avg = x.removePrefix("averageFPS = ").trim().toFloatOrNull() ?: 0f
                    } else if (x.startsWith("present2present histogram")) {
                        h = parseHist(lines.getOrNull(j + 1))
                    }
                    j++
                }
                out.add(SfLayer(name, maxOf(total, 0), avg, h))
                i = j
            } else {
                i++
            }
        }
        return out
    }

    fun pickLayer(layers: List<SfLayer>, fg: String?): SfLayer? {
        val pool = if (fg != null) layers.filter { it.name.contains(fg) }.ifEmpty { layers } else layers
        return pool.maxByOrNull { it.total }
    }

    fun onePercentLow(hists: List<Map<Int, Int>>): Float? {
        val agg = HashMap<Int, Int>()
        hists.forEach { m -> m.forEach { (k, v) -> agg[k] = (agg[k] ?: 0) + v } }
        val n = agg.values.sum()
        if (n < 30) return null
        val need = maxOf(1, (n * 0.01).toInt())
        var acc = 0
        for (ms in agg.keys.sortedDescending()) {
            acc += agg[ms] ?: 0
            if (acc >= need) return if (ms > 0) 1000f / ms else null
        }
        return null
    }
}
