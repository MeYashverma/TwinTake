package com.twintake.camera.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import com.twintake.camera.domain.EisMath
import com.twintake.camera.domain.ZoomModel
import kotlin.math.abs

data class EisWarp(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val rollDeg: Float = 0f,
    val levelRollDeg: Float = 0f,
    /** False when the screen is near face-up/down and roll is physically undefined. */
    val levelValid: Boolean = true,
)

/**
 * Real-time gyro EIS ("Ultra Stabilization").
 *
 * Two sensors run together as a complementary filter:
 *  - TYPE_GYROSCOPE at SENSOR_DELAY_FASTEST captures high-frequency hand shake (micro-jitter) and
 *    drives the publish cadence; its roll rate (about the view axis) is integrated + low-passed for
 *    high-frequency roll stabilization when horizon lock is off.
 *  - TYPE_ROTATION_VECTOR (the OS gyro+accel+mag fusion, drift-free and gravity-referenced) provides
 *    the absolute azimuth/pitch/roll. We low-pass it to a smooth camera path and warp by
 *    (smooth - current), so fast shake is absorbed while intentional pans are followed. Using the
 *    fused orientation for the translational warp keeps the correction sign correct on every device
 *    (raw integrated gyro yaw/pitch can invert with tilt); the gyro adds the high-rate detail.
 *
 * Smoothing is rate-independent (alpha = 1 - e^(-dt/tau)) and the time constant grows with zoom and
 * with Ultra mode, so 10x-100x framing stays steady. The GL renderer applies the warp inside an
 * overscan crop margin to BOTH the live preview and the recordings. Pure math lives in domain/EisMath.
 */
class GyroStabilizer(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    @Volatile var warp: EisWarp = EisWarp()
        private set
    @Volatile var enabled = true
    @Volatile var horizonLock = true
    /** Full-range Horizon Lock (Iteration 25): continuous, UNCLAMPED counter-roll through a full 360°
     *  device rotation. The renderer's dynamic inscribed-rectangle crop (domain/HorizonLock) absorbs the
     *  rotation, so this is NOT limited to the small crop-margin angle. Independent of [enabled] (which
     *  gates only the translational warp) so horizon lock works even when hardware EIS handles translation. */
    @Volatile var fullHorizon = false
    @Volatile var totalZoom = 1f
    @Volatile var zoomLock = false
    @Volatile var ultra = false
    /** Physical device quarter-turns (0..3, accelerometer). Remaps the gravity roll to the preview frame
     *  so horizon lock reads 0 when level in BOTH portrait and landscape (Iteration 24 P2). */
    @Volatile var quarterTurns = 0

    // Rotation-vector (absolute, drift-free) state for the translational warp + horizon/level.
    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var currentAz = 0f
    private var currentPitch = 0f
    private var smoothAz = 0f
    private var smoothPitch = 0f
    private var rvInit = false
    private var lastRvNs = 0L
    // Dedicated horizontal-level roll from the gravity projection (independent of the EIS warp).
    private var levelRoll = 0f
    private var levelValid = true
    private var levelInit = false

    // Gyro high-frequency roll state.
    private var rollG = 0f
    private var smoothRollG = 0f
    private var gyroInit = false
    private var lastGyroNs = 0L

    private var running = false
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null

    val available: Boolean get() = gyroSensor != null || rotationSensor != null

    fun start() {
        if (running) return
        // Deliver high-rate sensor events on a dedicated thread, not the main UI thread (FASTEST can
        // be hundreds of Hz). warp is @Volatile so the GL/render ticker reads it safely.
        val t = HandlerThread("TwinTake-Gyro").apply { start() }
        sensorThread = t
        val h = Handler(t.looper)
        sensorHandler = h
        registerSafe(gyroSensor, h)
        registerSafe(rotationSensor, h)
        running = true
        rvInit = false; gyroInit = false; lastRvNs = 0L; lastGyroNs = 0L
    }

    /**
     * Register at FASTEST for low-latency EIS. On API 31+ sampling >200 Hz needs the (install-time)
     * HIGH_SAMPLING_RATE_SENSORS permission; if a ROM still denies it, registerListener throws
     * SecurityException — fall back to SENSOR_DELAY_GAME (~50 Hz, ample for stabilization) so the
     * gyro can never crash openCamera(). The fallback is itself guarded so start() never throws.
     */
    private fun registerSafe(sensor: Sensor?, h: Handler) {
        if (sensor == null) return
        try {
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_FASTEST, h)
        } catch (e: SecurityException) {
            runCatching { sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, h) }
        }
    }

    fun stop() {
        if (!running) return
        sensorManager.unregisterListener(this)
        sensorThread?.quitSafely()
        sensorThread = null
        sensorHandler = null
        running = false
        warp = EisWarp()
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> onGyro(event)
            Sensor.TYPE_ROTATION_VECTOR -> onRotation(event)
        }
    }

    private fun onGyro(event: SensorEvent) {
        val ts = event.timestamp
        if (lastGyroNs == 0L) { lastGyroNs = ts; return }
        val dt = (ts - lastGyroNs) / 1_000_000_000f
        lastGyroNs = ts
        if (dt <= 0f || dt > 0.1f) return
        // Roll rate about the device Z (view) axis — sign-consistent with the rotation-vector roll
        // when held upright. Integrate + low-pass for high-frequency roll shake.
        rollG += event.values[2] * dt
        if (!gyroInit) { smoothRollG = rollG; gyroInit = true }
        val a = EisMath.alphaForDt(dt, EisMath.timeConstantSeconds(totalZoom, zoomLock, ultra))
        smoothRollG = EisMath.lowPass(smoothRollG, rollG, a)
        if (abs(rollG) > 50f) { val o = smoothRollG; rollG -= o; smoothRollG -= o }
        publish()
    }

    private fun onRotation(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        // Azimuth/pitch drive the translational warp. orientation[2] (getOrientation roll) is deliberately
        // NOT used: it is gimbal-degenerate near vertical pitch. Horizon/level use the gravity projection
        // below (LevelMath.rollFromRotationMatrix), which is robust at every pitch (Iteration 24 P1).
        SensorManager.getOrientation(rotationMatrix, orientation)
        val az = orientation[0]
        val pitch = orientation[1]
        currentAz = az
        currentPitch = pitch

        val ts = event.timestamp
        val dt = if (lastRvNs == 0L) 0.02f else (ts - lastRvNs) / 1_000_000_000f
        lastRvNs = ts
        // Horizontal level: gravity-projection roll (robust at all pitches), lightly low-passed with
        // angle wrapping. Kept separate from the EIS horizon correction so the level never fights stab.
        val gravRoll = com.twintake.camera.domain.LevelMath.rollFromRotationMatrix(rotationMatrix)
        if (gravRoll == null) {
            levelValid = false
        } else {
            levelValid = true
            if (!levelInit) { levelRoll = gravRoll; levelInit = true }
            val la = com.twintake.camera.domain.EisMath.alphaForDt(dt.coerceIn(0.001f, 0.1f), 0.08f)
            levelRoll = com.twintake.camera.domain.LevelMath.smooth(levelRoll, gravRoll, la)
        }
        if (!rvInit) { smoothAz = az; smoothPitch = pitch; rvInit = true }
        val a = EisMath.alphaForDt(dt.coerceIn(0.001f, 0.1f), EisMath.timeConstantSeconds(totalZoom, zoomLock, ultra))
        // Azimuth wraps at +/-pi; take the shortest angular step so the smooth path tracks continuously.
        var dAz = az - smoothAz
        if (dAz > Math.PI) dAz -= (2 * Math.PI).toFloat()
        if (dAz < -Math.PI) dAz += (2 * Math.PI).toFloat()
        smoothAz += dAz * a
        smoothPitch = EisMath.lowPass(smoothPitch, pitch, a)
        publish()
    }

    private fun publish() {
        val margin = EisMath.margin(horizonLock, ZoomModel.zoomLockActive(totalZoom, zoomLock))
        val fov = 1.1f   // ~63 deg nominal horizontal FOV; maps angular shake to normalized texture offset
        val dx = if (enabled && rvInit) EisMath.clampOffset((smoothAz - currentAz) / fov, margin) else 0f
        val dy = if (enabled && rvInit) EisMath.clampOffset((smoothPitch - currentPitch) / fov, margin) else 0f
        // Clamp roll to what the crop margin can actually absorb (not a fixed +/-15) so a tilted frame
        // never exposes black corners; the cover-clip viewport overscan covers the rest.
        val rollCap = EisMath.rollCapacityDeg(margin)
        // Horizon lock uses the GRAVITY-PROJECTION roll (levelRoll), remapped to the preview frame — NOT
        // SensorManager.getOrientation()[2], whose roll term is gimbal-degenerate when the phone points at
        // the horizon (pitch ~ +/-90) and swung wildly for tiny tilts (the excessive-rotation bug, P1).
        // Sign: +gravityRoll levels the horizon (verified against the sampler math); the renderer applies
        // it in screen-pixel space so it never squeezes (SamplerRoll). Undefined near face-up/down.
        val horizonRoll = if (levelValid) com.twintake.camera.domain.LevelMath.forDisplay(levelRoll, quarterTurns, 0) else 0f
        val roll = when {
            // Full Horizon Lock: continuous, UNCLAMPED counter-roll. The renderer zooms the cover viewport
            // by HorizonLock.cropScale(fullAspect, windowAspect, roll) so the rotated window never exposes
            // black at ANY angle. Works regardless of [enabled] (translation may be left to hardware EIS).
            fullHorizon && levelValid -> horizonRoll
            !enabled -> 0f
            // Standard leveling: clamp to what the fixed crop margin can absorb (pre-Iteration-25 behavior).
            horizonLock && levelValid -> horizonRoll.coerceIn(-rollCap, rollCap)
            gyroInit -> Math.toDegrees((smoothRollG - rollG).toDouble()).toFloat().coerceIn(-rollCap, rollCap)
            else -> 0f
        }
        warp = EisWarp(dx, dy, roll, levelRoll, levelValid)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
