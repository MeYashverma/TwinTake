package com.twintake.camera

import android.app.Application
import com.twintake.camera.camera.CapabilityProbe
import com.twintake.camera.camera.DeviceCapabilities
import com.twintake.camera.data.PhotoRepository
import com.twintake.camera.data.PhotoSettingsRepository
import com.twintake.camera.data.ProjectRepository
import com.twintake.camera.data.SettingsRepository
import com.twintake.camera.data.TakeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Manual DI container (ponytail: no Hilt for a single-screen camera app). */
class AppContainer(private val app: Application) {
    val settings = SettingsRepository(app)
    val projects = ProjectRepository(app)
    val takes = TakeRepository(app)
    val photoSettings = PhotoSettingsRepository(app)
    val photos = PhotoRepository(app)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    var capabilities: DeviceCapabilities? = null
        private set

    fun probeCapabilities() {
        appScope.launch {
            // A capability read failure must never crash startup; the UI shows a plain reason instead.
            capabilities = try {
                CapabilityProbe.probe(app)
            } catch (e: Exception) {
                null
            }
            runCatching { takes.cleanupOrphans() }
            runCatching { photos.cleanupOrphans() }
        }
    }
}

class TwinTakeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashCatcher()
        container = AppContainer(this)
        container.probeCapabilities()
    }

    /**
     * Save any uncaught exception's stack trace to filesDir/last_crash.txt before the process dies,
     * so the next launch can show it in a dialog with a Copy button (on-device debugging without ADB).
     */
    private fun installCrashCatcher() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val report = buildString {
                    append("TwinTake crash — ").append(stamp).append('\n')
                    append("Thread: ").append(thread.name).append('\n')
                    append("Android ").append(android.os.Build.VERSION.RELEASE)
                    append(" (API ").append(android.os.Build.VERSION.SDK_INT).append(") ")
                    append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL).append("\n\n")
                    append(sw.toString())
                }
                File(filesDir, CRASH_FILE).writeText(report)
            } catch (_: Exception) {
                // Never let the crash handler itself throw.
            }
            // Delegate to the system handler so the process terminates normally.
            previous?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        const val CRASH_FILE = "last_crash.txt"
    }
}
