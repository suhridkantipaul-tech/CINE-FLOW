package com.example.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import androidx.core.content.ContextCompat
import com.example.settings.ThermalState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.log10
import kotlin.math.sqrt

class AudioMeterMonitor(private val context: Context) {
    private val _audioLevelNormalized = MutableStateFlow(0f)
    val audioLevelNormalized: StateFlow<Float> = _audioLevelNormalized.asStateFlow()

    private val _audioDb = MutableStateFlow(-60f)
    val audioDb: StateFlow<Float> = _audioDb.asStateFlow()

    private var audioRecord: AudioRecord? = null
    private var monitorJob: Job? = null

    fun startIdleMonitoring(scope: CoroutineScope) {
        if (monitorJob?.isActive == true) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        monitorJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 44100
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return@launch

            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.CAMCORDER,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            } catch (_: Exception) {
                null
            } ?: return@launch

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return@launch
            }

            audioRecord = recorder
            val buffer = ShortArray(minBuf)
            try {
                recorder.startRecording()
                while (isActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = buffer[i].toDouble()
                            sumSq += s * s
                        }
                        val rms = sqrt(sumSq / read).coerceAtLeast(1.0)
                        val db = (20.0 * log10(rms / 32767.0)).toFloat().coerceIn(-60f, 0f)
                        _audioDb.value = db
                        _audioLevelNormalized.value = ((db + 60f) / 60f).coerceIn(0f, 1f)
                    }
                    delay(50)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    recorder.stop()
                } catch (_: Exception) {
                }
                recorder.release()
                if (audioRecord === recorder) audioRecord = null
            }
        }
    }

    fun stopIdleMonitoring() {
        monitorJob?.cancel()
        monitorJob = null
    }

    fun updateFromRecordingAmplitude(amplitude: Double) {
        // CameraX AudioStats amplitude is normalized ~ 0.0 .. 1.0 (or PCM peak)
        val norm = amplitude.toFloat().coerceIn(0f, 1f)
        val db = if (norm > 1e-4f) (20f * log10(norm)).coerceIn(-60f, 0f) else -60f
        _audioDb.value = db
        _audioLevelNormalized.value = ((db + 60f) / 60f).coerceIn(0f, 1f)
    }
}

class ThermalAndStorageMonitor(private val context: Context) {
    private val _thermalState = MutableStateFlow(ThermalState.NOMINAL)
    val thermalState: StateFlow<ThermalState> = _thermalState.asStateFlow()

    private val _availableStorageMb = MutableStateFlow(0L)
    val availableStorageMb: StateFlow<Long> = _availableStorageMb.asStateFlow()

    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private var thermalListener: Any? = null

    fun start(scope: CoroutineScope) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            updateThermal(powerManager.currentThermalStatus)
            val listener = PowerManager.OnThermalStatusChangedListener { status ->
                updateThermal(status)
            }
            thermalListener = listener
            try {
                powerManager.addThermalStatusListener(listener)
            } catch (_: Exception) {
            }
        }
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                refreshStorage()
                delay(3000)
            }
        }
    }

    fun stop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (thermalListener as? PowerManager.OnThermalStatusChangedListener)?.let {
                try {
                    powerManager.removeThermalStatusListener(it)
                } catch (_: Exception) {
                }
            }
        }
        thermalListener = null
    }

    fun refreshStorage() {
        try {
            val path = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
            val stat = StatFs(path.absolutePath)
            _availableStorageMb.value = stat.availableBytes / (1024L * 1024L)
        } catch (_: Exception) {
        }
    }

    private fun updateThermal(status: Int) {
        _thermalState.value = when {
            status >= PowerManager.THERMAL_STATUS_SEVERE -> ThermalState.SEVERE
            status >= PowerManager.THERMAL_STATUS_MODERATE -> ThermalState.MODERATE
            status >= PowerManager.THERMAL_STATUS_LIGHT -> ThermalState.LIGHT
            else -> ThermalState.NOMINAL
        }
    }
}

class OrientationLevelMonitor(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val _rollDegrees = MutableStateFlow(0f)
    val rollDegrees: StateFlow<Float> = _rollDegrees.asStateFlow()

    private val _pitchDegrees = MutableStateFlow(0f)
    val pitchDegrees: StateFlow<Float> = _pitchDegrees.asStateFlow()

    private var smoothedRoll = 0f
    private var smoothedPitch = 0f

    fun start() {
        accel?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val roll = Math.toDegrees(atan2(-x.toDouble(), y.toDouble())).toFloat()
        val pitch = Math.toDegrees(atan2(z.toDouble(), sqrt((x * x + y * y).toDouble()))).toFloat()

        smoothedRoll += (roll - smoothedRoll) * 0.2f
        smoothedPitch += (pitch - smoothedPitch) * 0.2f
        _rollDegrees.value = if (abs(smoothedRoll) < 0.4f) 0f else smoothedRoll
        _pitchDegrees.value = smoothedPitch
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
