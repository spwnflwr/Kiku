package com.kiku.player

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.COM.Unknown
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.Shell32Util
import com.sun.jna.platform.win32.WTypes
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.coroutines.resume

// folder picker on its own thread, COM is a bitch
suspend fun pickFolder(title: String, start: File?, owner: Long?): File? = suspendCancellableCoroutine { result ->
    thread(name = "Kiku folder picker", isDaemon = true) {
        result.resume(runCatching { inComApartment { FileOpenDialog.use { it.pickFolder(title, start, owner) } } }.getOrNull())
    }
}

// file picker: the modern windows one, not java's xp-era relic. opens in [start], else where this kind was last picked from
suspend fun pickFile(title: String, kind: PickKind, start: File? = null): File? = suspendCancellableCoroutine { result ->
    thread(name = "Kiku file picker", isDaemon = true) {
        result.resume(runCatching { inComApartment { FileOpenDialog.use { it.pickFile(title, kind, start, AppUi.windowHandle) } } }.getOrNull())
    }
}

// what a file picker shows, where it starts the first time, and windows' memory slot for its last folder
enum class PickKind(val home: Guid.GUID, client: String, val types: List<Pair<String, String>>) {
    Video(KnownFolders.FOLDERID_Videos, "{2044CAC4-E648-42A5-911F-A933026CDDED}", listOf("Videos" to "*.mp4;*.m4v;*.mov;*.mkv;*.webm;*.avi;*.wmv;*.mpg;*.mpeg", "All files" to "*.*")),
    Picture(KnownFolders.FOLDERID_Pictures, "{70E42716-358F-4C08-B5AE-489E6BDB227B}", listOf("Pictures" to "*.jpg;*.jpeg;*.png;*.gif;*.bmp", "All files" to "*.*"));

    val client: Guid.GUID = Guid.GUID.fromString(client)
    // the dialog reads these, keep them alive for good or it reads freed memory
    private val texts = types.flatMap { listOf(it.first, it.second) }.map { Memory((it.length + 1) * 2L).apply { setWideString(0, it) } }
    // COMDLG_FILTERSPEC[]: {name, pattern} pointer pairs
    val specs = Memory(texts.size.toLong() * Native.POINTER_SIZE).apply { texts.forEachIndexed { i, text -> setPointer(i.toLong() * Native.POINTER_SIZE, text) } }
}

internal fun <T> inComApartment(block: () -> T): T {
    Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_APARTMENTTHREADED)
    try {
        return block()
    } finally {
        Ole32.INSTANCE.CoUninitialize()
    }
}

private fun ok(result: Int) {
    if (result < 0) throw IOException("Windows' file dialog failed: 0x%08X".format(result))
}

// com helper bc jna cant name shit
internal open class ComObject(p: Pointer) : Unknown(p) {
    fun call(slot: Int, vararg args: Any?): Int = _invokeNativeInt(slot, arrayOf(pointer, *args))
}

// IShellItem
private class ShellItem(p: Pointer) : ComObject(p) {
    val path: String
        get() {
            val name = PointerByReference()
            ok(call(GET_DISPLAY_NAME, SIGDN_FILESYSPATH, name))
            return name.value.getWideString(0).also { Ole32.INSTANCE.CoTaskMemFree(name.value) }
        }

    companion object {
        private const val GET_DISPLAY_NAME = 5
        private const val SIGDN_FILESYSPATH = 0x80058000.toInt()
        private val IID = Guid.IID("{43826d1e-e718-42ee-bc55-a1e261c37bfe}")

        fun <T> of(file: File, block: (ShellItem) -> T): T {
            val ref = PointerByReference()
            ok(Shell.INSTANCE.SHCreateItemFromParsingName(WString(file.absolutePath), null, IID, ref))
            val item = ShellItem(ref.value)
            try {
                return block(item)
            } finally {
                item.Release()
            }
        }
    }
}

// IFileOpenDialog slots
internal class FileOpenDialog private constructor(p: Pointer) : ComObject(p) {
    var options: Int
        get() = IntByReference().also { ok(call(GET_OPTIONS, it)) }.value
        set(value) = ok(call(SET_OPTIONS, value))

    var folder: File?
        get() {
            val ref = PointerByReference()
            if (call(GET_FOLDER, ref) < 0 || ref.value == null) return null
            val item = ShellItem(ref.value)
            try {
                return File(item.path)
            } finally {
                item.Release()
            }
        }
        set(value) {
            if (value != null) ShellItem.of(value) { ok(call(SET_FOLDER, it.pointer)) }
        }

    fun pickFolder(title: String, start: File?, owner: Long?): File? {
        options = options or FOS_PICKFOLDERS or FOS_FORCEFILESYSTEM or FOS_PATHMUSTEXIST
        ok(call(SET_TITLE, WString(title)))
        if (start?.isDirectory == true) runCatching { folder = start }
        if (call(SHOW, owner?.let(::Pointer)) < 0) return null // cancelled
        return result()
    }

    // types, memory slot, start. apart from show so a test can check it w/o a window
    fun setUpFile(title: String, kind: PickKind, start: File?) {
        ok(call(SET_CLIENT_GUID, kind.client)) // windows remembers this kind's last folder by it
        options = options or FOS_FORCEFILESYSTEM or FOS_PATHMUSTEXIST or FOS_FILEMUSTEXIST
        ok(call(SET_TITLE, WString(title)))
        ok(call(SET_FILE_TYPES, kind.types.size, kind.specs))
        runCatching { ShellItem.of(File(Shell32Util.getKnownFolderPath(kind.home))) { ok(call(SET_DEFAULT_FOLDER, it.pointer)) } } // only when theres no last folder yet
        if (start?.isDirectory == true) runCatching { folder = start }
    }

    fun pickFile(title: String, kind: PickKind, start: File?, owner: Long?): File? {
        setUpFile(title, kind, start)
        if (call(SHOW, owner?.let(::Pointer)) < 0) return null // cancelled
        return result()
    }

    private fun result(): File {
        val ref = PointerByReference()
        ok(call(GET_RESULT, ref))
        val item = ShellItem(ref.value)
        try {
            return File(item.path)
        } finally {
            item.Release()
        }
    }

    companion object {
        private const val SHOW = 3
        private const val SET_FILE_TYPES = 4
        private const val SET_OPTIONS = 9
        private const val GET_OPTIONS = 10
        private const val SET_DEFAULT_FOLDER = 11
        private const val SET_FOLDER = 12
        private const val GET_FOLDER = 13
        private const val SET_TITLE = 17
        private const val GET_RESULT = 20
        private const val SET_CLIENT_GUID = 24
        const val FOS_PICKFOLDERS = 0x20
        const val FOS_FORCEFILESYSTEM = 0x40
        const val FOS_PATHMUSTEXIST = 0x800
        const val FOS_FILEMUSTEXIST = 0x1000
        private val CLSID = Guid.CLSID("{DC1C5A9C-E88A-4dde-A5A1-60F82A20AEF7}")
        private val IID = Guid.IID("{d57c7288-d4ad-4768-be02-9d969532d960}")

        // dialog wrapper, needs com, release it or leak
        fun <T> use(block: (FileOpenDialog) -> T): T {
            val ref = PointerByReference()
            ok(Ole32.INSTANCE.CoCreateInstance(CLSID, null, WTypes.CLSCTX_INPROC_SERVER, IID, ref).toInt())
            val dialog = FileOpenDialog(ref.value)
            try {
                return block(dialog)
            } finally {
                dialog.Release()
            }
        }
    }
}

private inline fun <T> ComObject.use(block: (ComObject) -> T): T = try {
    block(this)
} finally {
    Release()
}

// bluetooth speaker? (BTHENUM/BTHLE) intel hides it in prop 39 wtf
internal fun speakerIsBluetooth(): Boolean = runCatching {
    inComApartment {
        val ref = PointerByReference()
        ok(Ole32.INSTANCE.CoCreateInstance(DEVICE_ENUMERATOR, null, WTypes.CLSCTX_INPROC_SERVER, DEVICE_ENUMERATOR_IID, ref).toInt())
        ComObject(ref.value).use { devices ->
            val device = PointerByReference()
            ok(devices.call(GET_DEFAULT_AUDIO_ENDPOINT, 0, 0, device)) // default speaker
            ComObject(device.value).use { it.isBluetooth() }
        }
    }
}.getOrDefault(false)

// device bluetooth check
internal fun ComObject.isBluetooth(): Boolean {
    val store = PointerByReference()
    ok(call(OPEN_PROPERTY_STORE, 0, store)) // read only
    return ComObject(store.value).use { properties ->
        BUS_PROPERTIES.any { key -> properties.text(key)?.let { "BTHENUM" in it || "BTHLE" in it } == true }
    }
}

// string prop
private fun ComObject.text(key: Memory): String? {
    val value = Memory(24).apply { clear() }
    if (call(GET_VALUE, key, value) < 0 || value.getShort(0).toInt() != VT_LPWSTR) return null
    val text = value.getPointer(8) ?: return null
    return text.getWideString(0).also { Ole32.INSTANCE.CoTaskMemFree(text) }
}

// PROPERTYKEY
private fun propertyKey(guid: String, id: Int) = Memory(20).apply {
    val g = Guid.GUID.fromString(guid).apply { write() }
    write(0, g.pointer.getByteArray(0, 16), 0, 16)
    setInt(16, id)
}

private val DEVICE_ENUMERATOR = Guid.CLSID("{BCDE0395-E52F-467C-8E3D-C4579291692E}")
private val DEVICE_ENUMERATOR_IID = Guid.IID("{A95664D2-9614-4F35-A746-DE8DB63617E6}")
private const val GET_DEFAULT_AUDIO_ENDPOINT = 4 // IMMDeviceEnumerator
private const val OPEN_PROPERTY_STORE = 4 // IMMDevice
private const val GET_VALUE = 5 // IPropertyStore
private const val VT_LPWSTR = 31
// keys seen on this pc
private val BUS_PROPERTIES = listOf(
    propertyKey("{a45c254e-df1c-4efd-8020-67d146a850e0}", 24),
    propertyKey("{b3f8fa53-0004-438e-9003-51a46e139bfc}", 2),
    propertyKey("{b3f8fa53-0004-438e-9003-51a46e139bfc}", 39),
)

internal interface Shell : StdCallLibrary {
    @Suppress("FunctionName")
    fun SHCreateItemFromParsingName(path: WString, bindContext: Pointer?, riid: Guid.GUID, item: PointerByReference): Int

    @Suppress("FunctionName")
    fun SHQueryUserNotificationState(state: IntByReference): Int

    companion object {
        val INSTANCE: Shell = Native.load("shell32", Shell::class.java, W32APIOptions.DEFAULT_OPTIONS)
    }
}
