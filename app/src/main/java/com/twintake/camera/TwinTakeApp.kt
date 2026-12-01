package com.twintake.camera

import android.app.Application
import com.twintake.camera.camera.CapabilityProbe
import com.twintake.camera.camera.DeviceCapabilities
import com.twintake.camera.data.ProjectRepository
import com.twintake.camera.data.SettingsRepository
import com.twintake.camera.data.TakeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Manual DI container (ponytail: no Hilt for a single-screen camera app). */
class AppContainer(private val app: Application) {
    val settings = SettingsRepository(app)
    val projects = ProjectRepository(app)
    val takes = TakeRepository(app)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    var capabilities: DeviceCapabilities? = null
        private set

    fun probeCapabilities() {
        appScope.launch {
            capabilities = CapabilityProbe.probe(app)
            takes.cleanupOrphans()
        }
    }
}

class TwinTakeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.probeCapabilities()
    }
}
