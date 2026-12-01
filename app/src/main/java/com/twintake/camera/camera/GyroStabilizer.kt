package com.twintake.camera.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.twintake.camera.domain.EisMath
import com.twintake.camera.domain.ZoomModel

data class EisWarp(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val rollDeg: Float = 0f,
    val levelRollDeg: Float = 0f,
)

/**
 * Gyro/rotation-vector assisted software EIS. We low-pass the device orientation to get a smooth
 * camera path, then warp the texture by (smoothed - current) so fast shake is absorbed while slow
 * pans are followed. Horizon lock counter-rolls within the crop margin. The same roll feeds the
 * viewfinder level indicator. Pure clamp/smoothing math lives in domain/EisMath.
 */
class GyroStabilizer(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    @Volatile var warp: EisWarp = EisWarp()
        private set
    @Volatile var enabled = true
    @Volatile var horizonLock = true
    @Volatile var totalZoom = 1f
    @Volatile var zoomLock = false

    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var smoothAz = 0f
    private var smoothPitch = 0f
    private var initialized = false
    private var running = false

    val available: Boolean get() = rotationSensor != null

    fun start() {
        if (running || rotationSensor == null) return
        sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
        running = true
        initialized = false
    }

    fun stop() {
        if (!running) return
        sensorManager.unregisterListener(this)
        running = false
        warp = EisWarp()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientation)
        val az = orientation[0]
        val pitch = orientation[1]
        val roll = orientation[2]
        val rollDeg = Math.toDegrees(roll.toDouble()).toFloat()

        if (!initialized) {
            smoothAz = az; smoothPitch = pitch; initialized = true
        }
        val alpha = EisMath.smoothingAlpha(totalZoom, zoomLock)
        // Azimuth wraps at +/-pi; take the shortest angular step before smoothing.
        var dAz = az - smoothAz
        if (dAz > Math.PI) dAz -= (2 * Math.PI).toFloat()
        if (dAz < -Math.PI) dAz += (2 * Math.PI).toFloat()
        smoothAz += dAz * alpha
        smoothPitch = EisMath.lowPass(smoothPitch, pitch, alpha)

        val margin = EisMath.margin(horizonLock, ZoomModel.zoomLockActive(totalZoom, zoomLock))
        // Convert angular shake to normalized texture offset (~1 rad nominal horizontal FOV).
        val fov = 1.0f
        val dx = if (enabled) EisMath.clampOffset((smoothAz - az) / fov, margin) else 0f
        val dy = if (enabled) EisMath.clampOffset((smoothPitch - pitch) / fov, margin) else 0f
        val rollCorrection = EisMath.horizonCorrection(rollDeg, enabled && horizonLock)
        warp = EisWarp(dx, dy, rollCorrection, rollDeg)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
