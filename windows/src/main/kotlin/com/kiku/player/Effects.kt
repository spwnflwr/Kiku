package com.kiku.player

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinReg
import org.json.JSONObject
import java.awt.GraphicsEnvironment

// effects settings
data class Effects(
    // blur. expensive af, the cpu hates it
    val glassBlur: Boolean,
    // beat glow 0..1
    val beatGlow: Float,
    // stuff that moves by itself
    val moving: Boolean,
    // 60fps visualizer
    val smoothVisuals: Boolean,
    // glow lines
    val visualGlow: Boolean,
    // lyric blur
    val lyricDepth: Boolean,
    // taskbar colours on beat
    val taskbarBeat: Boolean,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("glassBlur", glassBlur)
        .put("beatGlow", beatGlow.toDouble())
        .put("moving", moving)
        .put("smoothVisuals", smoothVisuals)
        .put("visualGlow", visualGlow)
        .put("lyricDepth", lyricDepth)
        .put("taskbarBeat", taskbarBeat)

    companion object {
        fun fromJson(json: JSONObject): Effects {
            val best = EffectsPreset.Best.effects
            return Effects(
                json.optBoolean("glassBlur", best.glassBlur),
                json.optDouble("beatGlow", best.beatGlow.toDouble()).toFloat().coerceIn(0f, 1f),
                json.optBoolean("moving", best.moving),
                json.optBoolean("smoothVisuals", best.smoothVisuals),
                json.optBoolean("visualGlow", best.visualGlow),
                json.optBoolean("lyricDepth", best.lyricDepth),
                json.optBoolean("taskbarBeat", best.taskbarBeat),
            )
        }
    }
}

enum class EffectsPreset(val label: String, val detail: String, val effects: Effects) {
    Best("Best look", "Everything, with the live blur behind the glass", Effects(true, 0.65f, true, true, true, true, true)),
    Balanced("Balanced", "Everything but the blur, which costs the most", Effects(false, 0.65f, true, true, true, false, true)),
    Lightest("Lightest", "Still: no glow, blur or movement but the visualizer", Effects(false, 0f, false, false, false, false, false));

    companion object {
        fun of(effects: Effects) = entries.firstOrNull { it.effects == effects }
    }
}

// pc specs
data class Machine(val processor: String, val threads: Int, val memoryGb: Int, val graphics: List<String>, val refreshHz: Int) {
    // what this pc can handle
    fun suits(drawing: String? = null): EffectsPreset = when {
        drawing == "Software" || threads <= 2 || memoryGb < 4 -> EffectsPreset.Lightest // no gpu, cpu does everything, rip ur laptop
        threads <= 4 || memoryGb < 8 -> EffectsPreset.Balanced
        else -> EffectsPreset.Best
    }

    companion object {
        // read cpu/gpu names from windows
        fun read(): Machine {
            val processor = runCatching {
                Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, "HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "ProcessorNameString")
            }.getOrNull()?.let(::tidyName) ?: "Unknown processor"
            val memory = runCatching { WinBase.MEMORYSTATUSEX().also { Kernel32.INSTANCE.GlobalMemoryStatusEx(it) }.ullTotalPhys.toLong() }.getOrDefault(0L)
            val displays = "SYSTEM\\CurrentControlSet\\Control\\Class\\{4d36e968-e325-11ce-bfc1-08002be10318}" // display adapters class
            val graphics = runCatching {
                Advapi32Util.registryGetKeys(WinReg.HKEY_LOCAL_MACHINE, displays).filter { it.all(Char::isDigit) }.mapNotNull { key ->
                    runCatching { Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, "$displays\\$key", "DriverDesc") }.getOrNull()
                }
            }.getOrDefault(emptyList()).map(::tidyName).filter { name -> virtual.none { it in name.lowercase() } }.distinct()
            val refresh = runCatching {
                GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.maxOf { it.displayMode.refreshRate }
            }.getOrDefault(60).takeIf { it > 0 } ?: 60
            return Machine(processor, Runtime.getRuntime().availableProcessors(), ((memory + (1L shl 29)) shr 30).toInt(), graphics, refresh)
        }

        // fake gpus (spacedesk and shit), skip these
        private val virtual = listOf("basic display", "basic render", "remote", "spacedesk", "virtual", "parsec", "citrix", "indirect")

        // clean up intel's (R)(TM) bullshit
        internal fun tidyName(name: String) = name.replace("(R)", "").replace("(TM)", "").replace("(tm)", "").replace(Regex("\\s+"), " ").trim()
    }
}

// cpu meter
object Usage {
    private var lastCpu = 0L
    private var lastWall = 0L

    // cpu share since last call
    fun sample(): Float {
        val process = Kernel32.INSTANCE.GetCurrentProcess()
        val (creation, exit, kernel, user) = List(4) { WinBase.FILETIME() }
        val cpu = if (Kernel32.INSTANCE.GetProcessTimes(process, creation, exit, kernel, user)) {
            (kernel.toDWordLong().toLong() + user.toDWordLong().toLong()) * 100 // 100ns ticks, windows why
        } else 0L
        val wall = System.nanoTime()
        val share = if (lastWall == 0L) 0f else ((cpu - lastCpu).toFloat() / (wall - lastWall) / Runtime.getRuntime().availableProcessors()).coerceIn(0f, 1f)
        lastCpu = cpu
        lastWall = wall
        return share
    }
}
