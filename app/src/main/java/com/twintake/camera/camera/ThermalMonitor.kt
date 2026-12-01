package com.twintake.camera.camera

import android.content.Context
import android.os.PowerManager
import java.util.concurrent.Executor

/**
 * Wraps PowerManager thermal status (API 29+, our minSdk). The ViewModel maps status to policy:
 *  MODERATE -> "phone getting hot" banner;
 *  SEVERE   -> downgrade the next take (60->30fps, 4K->HD) with a reason;
 *  EMERGENCY/SHUTDOWN while recording -> safe-stop so files finalize.
 */
class ThermalMonitor(context: Context) {

    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    @Volatile var status: Int = PowerManager.THERMAL_STATUS_NONE
        private set

    var onStatus: ((Int) -> Unit)? = null

    private val listener = PowerManager.OnThermalStatusChangedListener { newStatus ->
        status = newStatus
        onStatus?.invoke(newStatus)
    }

    fun start(executor: Executor) {
        status = powerManager.currentThermalStatus
        powerManager.addThermalStatusListener(executor, listener)
    }

    fun stop() {
        runCatching { powerManager.removeThermalStatusListener(listener) }
    }

    companion object {
        fun needsBanner(status: Int): Boolean = status >= PowerManager.THERMAL_STATUS_MODERATE
        fun needsFallback(status: Int): Boolean = status >= PowerManager.THERMAL_STATUS_SEVERE
        fun needsSafeStop(status: Int): Boolean = status >= PowerManager.THERMAL_STATUS_EMERGENCY
        fun message(status: Int): String = when {
            status >= PowerManager.THERMAL_STATUS_EMERGENCY -> "Phone is very hot — recording stopped to protect it."
            status >= PowerManager.THERMAL_STATUS_SEVERE -> "Phone getting hot — quality reduced to cool down."
            status >= PowerManager.THERMAL_STATUS_MODERATE -> "Phone getting hot — let it cool down."
            else -> ""
        }
    }
}
