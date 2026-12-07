package com.technote.governor.step01

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * v0.2 single screen:
 *  - voice (Bluetooth mic) + text command input
 *  - one local brain: tasks / memories / today summary (assistant.db)
 *  - one app launcher: every installed non-financial app, discovered live
 *  - every result goes to Screen + Text + Korean TTS at the same time
 *  - a real STOP that cancels STT, TTS and Bluetooth SCO
 *  - SHA-256 evidence log for every command and decision
 */
class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var appCountText: TextView
    private lateinit var audioText: TextView
    private lateinit var commandInput: EditText
    private lateinit var sendButton: Button
    private lateinit var micButton: Button
    private lateinit var stopButton: Button
    private lateinit var resultTitle: TextView
    private lateinit var resultText: TextView
    private lateinit var allowlistText: TextView
    private lateinit var logText: TextView

    private lateinit var governor: GovernorEngine
    private lateinit var appController: AppController
    private lateinit var localBrain: LocalBrain
    private lateinit var evidence: EvidenceLogger
    private lateinit var bt: BluetoothAudioHelper
    private lateinit var tts: TtsSpeaker

    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var stopped = false
    private var onDeviceRecognizer = false
    private var lastResultClip: String = ""

    private val handler = Handler(Looper.getMainLooper())

    private val audioTick = object : Runnable {
        override fun run() {
            updateAudioText()
            handler.postDelayed(this, 2000L)
        }
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val audioOk = result[Manifest.permission.RECORD_AUDIO]
                ?: hasPermission(Manifest.permission.RECORD_AUDIO)
            resultText.text = if (audioOk) {
                "마이크 권한 승인됨 — '음성 입력'을 눌러 말하세요."
            } else {
                "마이크 권한이 거부되었습니다 — 화면의 텍스트 입력으로 명령하세요."
            }
            refreshStatus()
        }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            listening = false
            updateMicButton()
            bt.stopSco()
            if (stopped) return
            val msg = errorText(error)
            resultTitle.text = "음성인식 오류"
            resultText.text = "음성인식 오류: $msg (code=$error)\n\n텍스트 입력으로 같은 명령을 실행할 수 있습니다."
            evidence.record("VOICE", "", "FAIL", "", "STT 오류: $msg (code=$error)")
            refreshLogs()
        }

        override fun onResults(results: Bundle?) {
            listening = false
            updateMicButton()
            if (stopped) return
            val recognized = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            if (recognized.isEmpty()) {
                resultText.text = "인식된 문장이 없습니다. 다시 시도하세요."
                bt.stopSco()
                return
            }
            commandInput.setText(recognized)
            runCommand(recognized, "VOICE")
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim()
            if (!partial.isNullOrEmpty()) resultText.text = "인식 중: $partial"
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        appCountText = findViewById(R.id.appCountText)
        audioText = findViewById(R.id.audioText)
        commandInput = findViewById(R.id.commandInput)
        sendButton = findViewById(R.id.sendButton)
        micButton = findViewById(R.id.micButton)
        stopButton = findViewById(R.id.stopButton)
        resultTitle = findViewById(R.id.resultTitle)
        resultText = findViewById(R.id.resultText)
        allowlistText = findViewById(R.id.allowlistText)
        logText = findViewById(R.id.logText)

        governor = GovernorEngine(this)
        appController = AppController(applicationContext)
        localBrain = LocalBrain(this)
        evidence = EvidenceLogger(this)
        bt = BluetoothAudioHelper(this)
        tts = TtsSpeaker(this)

        bt.onStateChanged = { updateAudioText() }
        tts.onStatusChanged = { refreshStatus() }
        bt.start()
        tts.init()

        logText.text = "(기록 없음)"

        sendButton.setOnClickListener { onSend() }
        micButton.setOnClickListener { onMic() }
        stopButton.setOnClickListener { stopEverything("STOP 버튼") }
        findViewById<Button>(R.id.quickSummaryButton).setOnClickListener { runCommand("오늘 요약", "BUTTON") }
        findViewById<Button>(R.id.quickTaskButton).setOnClickListener { runCommand("할 일 목록", "BUTTON") }
        findViewById<Button>(R.id.quickHelpButton).setOnClickListener { runCommand("도움말", "BUTTON") }
        findViewById<Button>(R.id.copyResultButton).setOnClickListener { copyResult() }
        findViewById<Button>(R.id.appListButton).setOnClickListener { showAppList() }
        findViewById<Button>(R.id.refreshLogButton).setOnClickListener { refreshLogs() }
        findViewById<Button>(R.id.copyLogButton).setOnClickListener { copyLogToClipboard() }
        findViewById<Button>(R.id.clearLogButton).setOnClickListener { confirmClearLog() }

        commandInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                onSend()
                true
            } else {
                false
            }
        }

        requestPermissionsIfNeeded()
        refreshStatus()
        refreshCounters()
        updateAudioText()
        updateMicButton()
        refreshLogs()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshCounters()
        refreshLogs()
        handler.removeCallbacks(audioTick)
        handler.post(audioTick)
    }

    override fun onPause() {
        handler.removeCallbacks(audioTick)
        super.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopped = true
        handler.removeCallbacksAndMessages(null)
        try {
            recognizer?.cancel()
        } catch (e: Exception) {
            // recognizer already gone
        }
        try {
            recognizer?.destroy()
        } catch (e: Exception) {
            // recognizer already destroyed
        }
        recognizer = null
        tts.shutdown()
        bt.stopSco()
        bt.stopReceiver()
    }

    // ------------------------------------------------------------ user actions
    private fun onSend() {
        val text = commandInput.text.toString().trim()
        if (text.isEmpty()) {
            resultText.text = "명령이 비어 있습니다. 예: \"유튜브 켜줘\", \"할 일 추가 우유 사기\", \"오늘 요약\""
            return
        }
        runCommand(text, "TEXT")
    }

    private fun onMic() {
        if (listening) {
            listening = false
            try {
                recognizer?.cancel()
            } catch (e: Exception) {
                // nothing to cancel
            }
            bt.stopSco()
            updateMicButton()
            resultText.text = "음성 입력을 취소했습니다."
            return
        }
        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
            requestPermissionsIfNeeded()
            resultText.text = "마이크 권한을 먼저 허용해야 합니다."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            resultText.text = "이 기기에서 SpeechRecognizer를 사용할 수 없습니다. 텍스트 입력을 사용하세요."
            return
        }
        val engine = ensureRecognizer()
        if (engine == null) {
            resultText.text = "음성인식기를 만들지 못했습니다. 텍스트 입력을 사용하세요."
            return
        }
        stopped = false
        bt.startSco()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra("android.speech.extra.PREFER_OFFLINE", true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        listening = true
        updateMicButton()
        resultTitle.text = "음성 입력 대기 중"
        resultText.text = "블루투스 헤드셋 마이크 · 오프라인 인식 우선\n예: \"유튜브 켜줘\", \"할 일 목록\", \"오늘 요약\""
        try {
            engine.startListening(intent)
        } catch (e: Exception) {
            listening = false
            updateMicButton()
            val detail = e.message ?: ""
            resultText.text = "음성인식 시작 실패: ${e.javaClass.simpleName} $detail"
        }
    }

    // ---------------------------------------------------------------- routing
    private fun runCommand(raw: String, source: String) {
        val command = raw.trim()
        if (command.isEmpty()) return
        stopped = false

        // 1) Local assistant (tasks / memories / summary) — never launches anything.
        val brain = localBrain.handle(command, evidence.recent(5))
        if (brain != null) {
            evidence.record(stageOf(brain.kind), command, "ALLOW", brain.kind, "로컬 처리: ${brain.headline} / source=$source")
            present(brain.headline, brain.body, brain.spoken)
            refreshLogs()
            refreshCounters()
            return
        }

        // 2) Governor: launch an installed, non-financial app.
        val decision = governor.decide(command)
        when (decision.verdict) {
            Verdict.BLOCK -> {
                evidence.record("COMMAND", command, "BLOCK", decision.packageName, "${decision.reason} / source=$source")
                present(
                    "차단 — ${decision.reason}",
                    "금융·결제 관련 요청은 실행하지 않습니다.\n\n명령: \"$command\"\n사유: ${decision.reason}\n\n할 일·기억·요약은 그대로 사용할 수 있습니다.",
                    "차단되었습니다. ${decision.reason}"
                )
            }

            Verdict.FAIL -> {
                evidence.record("COMMAND", command, "FAIL", decision.packageName, "${decision.reason} / source=$source")
                present(
                    "실행하지 못했습니다",
                    "명령: \"$command\"\n사유: ${decision.reason}\n\n앱 실행은 \"앱 이름 + 열어/켜줘\"로 말하세요. 예: \"카톡 열어\", \"네이버 지도 실행\"",
                    "실행하지 못했습니다. ${decision.reason}"
                )
            }

            Verdict.ALLOW -> {
                val res = appController.launch(command, decision)
                val verdict = if (res.ok) "ALLOW" else "FAIL"
                evidence.record("COMMAND", command, verdict, decision.packageName, "${res.message} / source=$source")
                val label = decision.label.ifBlank { decision.packageName }
                if (res.ok) {
                    present(
                        "실행 — $label",
                        "앱을 실행했습니다.\n\n앱: $label\n패키지: ${decision.packageName}\n판정: ${decision.reason}\n명령: \"$command\"",
                        "$label 실행했습니다."
                    )
                } else {
                    present(
                        "실행 실패 — $label",
                        "앱 실행에 실패했습니다.\n\n이유: ${res.message}\n패키지: ${decision.packageName}",
                        "실행에 실패했습니다. ${res.message}"
                    )
                }
            }
        }
        refreshLogs()
    }

    private fun stageOf(kind: String): String = when (kind.substringBefore('_')) {
        "TASK" -> "TASK"
        "MEMORY" -> "MEMORY"
        "TODAY" -> "SUMMARY"
        "HELP" -> "HELP"
        else -> "BRAIN"
    }

    /** Screen + Text + Voice at the same time. */
    private fun present(title: String, body: String, spoken: String) {
        lastResultClip = "$title\n\n$body"
        resultTitle.text = title
        resultText.text = body
        val scoActive = bt.isScoConnected() || bt.isScoAudioOn()
        tts.speak(spoken, scoActive)   // Korean TTS via speaker / A2DP / SCO
        if (scoActive) {
            handler.postDelayed({
                if (!listening) bt.stopSco()
            }, 6000L)
        }
    }

    private fun copyResult() {
        if (lastResultClip.isBlank()) {
            resultText.text = "복사할 결과가 없습니다."
            return
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("local-ai-result", lastResultClip))
        resultTitle.text = "결과 복사됨"
        resultText.text = lastResultClip
    }

    private fun stopEverything(reason: String) {
        stopped = true
        listening = false
        try {
            recognizer?.cancel()
        } catch (e: Exception) {
            // nothing to cancel
        }
        tts.stop()
        bt.stopSco()
        updateMicButton()
        val command = commandInput.text.toString().trim()
        resultTitle.text = "STOP 완료"
        resultText.text = "음성인식 취소 · TTS 정지 · 블루투스 SCO 해제 (사유: $reason)"
        evidence.record("STOP", command, "BLOCK", "", "사용자 STOP: $reason")
        refreshLogs()
    }

    // -------------------------------------------------------------------- view
    private fun ensureRecognizer(): SpeechRecognizer? {
        var engine = recognizer
        if (engine == null) {
            engine = createRecognizer()
            engine?.setRecognitionListener(recognitionListener)
            recognizer = engine
        }
        return engine
    }

    /**
     * On Android 12+ try the fully on-device recognizer first (no network, no cloud),
     * and fall back to the default recognizer when the device has no offline model.
     */
    private fun createRecognizer(): SpeechRecognizer? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val onDevice = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
                onDeviceRecognizer = true
                return onDevice
            } catch (e: Exception) {
                onDeviceRecognizer = false
            }
        }
        onDeviceRecognizer = false
        return try {
            SpeechRecognizer.createSpeechRecognizer(this)
        } catch (e: Exception) {
            null
        }
    }

    private fun refreshStatus() {
        val stt = if (SpeechRecognizer.isRecognitionAvailable(this)) {
            "사용 가능 (오프라인 우선 요청)"
        } else {
            "이 기기에서 사용 불가"
        }
        val perms = StringBuilder()
        perms.append("RECORD_AUDIO=")
            .append(if (hasPermission(Manifest.permission.RECORD_AUDIO)) "허용" else "미허용")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.append(" · BLUETOOTH_CONNECT=")
                .append(if (hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) "허용" else "미허용")
        }
        val sttMode = when {
            onDeviceRecognizer -> "온디바이스 인식기 사용 중"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> "기본 인식기 (오프라인 우선 요청)"
            else -> "기본 인식기 (Android 11 이하)"
        }
        statusText.text = buildString {
            append("STT: ").append(stt)
            append(" / ").append(sttMode)
            append("\nTTS: ").append(tts.status)
            append("\n권한: ").append(perms)
            append("\n네트워크: 인터넷 권한 없음 (오프라인 전용)")
        }
    }

    private fun refreshCounters() {
        appCountText.text = buildString {
            append("실행 가능 앱 ").append(governor.allowedAppCount()).append("개")
            append(" · 금융 앱 ").append(governor.blockedAppCount()).append("개 차단")
            append("\n할 일 ").append(localBrain.pendingTaskCount()).append("개 남음")
            append(" · 기억 ").append(localBrain.memoryCount()).append("건")
        }
        allowlistText.text = buildString {
            append(governor.technologyNote())
            append("\n앱 실행은 \"이름 + 열어/켜줘\"로 말하면 됩니다. 금융 앱은 목록에서 제외되어 절대 실행되지 않습니다.")
        }
    }

    private fun showAppList() {
        governor.refreshIndex()
        val message = governor.appListText()
        AlertDialog.Builder(this)
            .setTitle("설치 앱 목록 (금융 앱 제외)")
            .setMessage(message)
            .setPositiveButton("닫기", null)
            .setNeutralButton("다시 검색") { _, _ -> showAppList() }
            .show()
        refreshCounters()
    }

    private fun updateAudioText() {
        audioText.text = buildString {
            append(bt.stateText())
            append("\n헤드셋: ").append(bt.bondedHeadsetNames())
        }
    }

    private fun updateMicButton() {
        micButton.text = if (listening) "듣는 중 — 취소" else "음성 입력"
    }

    private fun refreshLogs() {
        val records = evidence.recent(50)
        logText.text = if (records.isEmpty()) {
            "(기록 없음)"
        } else {
            records.joinToString("\n\n") { evidence.line(it) }
        }
    }

    private fun copyLogToClipboard() {
        val text = evidence.exportText(200)
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("governor-evidence", text))
        resultTitle.text = "로그 복사됨"
        resultText.text = "증거 로그 ${evidence.count()}건을 클립보드에 복사했습니다.\n파일: ${evidence.jsonlPath()}"
    }

    private fun confirmClearLog() {
        AlertDialog.Builder(this)
            .setTitle("증거 로그 삭제")
            .setMessage("SQLite 기록과 evidence_log.jsonl 파일을 모두 삭제합니다. 계속할까요?")
            .setNegativeButton("취소", null)
            .setPositiveButton("삭제") { _, _ ->
                evidence.clear()
                refreshLogs()
                resultText.text = "증거 로그를 삭제했습니다."
            }
            .show()
    }

    // --------------------------------------------------------------- utilities
    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun requestPermissionsIfNeeded() {
        val missing = mutableListOf<String>()
        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) missing.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
        ) {
            missing.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (missing.isNotEmpty()) {
            try {
                permissionLauncher.launch(missing.toTypedArray())
            } catch (e: Exception) {
                // launcher unavailable; the user can grant permissions in Settings
            }
        }
    }

    private fun errorText(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "오디오 오류"
        SpeechRecognizer.ERROR_CLIENT -> "클라이언트 오류"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "마이크 권한 없음"
        SpeechRecognizer.ERROR_NETWORK -> "네트워크 오류(오프라인 인식 미지원 기기)"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "네트워크 시간 초과"
        SpeechRecognizer.ERROR_NO_MATCH -> "일치하는 문장 없음"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "음성인식기 사용 중"
        SpeechRecognizer.ERROR_SERVER -> "서버 오류"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "말소리 없음(시간 초과)"
        10 -> "요청 과다"
        11 -> "서버 연결 끊김"
        12 -> "언어 미지원"
        13 -> "언어 데이터 없음"
        14 -> "인식 지원 확인 불가"
        else -> "알 수 없는 오류($code)"
    }
}
