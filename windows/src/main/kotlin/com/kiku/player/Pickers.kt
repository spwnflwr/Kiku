package com.kiku.player

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.COM.Unknown
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Ole32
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

/**
 * Windows' own folder picker, the one File Explorer uses, over [owner] (a window handle). Null if the person cancels.
 * It runs on a thread of its own, because Windows dialogs need one set up for them, and so the window keeps drawing.
 */
suspend fun pickFolder(title: String, start: File?, owner: Long?): File? = suspendCancellableCoroutine { result ->
    thread(name = "Kiku folder picker", isDaemon = true) {
        result.resume(runCatching { inComApartment { FileOpenDialog.use { it.pickFolder(title, start, owner) } } }.getOrNull())
    }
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

/** A COM object, called through the slots of its function table, which JNA can't name for us. */
internal open class ComObject(p: Pointer) : Unknown(p) {
    fun call(slot: Int, vararg args: Any?): Int = _invokeNativeInt(slot, arrayOf(pointer, *args))
}

/** IShellItem: Windows' name for a file or folder. */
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

/** IFileOpenDialog, the modern Windows open dialog. Slot numbers are its place in the interface's function table. */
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
        if (call(SHOW, owner?.let(::Pointer)) < 0) return null // cancelled, or closed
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
        private const val SET_OPTIONS = 9
        private const val GET_OPTIONS = 10
        private const val SET_FOLDER = 12
        private const val GET_FOLDER = 13
        private const val SET_TITLE = 17
        private const val GET_RESULT = 20
        const val FOS_PICKFOLDERS = 0x20
        const val FOS_FORCEFILESYSTEM = 0x40
        const val FOS_PATHMUSTEXIST = 0x800
        private val CLSID = Guid.CLSID("{DC1C5A9C-E88A-4dde-A5A1-60F82A20AEF7}")
        private val IID = Guid.IID("{d57c7288-d4ad-4768-be02-9d969532d960}")

        /** Makes a dialog for [block] and lets go of it afterwards. Must run inside [inComApartment]. */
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

internal interface Shell : StdCallLibrary {
    @Suppress("FunctionName")
    fun SHCreateItemFromParsingName(path: WString, bindContext: Pointer?, riid: Guid.GUID, item: PointerByReference): Int

    @Suppress("FunctionName")
    fun SHQueryUserNotificationState(state: IntByReference): Int

    companion object {
        val INSTANCE: Shell = Native.load("shell32", Shell::class.java, W32APIOptions.DEFAULT_OPTIONS)
    }
}
