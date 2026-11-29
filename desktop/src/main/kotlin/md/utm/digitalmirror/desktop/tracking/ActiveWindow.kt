package md.utm.digitalmirror.desktop.tracking

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import java.io.File

/**
 * Ce program e în față acum și de cât timp n-ai atins tastatura sau mouse-ul (doar pe Windows).
 * Se citește direct din sistem (User32/Kernel32, prin JNA); nimic nu pleacă de pe calculator.
 */
object ActiveWindow {

    data class Sample(val exe: String, val title: String, val idleMillis: Long)

    val isSupported: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows")

    private const val PROCESS_QUERY_LIMITED_INFORMATION = 0x1000

    /** Fereastra din față; null dacă nu se poate citi (alt sistem, ecran blocat, fereastră fără titlu). */
    fun read(): Sample? {
        if (!isSupported) return null
        return runCatching {
            val user32 = User32.INSTANCE
            val hwnd = user32.GetForegroundWindow() ?: return null
            val length = user32.GetWindowTextLength(hwnd)
            val buffer = CharArray(length + 1)
            user32.GetWindowText(hwnd, buffer, buffer.size)
            val title = String(buffer).trimEnd('\u0000')

            val pid = IntByReference()
            user32.GetWindowThreadProcessId(hwnd, pid)
            val exe = processName(pid.value) ?: return null
            Sample(exe, title, idleMillis())
        }.getOrNull()
    }

    private fun processName(pid: Int): String? {
        val kernel = Kernel32.INSTANCE
        val handle = kernel.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid) ?: return null
        try {
            val buffer = CharArray(1024)
            val size = IntByReference(buffer.size)
            if (!kernel.QueryFullProcessImageName(handle, 0, buffer, size)) return null
            return File(String(buffer, 0, size.value)).nameWithoutExtension
        } finally {
            kernel.CloseHandle(handle)
        }
    }

    /** De cât timp n-ai atins tastatura sau mouse-ul. */
    fun idleMillis(): Long {
        val info = WinUser.LASTINPUTINFO()
        if (!User32.INSTANCE.GetLastInputInfo(info)) return 0
        return (Kernel32.INSTANCE.GetTickCount().toLong() - info.dwTime.toLong()).coerceAtLeast(0)
    }
}
