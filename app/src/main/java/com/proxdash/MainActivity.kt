package com.proxdash

import android.content.pm.ActivityInfo
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.FrameMetrics
import android.view.MotionEvent
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.proxdash.data.AppSettings
import com.proxdash.data.EffectsInputs
import com.proxdash.data.ConnectionStore
import com.proxdash.data.LiveDashboard
import com.proxdash.data.OrientationChoice
import com.proxdash.data.SettingsRepository
import com.proxdash.network.ConnectionTester
import com.proxdash.ui.ProxDashApp
import com.proxdash.ui.EffectsRuntime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var repository: SettingsRepository
    private lateinit var connectionStore: ConnectionStore
    private lateinit var liveDashboard: LiveDashboard
    private var currentSettings = AppSettings()
    private var dimJob: Job? = null
    private var originalBrightness: Float = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    private val effectsRuntime = mutableStateOf(EffectsRuntime())
    private val frameDurations = LongArray(60)
    private var frameCount = 0
    private val frameListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        if (duration <= 0) return@OnFrameMetricsAvailableListener
        frameDurations[frameCount % frameDurations.size] = duration
        frameCount++
        if (frameCount % 30 == 0) {
            val count = minOf(frameCount, frameDurations.size)
            val meanMs = frameDurations.take(count).average().toFloat() / 1_000_000f
            effectsRuntime.value = effectsRuntime.value.copy(inputs = effectsRuntime.value.inputs.copy(frameTimeMs = meanMs))
        }
    }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { updatePowerState() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = SettingsRepository(this)
        connectionStore = ConnectionStore(this)
        liveDashboard = LiveDashboard(connectionStore, repository)
        originalBrightness = window.attributes.screenBrightness
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applyWindowSettings(currentSettings)

        lifecycleScope.launch {
            repository.settings.collectLatest { value ->
                currentSettings = value
                applyWindowSettings(value)
            }
        }
        val tester = ConnectionTester(connectionStore::secretFor, connectionStore::recordActive)
        val memory = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        effectsRuntime.value = EffectsRuntime(inputs = EffectsInputs(
            Build.VERSION.SDK_INT, memory.isLowRamDevice, memory.memoryClass,
            (getSystemService(POWER_SERVICE) as PowerManager).isPowerSaveMode, null))
        setContent { ProxDashApp(repository, connectionStore, tester, liveDashboard, effectsRuntime.value) }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) resetDimTimer()
        return super.dispatchTouchEvent(event)
    }

    override fun onResume() {
        super.onResume()
        effectsRuntime.value = effectsRuntime.value.copy(visible = true,
            systemAnimationsEnabled = Settings.Global.getFloat(contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f)
        updatePowerState()
        frameCount = 0
        window.addOnFrameMetricsAvailableListener(frameListener, Handler(Looper.getMainLooper()))
        ContextCompat.registerReceiver(this, batteryReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        if (::liveDashboard.isInitialized) liveDashboard.start(lifecycleScope)
        resetDimTimer()
    }

    override fun onPause() {
        effectsRuntime.value = effectsRuntime.value.copy(visible = false)
        window.removeOnFrameMetricsAvailableListener(frameListener)
        unregisterReceiver(batteryReceiver)
        if (::liveDashboard.isInitialized) liveDashboard.stop()
        dimJob?.cancel()
        restoreBrightness()
        super.onPause()
    }

    private fun updatePowerState() {
        val enabled = (getSystemService(POWER_SERVICE) as PowerManager).isPowerSaveMode
        effectsRuntime.value = effectsRuntime.value.copy(inputs = effectsRuntime.value.inputs.copy(batterySaver = enabled))
    }

    private fun applyWindowSettings(settings: AppSettings) {
        requestedOrientation = when (settings.orientation) {
            OrientationChoice.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            OrientationChoice.REVERSE_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            OrientationChoice.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            OrientationChoice.AUTO_ROTATE -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        if (settings.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (settings.immersive) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
        resetDimTimer()
    }

    private fun resetDimTimer() {
        dimJob?.cancel()
        restoreBrightness()
        val minutes = currentSettings.dimAfterMinutes
        if (minutes == 0) return
        dimJob = lifecycleScope.launch {
            delay(minutes * 60_000L)
            window.attributes = window.attributes.apply { screenBrightness = 0.1f }
        }
    }

    private fun restoreBrightness() {
        if (window.attributes.screenBrightness != originalBrightness) {
            window.attributes = window.attributes.apply { screenBrightness = originalBrightness }
        }
    }
}
