package com.technote.governor.step01

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Bluetooth SCO / audio routing for both the microphone (SpeechRecognizer input)
 * and the speaker (TextToSpeech output).
 *
 * SCO (SCO_AUDIO_STATE_CONNECTED) carries the headset microphone and the
 * voice-call output stream; A2DP carries media output. TTS is spoken with
 * AudioAttributes.USAGE_MEDIA so it still plays on an A2DP headset when SCO is not up.
 */
class BluetoothAudioHelper(private val context: Context) {

    private val audioManager: AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val handler = Handler(Looper.getMainLooper())

    private var receiver: BroadcastReceiver? = null
    private var scoState: Int = AudioManager.SCO_AUDIO_STATE_DISCONNECTED
    private var previousMode: Int = AudioManager.MODE_NORMAL
    private var modeSaved = false

    var onStateChanged: ((String) -> Unit)? = null

    @Suppress("DEPRECATION")
    fun start() {
        if (receiver != null) return
        val filter = IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                scoState = intent?.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, scoState) ?: scoState
                onStateChanged?.invoke(stateText())
            }
        }
        ContextCompat.registerReceiver(context, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = r
    }

    @Suppress("DEPRECATION")
    fun stopReceiver() {
        receiver?.let {
            try {
                context.unregisterReceiver(it)
            } catch (e: IllegalArgumentException) {
                // already unregistered
            }
        }
        receiver = null
    }

    /** Ask Android to bring up the headset SCO link before speech recognition. */
    @Suppress("DEPRECATION")
    fun startSco(): Boolean {
        return try {
            if (!modeSaved) {
                previousMode = audioManager.mode
                modeSaved = true
            }
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isBluetoothScoOn = true
            audioManager.startBluetoothSco()
            // release the old mode on its own if SCO never comes up
            handler.postDelayed({ if (!isScoConnected()) restoreModeIfIdle() }, SCO_TIMEOUT_MS)
            true
        } catch (e: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    fun stopSco() {
        try {
            audioManager.stopBluetoothSco()
            audioManager.isBluetoothScoOn = false
        } catch (e: Exception) {
            // ignore: no SCO active
        }
        restoreModeIfIdle()
    }

    @Suppress("DEPRECATION")
    private fun restoreModeIfIdle() {
        if (!modeSaved) return
        try {
            audioManager.mode = previousMode
        } catch (e: Exception) {
            // ignore
        }
        modeSaved = false
    }

    fun isScoConnected(): Boolean = scoState == AudioManager.SCO_AUDIO_STATE_CONNECTED

    @Suppress("DEPRECATION")
    fun isScoAudioOn(): Boolean = try {
        audioManager.isBluetoothScoOn
    } catch (e: Exception) {
        false
    }

    fun stateText(): String {
        val sco = when (scoState) {
            AudioManager.SCO_AUDIO_STATE_CONNECTED -> "SCO 연결됨"
            AudioManager.SCO_AUDIO_STATE_CONNECTING -> "SCO 연결중"
            AudioManager.SCO_AUDIO_STATE_DISCONNECTED -> "SCO 끊김"
            AudioManager.SCO_AUDIO_STATE_ERROR -> "SCO 오류"
            else -> "SCO 상태=$scoState"
        }
        val route = if (outputs().isBlank()) "출력경로 미확인" else outputs()
        return "$sco · mode=${modeName(audioManager.mode)} · $route"
    }

    private fun modeName(mode: Int): String = when (mode) {
        AudioManager.MODE_NORMAL -> "NORMAL"
        AudioManager.MODE_IN_COMMUNICATION -> "IN_COMMUNICATION"
        AudioManager.MODE_IN_CALL -> "IN_CALL"
        AudioManager.MODE_RINGTONE -> "RINGTONE"
        else -> "MODE_$mode"
    }

    /** Human readable output devices (Bluetooth / speaker / earpiece / wired). */
    fun outputs(): String {
        return try {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            devices.joinToString(" + ") { info ->
                when (info.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "BT-SCO"
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "BT-A2DP"
                    AudioDeviceInfo.TYPE_BLE_HEADSET -> "BLE-헤드셋"
                    AudioDeviceInfo.TYPE_BLE_SPEAKER -> "BLE-스피커"
                    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "유선-헤드셋"
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "수화부"
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "스피커"
                    else -> info.productName?.toString()?.takeIf { it.isNotBlank() } ?: "기타(${info.type})"
                }
            }
        } catch (e: Exception) {
            ""
        }
    }

    fun bluetoothAvailable(): Boolean = try {
        val bm = context.getSystemService(BluetoothManager::class.java)
        val adapter = bm?.adapter
        adapter != null && adapter.isEnabled
    } catch (e: SecurityException) {
        false
    }

    /** Bonded headsets (E12 / Q36 etc.) — needs BLUETOOTH_CONNECT on Android 12+. */
    @Suppress("DEPRECATION")
    fun bondedHeadsetNames(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return "BLUETOOTH_CONNECT 권한 필요"
        }
        return try {
            val bm = context.getSystemService(BluetoothManager::class.java) ?: return "Bluetooth 미지원"
            val adapter: BluetoothAdapter = bm.adapter ?: return "Bluetooth 어댑터 없음"
            if (!adapter.isEnabled) return "Bluetooth 꺼짐"
            val names = adapter.bondedDevices.orEmpty()
                .filter { it.type == BluetoothDevice.DEVICE_TYPE_CLASSIC || it.type == BluetoothDevice.DEVICE_TYPE_LE || it.type == BluetoothDevice.DEVICE_TYPE_DUAL }
                .mapNotNull { it.name }
            if (names.isEmpty()) "페어링된 헤드셋 없음" else "페어링: " + names.joinToString(", ")
        } catch (e: SecurityException) {
            "BLUETOOTH_CONNECT 권한 필요"
        } catch (e: Exception) {
            "Bluetooth 조회 실패: ${e.javaClass.simpleName}"
        }
    }

    companion object {
        private const val SCO_TIMEOUT_MS = 4000L
    }
}
