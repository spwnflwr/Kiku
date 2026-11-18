package com.kiku.player

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinReg
import org.json.JSONObject
import java.awt.GraphicsEnvironment

/**
 * How much Kiku moves, glows and blurs, effect by effect, as Settings has it. [EffectsPreset] names three sets of them; anything
 * else is the person's own mix.
 */
data class Effects(
    /** A live blur behind the glass panels: the costliest effect, as what's under the glass is blurred again every time the window draws. */
    val glassBlur: Boolean,
    /** How strongly the glow behind the pages, the cover and the player bar pulse with the beat, 0 to 1, 0 being off. */
    val beatGlow: Float,
    /** Things moving on their own: the full player's turning background, and pulses while things load. */
    val moving: Boolean,
    /** The visualizer at 60 frames a second rather than 30. */
    val smoothVisuals: Boolean,
    /** The visualizer's lines glowing, in full detail. */
    val visualGlow: Boolean,
    /** The lines of lyrics around the current one softly out of focus. */
    val lyricDepth: Boolean,
    /** The taskbar player's colours moving with the beat. */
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

/** This PC, as far as Kiku's effects go. */
data class Machine(val processor: String, val threads: Int, val memoryGb: Int, val graphics: List<String>, val refreshHz: Int) {
    /** What it runs smoothly: everything, everything but the blur, or the least. [drawing] is how Kiku's window is drawn, if known. */
    fun suits(drawing: String? = null): EffectsPreset = when {
        drawing == "Software" || threads <= 2 || memoryGb < 4 -> EffectsPreset.Lightest // drawn without the graphics card, every effect is the processor's work
        threads <= 4 || memoryGb < 8 -> EffectsPreset.Balanced
        else -> EffectsPreset.Best
    }

    companion object {
        /** Read from Windows: the processor's name from the registry, the graphics cards' from their drivers' entries. */
        fun read(): Machine {
            val processor = runCatching {
                Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, "HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "ProcessorNameString")
            }.getOrNull()?.let(::tidyName) ?: "Unknown processor"
            val memory = runCatching { WinBase.MEMORYSTATUSEX().also { Kernel32.INSTANCE.GlobalMemoryStatusEx(it) }.ullTotalPhys.toLong() }.getOrDefault(0L)
            val displays = "SYSTEM\\CurrentControlSet\\Control\\Class\\{4d36e968-e325-11ce-bfc1-08002be10318}" // Windows' class of display adapters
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

        /** Display drivers that aren't a graphics card: Windows' stand-in, remote desktops, and screens borrowed from other devices. */
        private val virtual = listOf("basic display", "basic render", "remote", "spacedesk", "virtual", "parsec", "citrix", "indirect")

        /** "12th Gen Intel(R) Core(TM) i5-12500H" reads as "12th Gen Intel Core i5-12500H". */
        internal fun tidyName(name: String) = name.replace("(R)", "").replace("(TM)", "").replace("(tm)", "").replace(Regex("\\s+"), " ").trim()
    }
}

/** How much of this PC's processor Kiku is using right now. */
object Usage {
    private var lastCpu = 0L
    private var lastWall = 0L

    /** Kiku's share of the processor since the last call, 0 to 1, of every core together, as Task Manager counts it. */
    fun sample(): Float {
        val process = Kernel32.INSTANCE.GetCurrentProcess()
        val (creation, exit, kernel, user) = List(4) { WinBase.FILETIME() }
        val cpu = if (Kernel32.INSTANCE.GetProcessTimes(process, creation, exit, kernel, user)) {
            (kernel.toDWordLong().toLong() + user.toDWordLong().toLong()) * 100 // FILETIMEs count tenths of a microsecond
        } else 0L
        val wall = System.nanoTime()
        val share = if (lastWall == 0L) 0f else ((cpu - lastCpu).toFloat() / (wall - lastWall) / Runtime.getRuntime().availableProcessors()).coerceIn(0f, 1f)
        lastCpu = cpu
        lastWall = wall
        return share
    }
}
