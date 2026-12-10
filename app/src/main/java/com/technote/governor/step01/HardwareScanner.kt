package com.technote.governor.step01

import android.Manifest
import android.app.ActivityManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * v0.5 real hardware self-check.
 *
 * Every item below is measured by calling the Android API it names; nothing is
 * hard-coded and nothing is inferred from the previous version name. When the
 * measurement cannot be taken the item says so honestly:
 *
 *  - PASS              the API returned a usable value / the component answered
 *  - FAIL              the API answered and the answer is a real problem
 *                      (microphone digital silence, Bluetooth off, camera list
 *                      error, missing bundled OCR model, ...)
 *  - NEEDS_PERMISSION  the runtime permission for that measurement is not granted
 *  - UNAVAILABLE       the phone has no such hardware, or the OS does not expose it
 *
 * Runs off the main thread ([scan] blocks for ~1 s on the microphone capture and
 * up to 10 s on TextToSpeech init), and returns a ready-to-render
 * [HardwareReport].
 */
class HardwareScanner(private val context: Context) {

    private val items = mutableListOf<HardwareItem>()

    fun scan(appVersion: String, versionCode: Long, atMs: Long = System.currentTimeMillis()): HardwareReport {
        items.clear()
        safe("device") { checkDevice() }
        safe("memory") { checkMemoryStorageBattery() }
        safe("network") { checkNetwork() }
        safe("audio") { checkAudio() }
        safe("bluetooth") { checkBluetooth() }
        safe("camera") { checkCamera() }
        safe("sensor") { checkSensors() }
        safe("apps") { checkApps() }

        val android = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val device = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(Date(atMs))
        return HardwareReport(
            appVersion = appVersion,
            versionCode = versionCode,
            packageName = context.packageName,
            deviceLabel = device.ifBlank { Build.DEVICE },
            androidLabel = android,
            exportedAt = stamp,
            items = items.toList()
        )
    }

    // -------------------------------------------------------------- plumbing
    private fun add(
        group: String,
        id: String,
        name: String,
        status: CheckStatus,
        value: String,
        detail: String = ""
    ) {
        items.add(HardwareItem(group, id, name, status, value, detail))
    }

    /** A group that throws before it can record anything still leaves a visible FAIL. */
    private inline fun safe(group: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            add(
                group, "${group}_exception", HardwareGroups.nameOf(group),
                CheckStatus.FAIL, "점검 중 예외",
                "${e.javaClass.simpleName}: ${e.message ?: "메시지 없음"}"
            )
        }
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    // -------------------------------------------------------------- 1) device
    private fun checkDevice() {
        add(
            "device", "model", "기기 모델",
            CheckStatus.PASS,
            "${Build.MANUFACTURER} ${Build.MODEL}",
            "device=${Build.DEVICE} · product=${Build.PRODUCT} · hardware=${Build.HARDWARE} · board=${Build.BOARD}"
        )
        add(
            "device", "os", "OS 버전",
            CheckStatus.PASS,
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "build=${Build.DISPLAY} · security patch=${Build.VERSION.SECURITY_PATCH}"
        )
        val abis = Build.SUPPORTED_ABIS.orEmpty()
        add(
            "device", "abi", "CPU ABI",
            if (abis.isEmpty()) CheckStatus.FAIL else CheckStatus.PASS,
            if (abis.isEmpty()) "ABI 목록 없음" else abis.joinToString(", "),
            "64비트=${Build.SUPPORTED_64_BIT_ABIS.orEmpty().joinToString(", ").ifBlank { "없음" }}"
        )
    }

    // ------------------------------------------- 2) memory / storage / battery
    private fun checkMemoryStorageBattery() {
        // RAM
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am == null) {
            add("memory", "ram", "RAM", CheckStatus.UNAVAILABLE, "ActivityManager 없음")
        } else {
            val info = ActivityManager.MemoryInfo()
            try {
                am.getMemoryInfo(info)
                val totalMb = info.totalMem / MB
                val availMb = info.availMem / MB
                val low = info.lowMemory
                val lowThresholdMb = info.threshold / MB
                add(
                    "memory", "ram", "RAM",
                    if (low) CheckStatus.FAIL else CheckStatus.PASS,
                    "총 ${totalMb}MB · 가용 ${availMb}MB · lowMemory=$low",
                    "저메모리 기준선 ${lowThresholdMb}MB · 가용 ${percent(availMb, totalMb)}%" +
                        (if (low) " · 지금 시스템이 메모리 부족 상태입니다" else "")
                )
            } catch (e: Exception) {
                add("memory", "ram", "RAM", CheckStatus.FAIL, "메모리 측정 실패", "${e.javaClass.simpleName}: ${e.message}")
            }
        }

        // Internal storage
        try {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            val used = total - free
            add(
                "memory", "storage", "내부 저장공간",
                if (free < 500L * MB) CheckStatus.FAIL else CheckStatus.PASS,
                "전체 ${total / MB}MB · 여유 ${free / MB}MB",
                "사용 ${used / MB}MB (${percent(used, total)}%) · 여유 ${percent(free, total)}%" +
                    (if (free < 500L * MB) " · 여유 500MB 미만: 업데이트·백업 공간이 부족합니다" else "")
            )
        } catch (e: Exception) {
            add("memory", "storage", "내부 저장공간", CheckStatus.FAIL, "저장공간 측정 실패", "${e.javaClass.simpleName}: ${e.message}")
        }

        // Battery: sticky ACTION_BATTERY_CHANGED broadcast is the OS's own reading.
        try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent == null) {
                add("memory", "battery", "배터리", CheckStatus.UNAVAILABLE, "배터리 상태 브로드캐스트 없음")
                return
            }
            val present = intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            val health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
            if (!present) {
                add("memory", "battery", "배터리", CheckStatus.UNAVAILABLE, "배터리 없음 (전원 직결 기기)")
                return
            }
            val percentValue = if (level >= 0 && scale > 0) level * 100 / scale else -1
            val tempText = if (temperature == Int.MIN_VALUE) "온도 미제공" else String.format(Locale.US, "%.1f℃", temperature / 10.0)
            val statusText = when (status) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "충전 중"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "방전 중"
                BatteryManager.BATTERY_STATUS_FULL -> "충전 완료"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "충전 안 함"
                else -> "상태 미확인"
            }
            val plugText = when (plugged) {
                BatteryManager.BATTERY_PLUGGED_AC -> "AC"
                BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "무선"
                0 -> "연결 안 됨"
                else -> "기타($plugged)"
            }
            val healthText = when (health) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "정상"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "과열"
                BatteryManager.BATTERY_HEALTH_DEAD -> "불량"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "과전압"
                BatteryManager.BATTERY_HEALTH_COLD -> "저온"
                else -> "미확인"
            }
            val statusCheck = when {
                percentValue < 0 -> CheckStatus.FAIL
                else -> CheckStatus.PASS
            }
            add(
                "memory", "battery", "배터리",
                statusCheck,
                "${if (percentValue < 0) "잔량 측정 불가" else "$percentValue%"} · $statusText · $tempText",
                "전원=$plugText · 건강=$healthText · level=$level/$scale"
            )
        } catch (e: Exception) {
            add("memory", "battery", "배터리", CheckStatus.FAIL, "배터리 측정 실패", "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    // ------------------------------------------------------------- 3) network
    private fun checkNetwork() {
        if (!granted(Manifest.permission.ACCESS_NETWORK_STATE)) {
            add(
                "network", "state", "네트워크 상태",
                CheckStatus.NEEDS_PERMISSION, "ACCESS_NETWORK_STATE 권한 필요",
                "설정 > 앱 > 통합 로컬 AI > 권한에서 허용하면 Wi-Fi/셀룰러/오프라인을 측정합니다"
            )
            return
        }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            add("network", "state", "네트워크 상태", CheckStatus.UNAVAILABLE, "ConnectivityManager 없음")
            return
        }
        try {
            val network = cm.activeNetwork
            val caps = network?.let { cm.getNetworkCapabilities(it) }
            val transports = mutableListOf<String>()
            if (caps != null) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports.add("Wi-Fi")
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports.add("셀룰러")
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports.add("이더넷")
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports.add("VPN")
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) transports.add("블루투스")
            }
            val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val label = if (transports.isEmpty()) "오프라인" else transports.joinToString(" + ") + " 연결"
            val detail = if (transports.isEmpty()) {
                "활성 네트워크 없음 — 이 앱은 INTERNET 권한이 없어 오프라인에서 정상 동작합니다"
            } else {
                "인터넷 검증=${if (validated) "됨" else "안 됨"} — 앱 자체는 INTERNET 권한이 없어 통신하지 않습니다"
            }
            add(
                "network", "state", "네트워크 상태",
                CheckStatus.PASS,
                label,
                detail
            )
        } catch (e: Exception) {
            add("network", "state", "네트워크 상태", CheckStatus.FAIL, "네트워크 조회 실패", "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    // --------------------------------------------------------------- 4) audio
    private fun checkAudio() {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audio == null) {
            add("audio", "devices", "오디오 장치", CheckStatus.UNAVAILABLE, "AudioManager 없음")
        } else {
            try {
                val inputs = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
                val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                val inputNames = inputs.map { deviceName(it) }.distinct()
                val outputNames = outputs.map { deviceName(it) }.distinct()
                add(
                    "audio", "devices", "오디오 입출력 장치",
                    if (inputs.isEmpty()) CheckStatus.FAIL else CheckStatus.PASS,
                    "입력 ${inputs.size}개 · 출력 ${outputs.size}개",
                    "입력: ${inputNames.joinToString(", ").ifBlank { "없음" }}\n" +
                        "출력: ${outputNames.joinToString(", ").ifBlank { "없음" }}"
                )
            } catch (e: Exception) {
                add("audio", "devices", "오디오 입출력 장치", CheckStatus.FAIL, "장치 조회 실패", "${e.javaClass.simpleName}: ${e.message}")
            }
        }

        val canRecord = granted(Manifest.permission.RECORD_AUDIO)
        add(
            "audio", "mic_permission", "RECORD_AUDIO 권한",
            if (canRecord) CheckStatus.PASS else CheckStatus.NEEDS_PERMISSION,
            if (canRecord) "허용됨" else "미허용",
            if (canRecord) "" else "음성 입력·마이크 캡처를 하려면 앱 권한에서 마이크를 허용해야 합니다"
        )

        if (!canRecord) {
            add(
                "audio", "mic_capture", "마이크 실제 캡처",
                CheckStatus.NEEDS_PERMISSION, "권한이 없어 캡처하지 않음",
                "권한을 허용한 뒤 다시 점검하면 1초 캡처의 RMS·최대 진폭을 표시합니다"
            )
        } else {
            checkMicCapture()
        }

        checkTts()
    }

    /**
     * Records ~1 s of 16 kHz mono PCM through the same source SpeechRecognizer
     * uses and reports RMS / peak. Digital silence (peak == 0) is a real FAIL:
     * the API worked but no sound reached the app (muted mic, privacy switch).
     */
    private fun checkMicCapture() {
        val sampleRate = 16000
        var record: AudioRecord? = null
        try {
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                add(
                    "audio", "mic_capture", "마이크 실제 캡처",
                    CheckStatus.UNAVAILABLE, "AudioRecord 버퍼 계산 실패 (code=$minBuf)",
                    "이 기기/OS 조합에서 16kHz 모노 PCM 캡처를 만들 수 없습니다"
                )
                return
            }
            val bufferBytes = maxOf(minBuf, 4096)
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            record = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .build()
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                add(
                    "audio", "mic_capture", "마이크 실제 캡처",
                    CheckStatus.FAIL, "AudioRecord 초기화 실패 (state=${record.state})",
                    "다른 앱이 마이크를 쓰고 있거나 기기 정책으로 막혔을 수 있습니다"
                )
                return
            }

            val chunk = ShortArray(bufferBytes / 2)
            var samples = 0L
            var sumSquares = 0.0
            var peak = 0
            var readError = 0
            val deadline = SystemClock.elapsedRealtime() + 3000L
            record.startRecording()
            while (samples < sampleRate.toLong() && SystemClock.elapsedRealtime() < deadline) {
                val read = record.read(chunk, 0, chunk.size)
                if (read < 0) {
                    readError = read
                    break
                }
                if (read == 0) continue
                for (i in 0 until read) {
                    val v = chunk[i].toInt()
                    sumSquares += v.toDouble() * v
                    val abs = kotlin.math.abs(v)
                    if (abs > peak) peak = abs
                }
                samples += read
            }
            val seconds = if (samples > 0) samples.toDouble() / sampleRate else 0.0
            val rms = if (samples > 0) sqrt(sumSquares / samples) else 0.0
            val status = when {
                readError < 0 -> CheckStatus.FAIL
                samples == 0L -> CheckStatus.FAIL
                peak == 0 -> CheckStatus.FAIL
                else -> CheckStatus.PASS
            }
            val value = if (samples == 0L || readError < 0) {
                "캡처 실패 (read=$readError)"
            } else {
                String.format(Locale.US, "RMS %.1f · 최대 진폭 %d (16-bit)", rms, peak)
            }
            val detail = when {
                readError < 0 -> "AudioRecord.read 오류 코드 $readError"
                samples == 0L -> "1초 동안 샘플을 받지 못했습니다"
                peak == 0 -> "1초 캡처가 디지털 무음입니다 — 마이크 음소거/차단 또는 다른 앱의 점유를 확인하세요"
                else -> String.format(
                    Locale.US,
                    "%.2f초 · %d샘플 · RMS %.1f · peak %d (소리는 조용해도 0이 아니면 입력 정상)",
                    seconds, samples, rms, peak
                )
            }
            add("audio", "mic_capture", "마이크 실제 캡처", status, value, detail)
        } catch (e: SecurityException) {
            add("audio", "mic_capture", "마이크 실제 캡처", CheckStatus.NEEDS_PERMISSION, "RECORD_AUDIO 거부", e.message ?: "")
        } catch (e: Exception) {
            add("audio", "mic_capture", "마이크 실제 캡처", CheckStatus.FAIL, "캡처 예외", "${e.javaClass.simpleName}: ${e.message}")
        } finally {
            try {
                record?.stop()
            } catch (e: Exception) {
                // not recording
            }
            try {
                record?.release()
            } catch (e: Exception) {
                // already released
            }
        }
    }

    /** Real TextToSpeech init on a private instance + real ko-KR language query. */
    private fun checkTts() {
        val main = Handler(Looper.getMainLooper())
        val constructed = CountDownLatch(1)
        val initLatch = CountDownLatch(1)
        var initStatus = Int.MIN_VALUE
        var engine: TextToSpeech? = null
        var constructError: String? = null
        // TextToSpeech is created on the main thread (where its callbacks are
        // delivered); the wait happens here on the scan thread, so the UI never
        // blocks while we measure.
        main.post {
            try {
                engine = TextToSpeech(context.applicationContext) { status ->
                    initStatus = status
                    initLatch.countDown()
                }
            } catch (e: Exception) {
                constructError = "${e.javaClass.simpleName}: ${e.message ?: "메시지 없음"}"
            } finally {
                constructed.countDown()
            }
        }
        try {
            if (!constructed.await(10, TimeUnit.SECONDS)) {
                add(
                    "audio", "tts", "TTS 초기화·한국어",
                    CheckStatus.FAIL, "TTS 생성 시간 초과 (10초)",
                    "메인 스레드가 응답하지 않아 TTS 엔진을 만들지 못했습니다"
                )
                return
            }
            val tts = engine
            if (tts == null) {
                add(
                    "audio", "tts", "TTS 초기화·한국어",
                    CheckStatus.FAIL, "TTS 생성 실패",
                    constructError ?: "TextToSpeech 인스턴스를 만들지 못했습니다"
                )
                return
            }
            if (!initLatch.await(10, TimeUnit.SECONDS)) {
                add(
                    "audio", "tts", "TTS 초기화·한국어",
                    CheckStatus.FAIL, "초기화 시간 초과 (10초)",
                    "TTS 엔진이 응답하지 않습니다 — 설정 > 언어 및 입력 > TTS 출력에서 엔진을 확인하세요"
                )
                return
            }
            if (initStatus != TextToSpeech.SUCCESS) {
                add(
                    "audio", "tts", "TTS 초기화·한국어",
                    CheckStatus.FAIL, "초기화 실패 (status=$initStatus)",
                    "TTS 엔진이 이 기기에 없거나 손상되었습니다"
                )
                return
            }
            val languageCode = try {
                tts.setLanguage(Locale.KOREA)
            } catch (e: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            val koSupported = languageCode != TextToSpeech.LANG_MISSING_DATA &&
                languageCode != TextToSpeech.LANG_NOT_SUPPORTED
            val engines = try {
                tts.engines.orEmpty()
            } catch (e: Exception) {
                emptyList()
            }
            val engineNames = engines.joinToString(", ") { it.name }
            add(
                "audio", "tts", "TTS 초기화·한국어",
                if (koSupported) CheckStatus.PASS else CheckStatus.FAIL,
                if (koSupported) "초기화 성공 · ko-KR 지원 (code=$languageCode)" else "ko-KR 미지원 (code=$languageCode)",
                "default=${tts.defaultEngine ?: "?"} · 엔진 ${engines.size}개" +
                    (if (engineNames.isBlank()) "" else ": $engineNames")
            )
        } catch (e: Exception) {
            add("audio", "tts", "TTS 초기화·한국어", CheckStatus.FAIL, "TTS 예외", "${e.javaClass.simpleName}: ${e.message}")
        } finally {
            main.post {
                try {
                    engine?.shutdown()
                } catch (e: Exception) {
                    // nothing to release
                }
            }
        }
    }

    private fun deviceName(info: AudioDeviceInfo): String {
        val type = when (info.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "내장 마이크"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "스피커"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "수화부"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "유선 헤드셋"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "유선 이어폰"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "BT-SCO"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "BT-A2DP"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB 헤드셋"
            AudioDeviceInfo.TYPE_BLE_HEADSET -> "BLE 헤드셋"
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> "BLE 스피커"
            else -> "기타(${info.type})"
        }
        val product = info.productName?.toString()?.trim().orEmpty()
        return if (product.isBlank() || product == type) type else "$type:$product"
    }

    // ----------------------------------------------------------- 5) bluetooth
    private fun checkBluetooth() {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = manager?.adapter
        if (adapter == null) {
            add(
                "bluetooth", "adapter", "Bluetooth 어댑터",
                CheckStatus.UNAVAILABLE, "이 기기에 Bluetooth 어댑터 없음",
                "E12·Q36·Watch4는 블루투스가 필요한 기기입니다"
            )
            checkSco()
            return
        }

        val needsConnect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        if (needsConnect && !granted(Manifest.permission.BLUETOOTH_CONNECT)) {
            add(
                "bluetooth", "adapter", "Bluetooth 활성",
                CheckStatus.NEEDS_PERMISSION, "BLUETOOTH_CONNECT 권한 필요",
                "Android 12(API 31) 이상은 '주변 기기' 권한이 있어야 켜짐/페어링 목록을 읽을 수 있습니다"
            )
            add(
                "bluetooth", "paired", "페어링된 기기",
                CheckStatus.NEEDS_PERMISSION, "BLUETOOTH_CONNECT 권한 필요",
                "권한 허용 후 E12·Q36 이름과 타입을 표시합니다"
            )
            checkSco()
            return
        }

        val enabled = try {
            adapter.isEnabled
        } catch (e: SecurityException) {
            add("bluetooth", "adapter", "Bluetooth 활성", CheckStatus.NEEDS_PERMISSION, "권한 거부", e.message ?: "")
            checkSco()
            return
        } catch (e: Exception) {
            add("bluetooth", "adapter", "Bluetooth 활성", CheckStatus.FAIL, "상태 조회 실패", "${e.javaClass.simpleName}: ${e.message}")
            checkSco()
            return
        }
        add(
            "bluetooth", "adapter", "Bluetooth 활성",
            if (enabled) CheckStatus.PASS else CheckStatus.FAIL,
            if (enabled) "켜짐" else "꺼짐",
            if (enabled) "상태=${adapter.state} · 이름=${safeAdapterName(adapter)}"
            else "설정에서 Bluetooth를 켜야 E12·Q36 헤드셋 마이크를 쓸 수 있습니다"
        )

        if (!enabled) {
            add(
                "bluetooth", "paired", "페어링된 기기",
                CheckStatus.UNAVAILABLE, "Bluetooth가 꺼져 조회하지 않음",
                "Bluetooth를 켠 뒤 다시 점검하세요"
            )
            checkSco()
            return
        }

        try {
            val bonded = adapter.bondedDevices.orEmpty()
            val described = bonded.mapNotNull { device -> describeDevice(device) }
            val types = mutableMapOf<String, Int>()
            bonded.forEach { device ->
                val key = deviceType(deviceTypeOf(device))
                types[key] = (types[key] ?: 0) + 1
            }
            add(
                "bluetooth", "paired", "페어링된 기기",
                CheckStatus.PASS,
                "${bonded.size}대" + if (bonded.isEmpty()) " (페어링 없음)" else "",
                if (described.isEmpty()) {
                    "페어링된 기기 없음 — E12·Q36을 먼저 폰과 페어링하세요"
                } else {
                    described.joinToString("\n") + "\n종류: " +
                        types.entries.joinToString(", ") { "${it.key} ${it.value}" }
                }
            )
        } catch (e: SecurityException) {
            add("bluetooth", "paired", "페어링된 기기", CheckStatus.NEEDS_PERMISSION, "BLUETOOTH_CONNECT 거부", e.message ?: "")
        } catch (e: Exception) {
            add("bluetooth", "paired", "페어링된 기기", CheckStatus.FAIL, "목록 조회 실패", "${e.javaClass.simpleName}: ${e.message}")
        }

        checkSco()
    }

    @Suppress("DEPRECATION")
    private fun checkSco() {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audio == null) {
            add("bluetooth", "sco", "SCO(헤드셋 통화 경로)", CheckStatus.UNAVAILABLE, "AudioManager 없음")
            return
        }
        try {
            val available = audio.isBluetoothScoAvailableOffCall
            add(
                "bluetooth", "sco", "SCO(헤드셋 통화 경로)",
                if (available) CheckStatus.PASS else CheckStatus.FAIL,
                "isBluetoothScoAvailableOffCall=$available · isBluetoothScoOn=${audio.isBluetoothScoOn}",
                if (available) "통화 중이 아니어도 헤드셋 마이크 경로(SCO)를 열 수 있습니다"
                else "SCO 경로를 열 수 없습니다 — Bluetooth를 켜고 헤드셋을 연결한 뒤 다시 점검하세요"
            )
        } catch (e: Exception) {
            add("bluetooth", "sco", "SCO(헤드셋 통화 경로)", CheckStatus.FAIL, "SCO 조회 실패", "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun safeAdapterName(adapter: BluetoothAdapter): String {
        // BLUETOOTH_CONNECT is checked here as well as at the caller: the adapter
        // name is one of the calls Android 12+ guards with that permission.
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        if (!allowed) return "권한 필요"
        return try {
            adapter.name ?: "?"
        } catch (e: Exception) {
            "?"
        }
    }

    private fun describeDevice(device: BluetoothDevice): String? = try {
        val name = device.name?.takeIf { it.isNotBlank() } ?: "(이름 없음)"
        val type = deviceType(device.type)
        val bond = when (device.bondState) {
            BluetoothDevice.BOND_BONDED -> "페어링됨"
            BluetoothDevice.BOND_BONDING -> "페어링 중"
            else -> "페어링 안 됨"
        }
        "· $name — $type · $bond · ${device.address}"
    } catch (e: SecurityException) {
        null
    }

    private fun deviceType(type: Int): String = when (type) {
        BluetoothDevice.DEVICE_TYPE_CLASSIC -> "CLASSIC"
        BluetoothDevice.DEVICE_TYPE_LE -> "LE"
        BluetoothDevice.DEVICE_TYPE_DUAL -> "DUAL"
        else -> "UNKNOWN"
    }

    private fun deviceTypeOf(device: BluetoothDevice): Int = try {
        device.type
    } catch (e: SecurityException) {
        BluetoothDevice.DEVICE_TYPE_UNKNOWN
    }

    // -------------------------------------------------------------- 6) camera
    private fun checkCamera() {
        val pm = context.packageManager
        val hasCamera = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        add(
            "camera", "feature", "카메라 하드웨어",
            if (hasCamera) CheckStatus.PASS else CheckStatus.UNAVAILABLE,
            if (hasCamera) "FEATURE_CAMERA_ANY 있음" else "카메라 없음",
            "사진 글자 읽기는 기기 카메라 앱으로 찍은 사진을 사용합니다"
        )

        if (!hasCamera) {
            add("camera", "camera_ids", "카메라 목록", CheckStatus.UNAVAILABLE, "카메라 하드웨어 없음")
        } else {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            if (manager == null) {
                add("camera", "camera_ids", "카메라 목록", CheckStatus.UNAVAILABLE, "CameraManager 없음")
            } else {
                try {
                    val ids = manager.getCameraIdList()
                    val described = ids.map { id ->
                        val facing = try {
                            when (manager.getCameraCharacteristics(id)
                                .get(CameraCharacteristics.LENS_FACING)) {
                                CameraCharacteristics.LENS_FACING_BACK -> "후면"
                                CameraCharacteristics.LENS_FACING_FRONT -> "전면"
                                CameraCharacteristics.LENS_FACING_EXTERNAL -> "외장"
                                else -> "방향 미확인"
                            }
                        } catch (e: Exception) {
                            "방향 미확인"
                        }
                        "id=$id($facing)"
                    }
                    add(
                        "camera", "camera_ids", "카메라 목록",
                        if (ids.isEmpty()) CheckStatus.FAIL else CheckStatus.PASS,
                        "${ids.size}대",
                        if (ids.isEmpty()) "getCameraIdList()가 빈 목록을 돌려줬습니다" else described.joinToString(", ")
                    )
                } catch (e: CameraAccessException) {
                    add(
                        "camera", "camera_ids", "카메라 목록",
                        CheckStatus.FAIL, "카메라 접근 오류 (reason=${e.reason})",
                        "다른 앱이 카메라를 점유 중이거나 카메라 서비스가 응답하지 않습니다"
                    )
                } catch (e: Exception) {
                    add("camera", "camera_ids", "카메라 목록", CheckStatus.FAIL, "목록 조회 실패", "${e.javaClass.simpleName}: ${e.message}")
                }
            }
        }

        // ML Kit Korean recognizer: create the real client and prove the model
        // ships inside the APK (no INTERNET permission, no first-run download).
        var recognizer: TextRecognizer? = null
        try {
            recognizer = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
            val modelPath = "mlkit-google-ocr-models/" +
                "taser_tflite_gocrkorean_and_latin_mbv2_aksara_layout_gcn_mobile_engine.binarypb"
            val bundled = try {
                context.assets.open(modelPath).use { it.read() != -1 }
            } catch (e: Exception) {
                false
            }
            add(
                "camera", "ocr", "한국어 OCR(ML Kit)",
                if (bundled) CheckStatus.PASS else CheckStatus.FAIL,
                if (bundled) "클라이언트 생성 성공 · 번들 모델 확인" else "클라이언트 생성됨 · 번들 모델 없음",
                "모델: $modelPath" + if (bundled) " (APK 자산, 오프라인)" else " — 첫 인식 때 네트워크가 필요할 수 있습니다"
            )
        } catch (e: Exception) {
            add("camera", "ocr", "한국어 OCR(ML Kit)", CheckStatus.FAIL, "클라이언트 생성 실패", "${e.javaClass.simpleName}: ${e.message}")
        } finally {
            try {
                recognizer?.close()
            } catch (e: Exception) {
                // already closed
            }
        }
    }

    // -------------------------------------------------------------- 7) sensors
    private fun checkSensors() {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        if (manager == null) {
            add("sensor", "count", "센서 개수", CheckStatus.UNAVAILABLE, "SensorManager 없음")
            return
        }
        val all = try {
            manager.getSensorList(Sensor.TYPE_ALL)
        } catch (e: Exception) {
            emptyList()
        }
        add(
            "sensor", "count", "센서 개수",
            if (all.isEmpty()) CheckStatus.FAIL else CheckStatus.PASS,
            "${all.size}개",
            all.take(10).joinToString(", ") { it.name }
        )
        listOf(
            Sensor.TYPE_ACCELEROMETER to "가속도",
            Sensor.TYPE_GYROSCOPE to "자이로",
            Sensor.TYPE_MAGNETIC_FIELD to "지자기",
            Sensor.TYPE_PROXIMITY to "근접",
            Sensor.TYPE_LIGHT to "조도",
            Sensor.TYPE_STEP_COUNTER to "만보계"
        ).forEach { (type, label) ->
            val sensor = try {
                manager.getDefaultSensor(type)
            } catch (e: Exception) {
                null
            }
            if (sensor == null) {
                add(
                    "sensor", "sensor_$type", "$label 센서",
                    CheckStatus.UNAVAILABLE, "미탑재",
                    "이 기기에는 ${label} 센서가 없습니다"
                )
            } else {
                add(
                    "sensor", "sensor_$type", "$label 센서",
                    CheckStatus.PASS, sensor.name,
                    "제조사=${sensor.vendor} · 최대범위=${sensor.maximumRange} · 전력=${sensor.power}mA"
                )
            }
        }
    }

    // ----------------------------------------------------------------- 8) apps
    private fun checkApps() {
        val governor = GovernorEngine(context.applicationContext)
        try {
            val allowed = governor.allowedAppCount()
            val blocked = governor.blockedAppCount()
            val blockedNames = governor.blockedApps().take(6)
            add(
                "apps", "index", "실행 가능 앱",
                if (allowed > 0) CheckStatus.PASS else CheckStatus.FAIL,
                "실행 가능 ${allowed}개 · 금융 앱 ${blocked}개 차단",
                if (allowed > 0) {
                    "QUERY_ALL_PACKAGES로 조회 · 금융 앱은 목록에서 제외" +
                        (if (blockedNames.isEmpty()) "" else " (${blockedNames.joinToString(", ")})")
                } else {
                    "실행 가능한 앱을 하나도 찾지 못했습니다 — 패키지 조회 권한/정책을 확인하세요"
                }
            )
        } catch (e: Exception) {
            add("apps", "index", "실행 가능 앱", CheckStatus.FAIL, "앱 조회 실패", "${e.javaClass.simpleName}: ${e.message}")
        }

        val bound = TechNoteAccessibilityService.isRunning()
        val enabledInSettings = try {
            val expected = ComponentName(context, TechNoteAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            enabled.split(':').any {
                it.equals(expected.flattenToString(), true) ||
                    it.equals(expected.flattenToShortString(), true)
            }
        } catch (e: Exception) {
            false
        }
        add(
            "apps", "accessibility", "접근성 서비스",
            if (bound) CheckStatus.PASS else CheckStatus.FAIL,
            when {
                bound -> "켜짐 · 연결됨"
                enabledInSettings -> "설정 켜짐 · 연결 대기"
                else -> "꺼짐"
            },
            when {
                bound -> "화면 읽기·버튼 누르기·스크롤·뒤로·홈이 동작합니다"
                enabledInSettings -> "설정에서는 켜져 있지만 바인딩되지 않았습니다 — 껐다 켜거나 앱을 다시 여세요"
                else -> "설정 > 접근성 > 설치된 서비스에서 '통합 로컬 AI 화면 읽기'를 켜세요"
            }
        )
    }

    private fun percent(part: Long, total: Long): Int =
        if (total <= 0) 0 else ((part * 100) / total).toInt()

    companion object {
        private const val MB = 1024L * 1024L
    }
}
