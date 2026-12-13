package com.technote.governor.step01

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * v0.3 single screen with four real tabs (오늘 · 작업 · 기억 · 백업) on top of the
 * v0.2 core:
 *  - voice (Bluetooth mic) + text command input, STOP button
 *  - one local brain: tasks / memories / today summary (assistant.db)
 *  - one app launcher: every installed non-financial app, discovered live
 *  - screen + text + Korean TTS at the same time
 *  - SHA-256 evidence log for every command and decision
 *
 * v0.3 adds:
 *  - offline photo/camera Korean OCR (ML Kit bundled model, no INTERNET permission)
 *    with 1-tap "기억에 저장"
 *  - 1-tap 완료 task list, searchable memory list with copy/delete
 *  - whole backup to one JSON file + SHA-256 verification + share/save
 */
class MainActivity : AppCompatActivity() {

    // ------------------------------------------------------------------- views
    private lateinit var statusText: TextView
    private lateinit var appCountText: TextView
    private lateinit var commandInput: EditText
    private lateinit var sendButton: Button
    private lateinit var micButton: Button
    private lateinit var stopButton: Button
    private lateinit var resultTitle: TextView
    private lateinit var resultText: TextView
    private lateinit var allowlistText: TextView

    private lateinit var tabTodayButton: Button
    private lateinit var tabWorkButton: Button
    private lateinit var tabMemoryButton: Button
    private lateinit var tabBackupButton: Button

    private lateinit var sectionToday: View
    private lateinit var sectionWork: View
    private lateinit var sectionMemory: View
    private lateinit var sectionBackup: View

    private lateinit var todaySummaryText: TextView
    private lateinit var ocrImage: ImageView
    private lateinit var ocrText: TextView
    private lateinit var saveOcrMemoryButton: Button

    private lateinit var newTaskInput: EditText
    private lateinit var workSummaryText: TextView
    private lateinit var tasksContainer: LinearLayout

    private lateinit var memorySearchInput: EditText
    private lateinit var memorySummaryText: TextView
    private lateinit var memoriesContainer: LinearLayout
    private lateinit var newMemoryInput: EditText

    private lateinit var backupStatusText: TextView
    private lateinit var logText: TextView
    private lateinit var accessibilityStatusText: TextView

    private lateinit var runHwCheckButton: Button
    private lateinit var hwCheckText: TextView
    private lateinit var copyHwReportButton: Button
    private lateinit var exportHwReportButton: Button

    // v0.6 현장 탭 · 루틴 탭
    private lateinit var tabFieldButton: Button
    private lateinit var tabRoutineButton: Button
    private lateinit var sectionField: View
    private lateinit var sectionRoutine: View
    private lateinit var reportInput: EditText
    private lateinit var reportText: TextView
    private lateinit var reportHeaderText: TextView
    private lateinit var codeInput: EditText
    private lateinit var codeResultText: TextView
    private lateinit var routineSummaryText: TextView
    private lateinit var routinesContainer: LinearLayout
    private lateinit var newRoutineInput: EditText
    private lateinit var routineItemsInput: EditText
    private lateinit var briefingText: TextView

    // v0.7 VoiceOS HUD (말로만 쓰는 화면 · 큰 글씨 자막)
    private lateinit var hudStatusText: TextView
    private lateinit var hudEngineText: TextView
    private lateinit var hudHeardText: TextView
    private lateinit var hudResultText: TextView
    private lateinit var hudNextText: TextView
    private lateinit var hudMicButton: Button
    private lateinit var hudStopButton: Button
    private lateinit var hudTtsButton: Button
    private lateinit var hudModeButton: Button
    private lateinit var mainContent: View

    // ----------------------------------------------------------------- objects
    private lateinit var governor: GovernorEngine
    private lateinit var appController: AppController
    private lateinit var localBrain: LocalBrain
    private lateinit var evidence: EvidenceLogger
    private lateinit var bt: BluetoothAudioHelper
    private lateinit var tts: TtsSpeaker
    private lateinit var backupManager: BackupManager
    private lateinit var lifeOs: LifeAssistantEngine

    /** v0.7 폰 내장 한국어 인식 (Vosk + 내장 모델). 준비되지 않으면 구글 음성인식이 폴백. */
    private lateinit var voice: VoskSpeechEngine

    /** v0.7 음성 루프 상태(대기/듣는 중/실행 중/완료/중단) — 화면과 음성이 같은 값을 본다. */
    private val voiceLoop = VoiceLoop()

    /** v0.6 safety state machine; STOP interrupts TTS / chain / accessibility. */
    private val stateMachine = GovernorStateMachine { reason -> interruptEverything(reason) }

    private val ocrClient: TextRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }
    private val imageExecutor = Executors.newSingleThreadExecutor()
    private val hwExecutor = Executors.newSingleThreadExecutor()

    // ------------------------------------------------------------------- state
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var stopped = false
    private var onDeviceRecognizer = false
    private var lastResultClip: String = ""
    private var lastOcrText: String = ""
    private var currentTab = 0
    private var currentMemoryKeyword = ""
    private var cameraUri: Uri? = null
    private var pendingBackupJson: String? = null
    private var lastHwReport: HardwareReport? = null

    // v0.6 상태
    private var lastReport: FiveLineReport? = null
    private var chainTail: List<String> = emptyList()
    private var chainTailSource: String = ""
    private var awaitingUserInput = false
    private var chainSummary = "증거 체인: 무결성 검사 전"
    private var pendingHwJson: String? = null
    private var hwRunning = false

    // v0.7 음성 중심 상태
    private var ttsEnabled = true
    private var hudExpanded = false
    private var nextActionHint = ""

    private val handler = Handler(Looper.getMainLooper())

    private val audioTick = object : Runnable {
        override fun run() {
            updateAudioText()
            handler.postDelayed(this, 2000L)
        }
    }

    // --------------------------------------------------------------- launchers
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

    private val galleryLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri == null) {
                resultText.text = "사진 선택을 취소했습니다."
                chainTail = emptyList()
                awaitingUserInput = false
                return@registerForActivityResult
            }
            readImage(uri, "갤러리")
        }

    private val takePictureLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            val uri = cameraUri
            if (!ok || uri == null) {
                resultText.text = "카메라 촬영을 취소했습니다."
                chainTail = emptyList()
                awaitingUserInput = false
                return@registerForActivityResult
            }
            readImage(uri, "카메라")
        }

    private val createBackupDocLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val json = pendingBackupJson
            if (uri == null || json == null) {
                backupStatusText.append("\n\n저장 위치 선택을 취소했습니다 — 앱 폴더의 백업 파일은 그대로 있습니다.")
                return@registerForActivityResult
            }
            val ok = backupManager.writeToUri(uri, json)
            val message = if (ok) {
                "문서 폴더에 백업 사본을 저장했습니다.\n위치: $uri"
            } else {
                "선택한 위치에 저장하지 못했습니다 — 앱 폴더의 백업 파일과 공유 버튼을 사용하세요."
            }
            backupStatusText.append("\n\n$message")
            evidence.record("BACKUP", "백업 문서 저장", if (ok) "ALLOW" else "FAIL", "", message)
            refreshLogs()
        }

    /**
     * v0.5: writes the `technote-hwcheck/1` JSON where the user points, then reads
     * the written bytes back and compares SHA-256 with the generated document.
     */
    private val createHwDocLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val json = pendingHwJson
            if (uri == null || json == null) {
                resultTitle.text = "JSON 내보내기 취소"
                resultText.text = "저장 위치 선택을 취소했습니다. 앱 폴더에 만든 리포트 파일은 그대로 있습니다."
                return@registerForActivityResult
            }
            val expected = HardwareReport.sha256Hex(json)
            val written = try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                true
            } catch (e: Exception) {
                false
            }
            val readBack = if (written) readUriText(uri) else null
            val actual = readBack?.let { HardwareReport.sha256Hex(it) }
            val match = actual != null && actual == expected
            val body = buildString {
                append("점검 리포트를 JSON(").append(HardwareReport.SCHEMA).append(")으로 내보냈습니다.\n\n")
                append("위치: ").append(uri).append("\n")
                append("크기: ").append(json.toByteArray(Charsets.UTF_8).size).append(" bytes\n")
                append("SHA-256(생성): ").append(expected).append("\n")
                append("SHA-256(다시 읽음): ").append(actual ?: "읽지 못함").append("\n")
                append("일치: ").append(if (match) "예" else "아니오")
            }
            lastResultClip = body
            resultTitle.text = if (match) "JSON 내보내기 완료 · SHA-256 일치" else "JSON 내보내기 확인 필요"
            resultText.text = body
            evidence.record(
                "HWCHECK", "점검 리포트 JSON 내보내기",
                if (match) "ALLOW" else "FAIL", "",
                "${HardwareReport.suggestedFileName(lastHwReport?.exportedAt ?: "")} · $expected"
            )
            refreshLogs()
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
            voiceLoop.notHeard("음성인식 오류: $msg — 🎤 말하기를 다시 누르거나 글로 입력하세요.")
            updateHud()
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
            if (!partial.isNullOrEmpty()) {
                resultText.text = "인식 중: $partial"
                voiceLoop.updatePartial(partial)
                updateHud()
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    // ------------------------------------------------------------------ create
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        appCountText = findViewById(R.id.appCountText)
        commandInput = findViewById(R.id.commandInput)
        sendButton = findViewById(R.id.sendButton)
        micButton = findViewById(R.id.micButton)
        stopButton = findViewById(R.id.stopButton)
        resultTitle = findViewById(R.id.resultTitle)
        resultText = findViewById(R.id.resultText)
        allowlistText = findViewById(R.id.allowlistText)

        tabTodayButton = findViewById(R.id.tabTodayButton)
        tabWorkButton = findViewById(R.id.tabWorkButton)
        tabMemoryButton = findViewById(R.id.tabMemoryButton)
        tabBackupButton = findViewById(R.id.tabBackupButton)
        sectionToday = findViewById(R.id.sectionToday)
        sectionWork = findViewById(R.id.sectionWork)
        sectionMemory = findViewById(R.id.sectionMemory)
        sectionBackup = findViewById(R.id.sectionBackup)

        todaySummaryText = findViewById(R.id.todaySummaryText)
        ocrImage = findViewById(R.id.ocrImage)
        ocrText = findViewById(R.id.ocrText)
        saveOcrMemoryButton = findViewById(R.id.saveOcrMemoryButton)

        newTaskInput = findViewById(R.id.newTaskInput)
        workSummaryText = findViewById(R.id.workSummaryText)
        tasksContainer = findViewById(R.id.tasksContainer)

        memorySearchInput = findViewById(R.id.memorySearchInput)
        memorySummaryText = findViewById(R.id.memorySummaryText)
        memoriesContainer = findViewById(R.id.memoriesContainer)
        newMemoryInput = findViewById(R.id.newMemoryInput)

        backupStatusText = findViewById(R.id.backupStatusText)
        logText = findViewById(R.id.logText)
        accessibilityStatusText = findViewById(R.id.accessibilityStatusText)

        runHwCheckButton = findViewById(R.id.runHwCheckButton)
        hwCheckText = findViewById(R.id.hwCheckText)
        copyHwReportButton = findViewById(R.id.copyHwReportButton)
        exportHwReportButton = findViewById(R.id.exportHwReportButton)

        tabFieldButton = findViewById(R.id.tabFieldButton)
        tabRoutineButton = findViewById(R.id.tabRoutineButton)
        sectionField = findViewById(R.id.sectionField)
        sectionRoutine = findViewById(R.id.sectionRoutine)
        reportInput = findViewById(R.id.reportInput)
        reportText = findViewById(R.id.reportText)
        reportHeaderText = findViewById(R.id.reportHeaderText)
        codeInput = findViewById(R.id.codeInput)
        codeResultText = findViewById(R.id.codeResultText)
        routineSummaryText = findViewById(R.id.routineSummaryText)
        routinesContainer = findViewById(R.id.routinesContainer)
        newRoutineInput = findViewById(R.id.newRoutineInput)
        routineItemsInput = findViewById(R.id.routineItemsInput)
        briefingText = findViewById(R.id.briefingText)

        hudStatusText = findViewById(R.id.hudStatusText)
        hudEngineText = findViewById(R.id.hudEngineText)
        hudHeardText = findViewById(R.id.hudHeardText)
        hudResultText = findViewById(R.id.hudResultText)
        hudNextText = findViewById(R.id.hudNextText)
        hudMicButton = findViewById(R.id.hudMicButton)
        hudStopButton = findViewById(R.id.hudStopButton)
        hudTtsButton = findViewById(R.id.hudTtsButton)
        hudModeButton = findViewById(R.id.hudModeButton)
        mainContent = findViewById(R.id.mainContent)

        governor = GovernorEngine(this)
        appController = AppController(applicationContext)
        localBrain = LocalBrain(this)
        evidence = EvidenceLogger(this)
        bt = BluetoothAudioHelper(this)
        tts = TtsSpeaker(this)
        backupManager = BackupManager(this)
        lifeOs = LifeAssistantEngine(this)

        bt.onStateChanged = { updateAudioText() }
        tts.onStatusChanged = { refreshStatus() }
        bt.start()
        tts.init()

        // v0.7: 음성 안내 토글 값은 기기에 남긴다.
        ttsEnabled = getSharedPreferences(PREFS_VOICE, Context.MODE_PRIVATE)
            .getBoolean(KEY_TTS_ENABLED, true)
        voice = VoskSpeechEngine(applicationContext)
        voice.onStatus = { _, _ -> runOnUiThread { updateHud() } }
        voice.onPartial = { text -> runOnUiThread { voiceLoop.updatePartial(text); updateHud() } }
        voice.onResult = { text -> runOnUiThread { onVoiceResult(text) } }
        voice.onError = { message -> runOnUiThread { onVoiceError(message) } }
        voice.prepareAsync()

        hudMicButton.setOnClickListener { onHudMic() }
        hudStopButton.setOnClickListener {
            voice.cancel()
            stopEverything("STOP 버튼 (음성 화면)")
        }
        hudTtsButton.setOnClickListener { toggleTts() }
        hudModeButton.setOnClickListener { setHudExpanded(!hudExpanded) }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (hudExpanded) {
                    setHudExpanded(false)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
        updateHud()

        logText.text = "(기록 없음)"

        sendButton.setOnClickListener { onSend() }
        micButton.setOnClickListener { onMic() }
        stopButton.setOnClickListener { stopEverything("STOP 버튼") }
        findViewById<Button>(R.id.quickSummaryButton).setOnClickListener { runCommand("오늘 요약", "BUTTON") }
        findViewById<Button>(R.id.quickTaskButton).setOnClickListener { runCommand("할 일 목록", "BUTTON") }
        findViewById<Button>(R.id.quickHelpButton).setOnClickListener { runCommand("도움말", "BUTTON") }
        findViewById<Button>(R.id.copyResultButton).setOnClickListener { copyResult() }

        tabTodayButton.setOnClickListener { selectTab(0) }
        tabWorkButton.setOnClickListener { selectTab(1) }
        tabMemoryButton.setOnClickListener { selectTab(2) }
        tabBackupButton.setOnClickListener { selectTab(3) }

        // 오늘
        findViewById<Button>(R.id.refreshSummaryButton).setOnClickListener { refreshTodayTab() }
        findViewById<Button>(R.id.photoGalleryButton).setOnClickListener { pickFromGallery("버튼") }
        findViewById<Button>(R.id.photoCameraButton).setOnClickListener { takePhoto("버튼") }
        saveOcrMemoryButton.setOnClickListener { saveOcrToMemory() }
        findViewById<Button>(R.id.accessibilitySettingsButton).setOnClickListener { openAccessibilitySettings() }
        findViewById<Button>(R.id.readScreenButton).setOnClickListener { runCommand("화면 읽어줘", "BUTTON") }
        findViewById<Button>(R.id.copyOcrButton).setOnClickListener { copyOcr() }
        findViewById<Button>(R.id.appListButton).setOnClickListener { showAppList() }
        findViewById<Button>(R.id.rescanAppsButton).setOnClickListener { rescanApps() }

        // 하드웨어 자가점검 (v0.5)
        runHwCheckButton.setOnClickListener { runHardwareCheck("버튼") }
        copyHwReportButton.setOnClickListener { copyHwReport() }
        exportHwReportButton.setOnClickListener { exportHwReport() }

        // 작업
        findViewById<Button>(R.id.addTaskButton).setOnClickListener { onAddTask() }
        newTaskInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                onAddTask(); true
            } else {
                false
            }
        }

        // 기억
        findViewById<Button>(R.id.searchMemoryButton).setOnClickListener {
            refreshMemories(memorySearchInput.text.toString().trim())
        }
        findViewById<Button>(R.id.allMemoryButton).setOnClickListener {
            memorySearchInput.setText("")
            refreshMemories("")
        }
        findViewById<Button>(R.id.addMemoryButton).setOnClickListener { onAddMemory() }
        memorySearchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                refreshMemories(memorySearchInput.text.toString().trim()); true
            } else {
                false
            }
        }

        // 백업
        findViewById<Button>(R.id.exportBackupButton).setOnClickListener { exportBackup() }
        findViewById<Button>(R.id.shareBackupButton).setOnClickListener { shareBackup() }
        findViewById<Button>(R.id.verifyBackupButton).setOnClickListener { verifyBackup() }
        findViewById<Button>(R.id.refreshLogButton).setOnClickListener { refreshLogs() }
        findViewById<Button>(R.id.verifyLogButton).setOnClickListener { verifyEvidenceLog() }
        findViewById<Button>(R.id.copyLogButton).setOnClickListener { copyLogToClipboard() }
        findViewById<Button>(R.id.clearLogButton).setOnClickListener { confirmClearLog() }

        // 현장 (v0.6)
        tabFieldButton.setOnClickListener { selectTab(4) }
        tabRoutineButton.setOnClickListener { selectTab(5) }
        findViewById<Button>(R.id.makeReportButton).setOnClickListener { makeReportFromInput() }
        findViewById<Button>(R.id.reportFromPhotoButton).setOnClickListener {
            runCommand("사진 읽고 5줄 정리", "BUTTON")
        }
        findViewById<Button>(R.id.copyReportButton).setOnClickListener { copyReport() }
        findViewById<Button>(R.id.saveReportMemoryButton).setOnClickListener { saveReportToMemory() }
        findViewById<Button>(R.id.speakReportButton).setOnClickListener { speakReport() }
        findViewById<Button>(R.id.lookupCodeButton).setOnClickListener { lookupCode(codeInput.text.toString()) }
        findViewById<Button>(R.id.codeListButton).setOnClickListener { showCodeList() }
        codeInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                lookupCode(codeInput.text.toString()); true
            } else {
                false
            }
        }

        // 루틴 (v0.6)
        findViewById<Button>(R.id.briefingButton).setOnClickListener {
            runCommand("오늘 브리핑해줘", "BUTTON")
        }
        findViewById<Button>(R.id.addRoutineButton).setOnClickListener { onAddRoutine() }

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
        refreshAccessibilityStatus()
        refreshCounters()
        updateAudioText()
        updateMicButton()
        refreshLogs()
        refreshRoutines()
        refreshStateLine()
        selectTab(savedInstanceState?.getInt(KEY_TAB) ?: 0)
        updateBackupStatusFromDisk()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_TAB, currentTab)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshAccessibilityStatus()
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
        try {
            ocrClient.close()
        } catch (e: Exception) {
            // OCR client already closed
        }
        imageExecutor.shutdown()
        hwExecutor.shutdown()
        voice.release()
        tts.shutdown()
        bt.stopSco()
        bt.stopReceiver()
    }

    // ------------------------------------------------------------ user actions
    private fun onSend() {
        val text = commandInput.text.toString().trim()
        if (text.isEmpty()) {
            resultText.text = "명령이 비어 있습니다. 예: \"사진 읽기\", \"유튜브 켜줘\", \"할 일 추가 우유 사기\", \"오늘 요약\""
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
        resultText.text = "블루투스 헤드셋 마이크 · 오프라인 인식 우선\n예: \"사진 읽기\", \"유튜브 켜줘\", \"할 일 목록\", \"오늘 요약\""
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
    /**
     * One spoken sentence can carry several steps (v0.4 "연쇄 실행"):
     *   "유튜브 열어 그리고 화면 읽어줘"  → launch, wait for the new screen, read it
     *   "아래로 내려줘 그리고 확인 눌러줘" → scroll, then press
     * Every step goes through the same routing and evidence log as a single command.
     */
    private fun runCommand(raw: String, source: String) {
        var command = raw.trim()
        if (command.isEmpty()) return

        // v0.6 STOP words: "멈춰/취소/중단" stop TTS, the chain and screen actions now.
        if (StopWords.isStop(command)) {
            stopEverything("말로 STOP: \"$command\"")
            return
        }

        // v0.7 입으로만 쓰는 명령: 지금 뭐야 / 다시 말해줘 / 오늘 뭐해 / 자막 크게.
        // 기존 라우터가 모르는 말만 여기서 받고, 나머지는 그대로 흘려보낸다.
        val intent = VoiceCommandMatcher.match(command)
        val canonical = if (intent is VoiceIntent.Run) intent.command else command
        voiceLoop.heard(canonical)
        updateHud()
        if (intent != null) {
            evidence.record(
                "VOICE", command, "ALLOW", VoiceCommandMatcher.canonical(intent),
                "v0.7 음성 명령 / source=$source"
            )
            when (intent) {
                VoiceIntent.Repeat -> {
                    repeatLast()
                    return
                }

                VoiceIntent.Status -> {
                    speakStatus()
                    return
                }

                VoiceIntent.HudFull -> {
                    setHudExpanded(true)
                    present(
                        "자막만 크게",
                        "큰 글씨 자막만 남겼습니다. 말로 계속 쓰면 됩니다.\n되돌리려면 \"화면 원래대로\"라고 말하세요.",
                        "자막만 크게 보여 드립니다."
                    )
                    return
                }

                VoiceIntent.HudCompact -> {
                    setHudExpanded(false)
                    present("전체 화면", "원래 화면으로 돌아왔습니다.", "원래 화면으로 돌아왔습니다.")
                    return
                }

                is VoiceIntent.Run -> command = intent.command
            }
        }

        stopped = false
        awaitingUserInput = false
        chainTail = emptyList()
        TechNoteAccessibilityService.instance()?.resume()
        stateMachine.reset()
        stateMachine.begin()
        refreshStateLine()

        val steps = CommandChain.split(command)
        if (steps.size > 1) {
            runChain(steps, source)
            return
        }
        runSingle(command, source)
        finishStep()
    }

    /** LOCKED → EVIDENCE → VALIDATE → IDLE for the step that just ran. */
    private fun finishStep() {
        if (!stateMachine.isActive) return
        stateMachine.markEvidence()
        stateMachine.validate(true)
        stateMachine.complete()
        refreshStateLine()
    }

    private fun runChain(steps: List<String>, source: String) {
        val generation = stateMachine.generation
        evidence.record(
            "CHAIN", steps.joinToString(" → "), "ALLOW", "",
            "연쇄 ${steps.size}단계 (최대 ${CommandChain.MAX_STEPS}) / source=$source"
        )
        refreshLogs()
        executeChainStep(steps, 0, source, generation)
    }

    /**
     * Runs one chain step and schedules the next. A STOP bumps the state-machine
     * generation, so a step already queued with the old generation does nothing.
     * A photo step waits for the user (picker) and keeps the rest of the chain
     * in [chainTail] until the OCR text is back.
     */
    private fun executeChainStep(steps: List<String>, index: Int, source: String, generation: Long) {
        if (stateMachine.generation != generation || stateMachine.isStopped || stopped) {
            evidence.record("CHAIN", "", "BLOCK", "", "STOP으로 연쇄 중단 (세대 $generation)")
            refreshLogs()
            return
        }
        if (index >= steps.size) {
            finishStep()
            return
        }
        val current = steps[index]
        awaitingUserInput = false
        runSingle(current, source)

        if (awaitingUserInput) {
            val tail = steps.drop(index + 1)
            if (tail.isNotEmpty()) {
                chainTail = tail
                chainTailSource = source
                evidence.record(
                    "CHAIN", current, "ALLOW", "",
                    "사용자 선택 대기 — 남은 ${tail.size}단계 보류: ${tail.joinToString(" → ")}"
                )
                refreshLogs()
            }
            finishStep()
            return
        }

        finishStep()
        if (index + 1 < steps.size) {
            handler.postDelayed({
                executeChainStep(steps, index + 1, source, generation)
            }, 3500L)
        }
    }

    private fun runSingle(raw: String, source: String) {
        val command = raw.trim()
        if (command.isEmpty()) return
        stopped = false
        awaitingUserInput = false

        // 0-0) v0.9: "음성 비서" / "피클 돌아가" — back to the hands-free screen.
        if (VoiceAssistant.isVoiceScreenCommand(command)) {
            evidence.record("ASSIST", command, "ALLOW", "", "음성 비서 화면으로 복귀 / source=$source")
            refreshLogs()
            present("음성 비서로 돌아갑니다", "말로만 쓰는 화면을 엽니다.", "음성 비서 화면을 엽니다.")
            handler.postDelayed({
                try {
                    startActivity(Intent(this, SimpleVoiceActivity::class.java))
                } catch (t: Throwable) {
                    // the voice screen is the launcher activity; it is always there
                }
            }, 800)
            return
        }

        // 0) v0.4 accessibility control: read screen / press / scroll / back / home.
        val control = ControlCommandParser.parse(command)
        if (control != null) {
            handleControl(control, command, source)
            return
        }

        // 0-1) v0.5 hardware self-check (button and voice both land here).
        if (HardwareCommand.matches(command)) {
            evidence.record("HWCHECK", command, "ALLOW", "", "명령으로 하드웨어 점검 / source=$source")
            refreshLogs()
            selectTab(0)
            runHardwareCheck("명령")
            return
        }

        // 0-2) v0.3 field commands: photo OCR and backup.
        val field = FieldCommandParser.parse(command)
        if (field != null) {
            when (field) {
                is FieldAction.Photo -> {
                    evidence.record(
                        "OCR", command, "ALLOW", "",
                        "명령으로 사진 글자 읽기 요청 (${field.source}) / source=$source"
                    )
                    refreshLogs()
                    selectTab(0)
                    awaitingUserInput = true
                    when (field.source) {
                        PhotoSource.GALLERY -> pickFromGallery("명령")
                        PhotoSource.CAMERA -> takePhoto("명령")
                        PhotoSource.ASK -> askPhotoSource()
                    }
                }

                FieldAction.Backup -> {
                    evidence.record("BACKUP", command, "ALLOW", "", "명령으로 전체 백업 요청 / source=$source")
                    refreshLogs()
                    selectTab(3)
                    exportBackup()
                }
            }
            return
        }

        // 0-3) v0.6 루틴·오늘 브리핑 (생활 루틴은 기기 안에서만 처리).
        val life = lifeOs.handle(command, localBrain, evidence.recent(5))
        if (life != null) {
            evidence.record(
                stageOf(life.kind), command, "ALLOW", life.kind,
                "로컬 처리: ${life.headline} / source=$source"
            )
            present(life.headline, life.body, life.spoken)
            when (life.kind.substringBefore('_')) {
                "ROUTINE" -> {
                    selectTab(5)
                    refreshRoutines()
                }
                "BRIEFING" -> {
                    briefingText.text = life.body
                    selectTab(5)
                }
                else -> Unit
            }
            refreshLogs()
            refreshCounters()
            return
        }

        // 0-4) v0.6 5줄 현장 보고서 (OCR 글자·직접 입력 → 5줄 + 복사 + 기억 + 음성).
        if (FieldReportCommand.matches(command)) {
            val input = reportSourceText(preferOcr = true)
            if (input.isBlank()) {
                selectTab(4)
                present(
                    "5줄 보고서 — 글자 필요",
                    "보고서로 정리할 글자가 없습니다.\n\n" +
                        "· 현장 탭에 명판·에러코드 글자를 붙여넣고 \"5줄 보고서 만들기\"를 누르세요.\n" +
                        "· 또는 \"사진 읽고 5줄 정리\"라고 말하세요.",
                    "먼저 사진을 읽거나 글자를 붙여넣어 주세요."
                )
                return
            }
            makeAndShowReport(
                input,
                FieldReportCommand.memoOf(command),
                FieldReportCommand.wantsMemory(command),
                "명령"
            )
            return
        }

        // 0-5) v0.6 LG 오류코드 조회 (오프라인 사전 27종).
        val codeQuery = LgCodeCommand.parse(command)
        if (codeQuery is LgCodeQuery.Lookup) {
            showCodeEntry(codeQuery.entry, command, source)
            return
        }
        if (codeQuery is LgCodeQuery.ListAll) {
            val list = LgErrorDictionary.summaryText()
            codeResultText.text = list
            evidence.record("FIELD", command, "ALLOW", "", "오류코드 사전 목록 ${LgErrorDictionary.size()}종")
            selectTab(4)
            present(
                "LG 오류코드 사전 ${LgErrorDictionary.size()}종",
                list,
                "오류코드 사전 ${LgErrorDictionary.size()}종을 화면에 보여 줍니다."
            )
            refreshLogs()
            return
        }

        // 1) Local assistant (tasks / memories / summary) — never launches anything.
        val brain = localBrain.handle(command, evidence.recent(5))
        if (brain != null) {
            evidence.record(stageOf(brain.kind), command, "ALLOW", brain.kind, "로컬 처리: ${brain.headline} / source=$source")
            present(brain.headline, brain.body, brain.spoken)
            when (brain.kind.substringBefore('_')) {
                "TASK" -> selectTab(1)
                "MEMORY" -> selectTab(2)
                "TODAY" -> selectTab(0)
                else -> Unit
            }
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

    // -------------------------------------------------- accessibility control
    private fun handleControl(action: ControlCommand, command: String, source: String) {
        val service = TechNoteAccessibilityService.instance()
        if (service == null) {
            val enabled = isAccessibilityServiceEnabled()
            val notBound = if (enabled) {
                ControlResult(
                    false,
                    "접근성 서비스 연결 대기 중",
                    "설정에서는 켜져 있지만 아직 이 앱에 연결되지 않았습니다.\n\n" +
                        "· 접근성 설정에서 '통합 로컬 AI 화면 읽기'를 껐다가 다시 켜 보세요.\n" +
                        "· 또는 이 앱을 완전히 닫았다가 다시 열어 주세요.\n\n" +
                        "연결되면 \"화면 읽어줘\"가 바로 동작합니다.",
                    "접근성 서비스가 아직 연결되지 않았습니다. 설정에서 껐다 켜 주세요."
                )
            } else {
                ControlResult.inactive()
            }
            evidence.record(
                "CONTROL", command, "FAIL", "",
                (if (enabled) "접근성 설정 켜짐 · 서비스 미바인딩" else "접근성 서비스 미활성") + " / source=$source"
            )
            present(notBound.title, notBound.body, notBound.spoken)
            refreshAccessibilityStatus()
            refreshLogs()
            selectTab(0)
            return
        }
        val result = when (action) {
            ControlCommand.ReadScreen -> service.readScreen()
            is ControlCommand.Click -> service.click(action.target)
            ControlCommand.ScrollDown -> service.scroll(true)
            ControlCommand.ScrollUp -> service.scroll(false)
            ControlCommand.Back -> service.back()
            ControlCommand.Home -> service.home()
        }
        evidence.record(
            "CONTROL", command, result.verdict, result.packageName,
            "${result.title} / source=$source"
        )
        present(result.title, result.body, result.spoken)
        refreshAccessibilityStatus()
        refreshLogs()
    }

    /** True when the service is bound, or at least switched on in system settings. */
    private fun isAccessibilityServiceEnabled(): Boolean {
        if (TechNoteAccessibilityService.isRunning()) return true
        val expected = ComponentName(this, TechNoteAccessibilityService::class.java)
        val enabled = try {
            Settings.Secure.getString(
                contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
        } catch (e: Exception) {
            ""
        }
        return enabled.split(':').any {
            it.equals(expected.flattenToString(), true) ||
                it.equals(expected.flattenToShortString(), true)
        }
    }

    private fun refreshAccessibilityStatus() {
        val bound = TechNoteAccessibilityService.isRunning()
        val enabled = isAccessibilityServiceEnabled()
        accessibilityStatusText.text = when {
            bound -> "켜짐 · 연결됨 — 말로 화면 읽기·버튼 누르기·스크롤·뒤로·홈을 합니다.\n" +
                "금융 앱 화면에서는 읽지도, 누르지도, 넘기지도 않습니다."
            enabled -> "설정에서 켜졌지만 아직 연결되지 않았습니다. 접근성 설정에서 '통합 로컬 AI 화면 읽기'를 껐다 켜거나 앱을 다시 실행해 주세요."
            else -> "꺼짐 — '접근성 설정 열기'에서 '통합 로컬 AI 화면 읽기'를 켜면 화면 읽기·버튼 누르기가 동작합니다."
        }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            evidence.record("CONTROL", "접근성 설정 열기", "ALLOW", "", "Settings.ACTION_ACCESSIBILITY_SETTINGS")
            refreshLogs()
        } catch (e: Exception) {
            present(
                "설정을 열지 못했습니다",
                "접근성 설정 화면을 열 수 없습니다: ${e.javaClass.simpleName}\n\n" +
                    "설정 > 접근성 > 설치된 서비스에서 '통합 로컬 AI 화면 읽기'를 직접 켜 주세요.",
                "접근성 설정을 열지 못했습니다."
            )
        }
    }

    private fun stageOf(kind: String): String = when (kind.substringBefore('_')) {
        "TASK" -> "TASK"
        "MEMORY" -> "MEMORY"
        "TODAY" -> "SUMMARY"
        "HELP" -> "HELP"
        "ROUTINE" -> "ROUTINE"
        "BRIEFING" -> "BRIEFING"
        "FIELD" -> "FIELD"
        else -> "BRAIN"
    }

    /** Screen + Text + Voice at the same time. */
    private fun present(title: String, body: String, spoken: String) {
        lastResultClip = "$title\n\n$body"
        resultTitle.text = title
        resultText.text = body
        val scoActive = bt.isScoConnected() || bt.isScoAudioOn()
        if (ttsEnabled) {
            tts.speak(spoken, scoActive)   // Korean TTS via speaker / A2DP / SCO
            if (scoActive) {
                handler.postDelayed({
                    if (!listening) bt.stopSco()
                }, 6000L)
            }
        } else {
            // 작동음 OFF: 화면 글씨로만 알린다 (무음 모드에서도 결과는 보인다).
            tts.stop()
        }
        nextActionHint = computeNextAction()
        voiceLoop.finished(title, body, nextActionHint)
        updateHud()
    }

    // ------------------------------------------------------- v0.7 voice OS
    private fun onHudMic() {
        if (voiceLoop.isListening || listening) {
            if (voice.isListening()) voice.cancel()
            try {
                recognizer?.cancel()
            } catch (e: Exception) {
                // 청취 중인 인식기 없음
            }
            listening = false
            bt.stopSco()
            voiceLoop.standby()
            updateMicButton()
            updateHud()
            return
        }
        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
            requestPermissionsIfNeeded()
            voiceLoop.notHeard("마이크 권한을 먼저 허용해야 합니다. 허용한 뒤 🎤 말하기를 누르세요.")
            updateHud()
            return
        }
        stopped = false
        if (voice.isReady()) {
            // 블루투스 헤드셋(E12·Q36·AI 안경) 마이크를 먼저 올리고, 올라온 뒤 녹음 시작.
            bt.startSco()
            voiceLoop.beginListening("폰 내장 Vosk")
            updateHud()
            handler.postDelayed({
                if (!stopped && voiceLoop.isListening) {
                    if (!voice.startListening()) {
                        voiceLoop.notHeard("마이크를 열지 못했습니다. 잠시 뒤 다시 눌러 주세요.")
                        updateHud()
                    }
                }
            }, 600L)
        } else {
            // 모델 준비 중이거나 실패: 기기에 구글 오프라인 음성팩이 있을 때만 보조 폴백.
            voiceLoop.beginListening("구글 음성인식 폴백")
            updateHud()
            onMic()
        }
    }

    private fun onVoiceResult(text: String) {
        bt.stopSco()
        if (stopped) return
        if (text.isBlank()) {
            voiceLoop.notHeard("목소리를 알아듣지 못했습니다. 🎤 말하기를 누르고 천천히 말해 주세요.")
            evidence.record("VOICE", "", "FAIL", "", "Vosk 오프라인 인식: 빈 결과")
            refreshLogs()
            updateHud()
            return
        }
        evidence.record("VOICE", text, "ALLOW", "VOSK", "폰 내장 오프라인 인식 (인터넷 0)")
        commandInput.setText(text)
        runCommand(text, "VOICE")
        updateHud()
    }

    private fun onVoiceError(message: String) {
        bt.stopSco()
        if (stopped) return
        voiceLoop.notHeard(message)
        evidence.record("VOICE", "", "FAIL", "", "Vosk: $message")
        refreshLogs()
        updateHud()
    }

    /** 다음 할 일 1개: 열린 할 일 → 오늘 남은 루틴 → 안내 문장. */
    private fun computeNextAction(): String {
        val tasks = try {
            localBrain.pendingTasks().map { it.content }
        } catch (e: Exception) {
            emptyList()
        }
        val routines = try {
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(Date())
            lifeOs.routines().filter { it.lastDoneDay != today }.map { it.name }
        } catch (e: Exception) {
            emptyList()
        }
        return SubtitleHud.nextAction(tasks, routines)
    }

    private fun updateHud() {
        if (!::hudStatusText.isInitialized || !::voice.isInitialized) return
        val state = voiceLoop.state
        hudStatusText.text = SubtitleHud.statusLine(state.phase, voice.engineLabel())
        hudStatusText.setTextColor(
            when (state.phase) {
                VoicePhase.LISTENING -> Color.parseColor("#00E676")
                VoicePhase.RUNNING -> Color.parseColor("#FFD600")
                VoicePhase.DONE -> Color.parseColor("#40C4FF")
                VoicePhase.STOPPED -> Color.parseColor("#FF5252")
                VoicePhase.IDLE -> Color.parseColor("#B0BEC5")
            }
        )
        val card = SubtitleHud.card(
            state.heard,
            state.resultTitle,
            state.result,
            state.nextAction.ifBlank { nextActionHint }
        )
        hudHeardText.text = card.heard
        hudResultText.text = card.result
        hudNextText.text = card.nextAction
        val active = voiceLoop.isListening || listening
        hudMicButton.text = if (active) "⏹ 그만 듣기" else "🎤 말하기"
        hudMicButton.backgroundTintList = ColorStateList.valueOf(
            Color.parseColor(if (active) "#FF6F00" else "#00C853")
        )
        hudTtsButton.text = if (ttsEnabled) "🔊 소리 ON" else "🔇 소리 OFF"
        hudTtsButton.backgroundTintList = ColorStateList.valueOf(
            Color.parseColor(if (ttsEnabled) "#1B5E20" else "#455A64")
        )
        hudModeButton.text = if (hudExpanded) "전체 화면" else "자막만 크게"
        hudEngineText.text = SubtitleHud.clip(
            "음성 엔진: " + voice.engineLabel() + (if (voice.statusText.isNotBlank() && !voice.isReady()) " · " + voice.statusText else ""),
            150
        )
    }

    private fun toggleTts() {
        ttsEnabled = !ttsEnabled
        getSharedPreferences(PREFS_VOICE, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_TTS_ENABLED, ttsEnabled)
            .apply()
        if (!ttsEnabled) tts.stop()
        evidence.record(
            "VOICE", "작동음 " + (if (ttsEnabled) "ON" else "OFF"), "ALLOW", "",
            "음성 안내 토글 (화면 글씨는 그대로)"
        )
        updateHud()
        refreshLogs()
        if (ttsEnabled) {
            tts.speak("음성 안내를 켰습니다.", bt.isScoConnected() || bt.isScoAudioOn())
        }
    }

    private fun setHudExpanded(expanded: Boolean) {
        hudExpanded = expanded
        mainContent.visibility = if (expanded) View.GONE else View.VISIBLE
        hudStatusText.textSize = if (expanded) 30f else 24f
        hudHeardText.textSize = if (expanded) 34f else 26f
        hudResultText.textSize = if (expanded) 34f else 26f
        hudNextText.textSize = if (expanded) 30f else 22f
        updateHud()
    }

    /** "다시 말해줘": 마지막으로 들려준 문장을 그대로 다시 읽는다. */
    private fun repeatLast() {
        var text = tts.lastSpokenText()
        if (text.isBlank()) text = lastResultClip.replace(Regex("\\s+"), " ").trim()
        if (text.isBlank()) {
            present(
                "다시 말해줄 내용이 없습니다",
                "아직 실행한 명령이 없습니다. 🎤 말하기를 누르고 말해 보세요.",
                "다시 말해줄 내용이 없습니다. 말하기 버튼을 누르고 말해 보세요."
            )
            return
        }
        val spoken = text.take(700)
        present("다시 말해줘", "방금 결과를 다시 읽습니다.\n\n$spoken", spoken)
    }

    /** "지금 뭐야": 상태·엔진·작동음·마지막 결과·다음 할 일을 한 번에 들려준다. */
    private fun speakStatus() {
        val state = voiceLoop.state
        val body = buildString {
            append("상태: ").append(state.phase.label).append('\n')
            append("음성 엔진: ").append(voice.engineLabel()).append('\n')
            append("작동음: ").append(if (ttsEnabled) "켜짐" else "꺼짐").append('\n')
            append("마지막으로 들은 말: ").append(state.heard.ifBlank { "없음" }).append('\n')
            append("마지막 결과: ").append(state.resultTitle.ifBlank { "없음" }).append('\n')
            append("다음 할 일: ").append(nextActionHint.ifBlank { SubtitleHud.defaultNextHint() }).append('\n')
            append("오디오: ").append(bt.stateText()).append('\n')
            append("증거: ").append(chainSummary)
        }
        present(
            "지금 상황",
            body,
            SubtitleHud.statusSpoken(state.phase, state.heard, state.resultTitle, nextActionHint)
        )
    }

    private fun copyResult() {
        if (lastResultClip.isBlank()) {
            resultText.text = "복사할 결과가 없습니다."
            return
        }
        copyToClipboard("local-ai-result", lastResultClip)
        resultTitle.text = "결과 복사됨"
        resultText.text = lastResultClip
    }

    /**
     * 실제 중단 동작 (v0.6). 상태기계의 STOP 훅에서 부른다:
     * 음성인식 취소 · TTS 정지 · 연속 실행 보류 취소 · 접근성 화면 동작 중지 · SCO 해제.
     */
    private fun interruptEverything(reason: String) {
        stopped = true
        listening = false
        awaitingUserInput = false
        chainTail = emptyList()
        if (::voice.isInitialized) voice.cancel()
        try {
            recognizer?.cancel()
        } catch (e: Exception) {
            // nothing to cancel
        }
        tts.stop()
        try {
            TechNoteAccessibilityService.instance()?.halt(reason)
        } catch (e: Exception) {
            // service not bound
        }
        bt.stopSco()
        voiceLoop.stopped(reason)
        updateMicButton()
        updateHud()
    }

    private fun stopEverything(reason: String) {
        val wasActive = stateMachine.isActive
        stateMachine.stop(reason)          // invokes interruptEverything
        val command = commandInput.text.toString().trim()
        resultTitle.text = "STOP 완료"
        resultText.text = "음성인식 취소 · TTS 정지 · 연속 실행 취소 · 화면 동작 취소 · 블루투스 SCO 해제\n" +
            "사유: $reason\n" +
            "이전 상태: " + (if (wasActive) "실행 중" else "대기") + " · 세대 ${stateMachine.generation}"
        evidence.record("STOP", command, "BLOCK", "", "사용자 STOP: $reason · 세대 ${stateMachine.generation}")
        refreshStateLine()
        refreshLogs()
    }

    private fun refreshStateLine() {
        val res = evidence.verifyChain(500)
        chainSummary = "증거 체인: " + if (res.ok) {
            "정상 ${res.chained}건" + (if (res.legacy > 0) " (v0.5 이전 ${res.legacy}건)" else "")
        } else {
            "불일치 ${res.broken}건 · 첫 지점 #${res.firstBrokenId}"
        }
        refreshStatus()
    }

    // ------------------------------------------------------------------- tabs
    private fun selectTab(index: Int) {
        currentTab = index.coerceIn(0, 5)
        val sections = listOf(
            sectionToday, sectionWork, sectionMemory, sectionBackup, sectionField, sectionRoutine
        )
        val buttons = listOf(
            tabTodayButton, tabWorkButton, tabMemoryButton, tabBackupButton,
            tabFieldButton, tabRoutineButton
        )
        sections.forEachIndexed { i, view ->
            view.visibility = if (i == currentTab) View.VISIBLE else View.GONE
        }
        buttons.forEachIndexed { i, button ->
            val selected = i == currentTab
            button.backgroundTintList = ColorStateList.valueOf(
                when {
                    selected -> Color.parseColor("#1B5E20")
                    i >= 4 -> Color.parseColor("#37474F")
                    else -> Color.parseColor("#DDDDDD")
                }
            )
            button.setTextColor(if (selected) Color.WHITE else Color.parseColor("#1A1A1A"))
        }
        when (currentTab) {
            0 -> refreshTodayTab()
            1 -> refreshTasks()
            2 -> refreshMemories(currentMemoryKeyword)
            3 -> refreshLogs()
            4 -> refreshFieldTab()
            5 -> refreshRoutines()
        }
    }

    private fun refreshTodayTab() {
        todaySummaryText.text = localBrain.todaySummary(evidence.recent(5)).body
        refreshCounters()
    }

    // ------------------------------------------------------- 현장 · 루틴 (v0.6)
    private fun refreshFieldTab() {
        val r = lastReport
        if (r == null) {
            reportHeaderText.text = "5줄 보고서"
            if (reportText.text.isNullOrBlank()) {
                reportText.text = "[1. 모델] …\n[2. 에러/증상] …\n[3. 예상원인] …\n[4. 점검순서] …\n[5. 조치메모] …"
            }
        } else {
            reportHeaderText.text = r.headline
            reportText.text = r.text
        }
        if (codeResultText.text.isNullOrBlank()) {
            codeResultText.text = "코드를 입력하면 원인과 현장 점검 순서를 보여 줍니다."
        }
    }

    /** 현장 탭 입력칸, 없으면 최근 OCR 글자. 음성 명령은 방금 읽은 OCR을 먼저 쓴다. */
    private fun reportSourceText(preferOcr: Boolean = false): String {
        val typed = reportInput.text.toString().trim()
        return if (preferOcr) lastOcrText.trim().ifBlank { typed }
        else typed.ifBlank { lastOcrText.trim() }
    }

    private fun makeReportFromInput() {
        val input = reportSourceText()
        if (input.isBlank()) {
            present(
                "5줄 보고서 — 글자 필요",
                "명판·에러코드 글자를 위 칸에 붙여넣거나 사진을 먼저 읽어 주세요.",
                "먼저 글자를 붙여넣거나 사진을 읽어 주세요."
            )
            return
        }
        makeAndShowReport(input, "", true, "버튼")
    }

    /**
     * v0.6 5줄 보고서 한 번에 처리: 만들기 → 클립보드 복사 → (기억 저장) → 음성 안내.
     */
    private fun makeAndShowReport(
        input: String,
        memo: String,
        saveToMemory: Boolean,
        source: String
    ) {
        val report = TechNoteFieldEngine.buildReport(input, memo, hasPhoto = input == lastOcrText)
        lastReport = report
        reportHeaderText.text = report.headline
        reportText.text = report.text
        selectTab(4)

        copyToClipboard("technote-5line-report", report.text)
        var savedId: Long? = null
        if (saveToMemory) {
            val existing = localBrain.allMemories(50).firstOrNull { it.content == report.text }
            savedId = existing?.id ?: localBrain.addMemoryText(report.text, "5줄보고")
        }

        val extra = buildString {
            append("\n\n클립보드에 복사했습니다.")
            if (savedId != null) append(" 기억에도 저장했습니다(5줄보고).")
            else append(" 기억 저장은 '기억에 저장' 버튼으로 할 수 있습니다.")
        }
        evidence.record(
            "FIELD", "5줄 보고서($source)", "ALLOW", "",
            "모델 ${report.model} · ${report.codeLine} · 저장=${savedId ?: "안 함"}" +
                " · sha256 ${BackupJson.sha256Hex(report.text).take(16)}"
        )
        present(report.headline, report.text + extra, reportSpoken(report))
        refreshFieldTab()
        refreshCounters()
        refreshLogs()
    }

    private fun reportSpoken(r: FiveLineReport): String = buildString {
        append("5줄 보고서입니다. 모델 ").append(r.model).append(". ")
        append("에러 또는 증상, ").append(r.codeLine).append(". ")
        append("예상 원인, ").append(r.cause.take(120)).append(". ")
        append("점검 순서는 화면을 보고 따라 하세요. 조치 메모, ").append(r.memo.take(40))
    }

    private fun copyReport() {
        val text = reportText.text?.toString().orEmpty()
        if (text.isBlank() || text.startsWith("[1. 모델] …")) {
            present("복사할 보고서 없음", "먼저 5줄 보고서를 만들어 주세요.", "먼저 보고서를 만들어 주세요.")
            return
        }
        copyToClipboard("technote-5line-report", text)
        present("5줄 보고서 복사됨", text, "보고서를 클립보드에 복사했습니다.")
        evidence.record("FIELD", "5줄 보고서 복사", "ALLOW", "", "${text.length}자")
        refreshLogs()
    }

    private fun saveReportToMemory() {
        val r = lastReport
        if (r == null) {
            present("저장할 보고서 없음", "먼저 5줄 보고서를 만들어 주세요.", "먼저 보고서를 만들어 주세요.")
            return
        }
        val id = localBrain.addMemoryText(r.text, "5줄보고")
        if (id == null) {
            present("기억 저장 실패", "보고서를 기억에 저장하지 못했습니다.", "보고서를 저장하지 못했습니다.")
            return
        }
        evidence.record("MEMORY", "5줄 보고서 기억 저장", "ALLOW", "", "memory id=$id · 모델 ${r.model}")
        present(
            "5줄 보고서 저장됨",
            "기기 내부 assistant.db에 저장했습니다.\n\n${r.text}\n\n기억 ${localBrain.memoryCount()}건 · 찾으려면 \"기억 찾아줘 ${r.model}\"",
            "5줄 보고서를 기억에 저장했습니다."
        )
        refreshMemories("")
        refreshCounters()
        refreshLogs()
    }

    private fun speakReport() {
        val r = lastReport
        if (r == null) {
            present("읽을 보고서 없음", "먼저 5줄 보고서를 만들어 주세요.", "먼저 보고서를 만들어 주세요.")
            return
        }
        val spoken = reportSpoken(r)
        tts.speak(spoken, bt.isScoConnected() || bt.isScoAudioOn())
        evidence.record("FIELD", "5줄 보고서 음성 안내", "ALLOW", "", "모델 ${r.model} · ${r.codeLine}")
        present(r.headline, r.text, spoken)
        refreshLogs()
    }

    private fun lookupCode(raw: String) {
        val entry = LgErrorDictionary.find(raw)
            ?: LgErrorDictionary.entries.firstOrNull { e ->
                val key = LgErrorDictionary.normalize(e.code)
                val pattern = key.map { Regex.escape(it.toString()) }.joinToString("\\s*")
                Regex("(?<![a-z0-9])$pattern(?![a-z0-9])", RegexOption.IGNORE_CASE)
                    .containsMatchIn(raw)
            }
        if (entry == null) {
            val body = "\"$raw\"에 해당하는 코드를 사전에서 찾지 못했습니다.\n\n" + LgErrorDictionary.summaryText()
            codeResultText.text = body
            selectTab(4)
            present("코드를 찾지 못했습니다", body, "사전에 없는 코드입니다. 목록을 확인해 주세요.")
            return
        }
        showCodeEntry(entry, raw, "버튼")
    }

    private fun showCodeEntry(entry: LgErrorCode, command: String, source: String) {
        val body = TechNoteFieldEngine.lookupText(entry)
        codeResultText.text = body
        selectTab(4)
        evidence.record("FIELD", command.ifBlank { entry.code }, "ALLOW", "", "오류코드 ${entry.code} 조회 / source=$source")
        present(
            "오류코드 ${entry.code} — ${entry.appliance}",
            body,
            "${entry.code} 코드입니다. 원인은 ${entry.cause.take(80)}. 화면의 점검 순서 ${entry.checks.size}단계를 따라 하세요."
        )
        refreshLogs()
    }

    private fun showCodeList() {
        val list = LgErrorDictionary.summaryText()
        codeResultText.text = list
        selectTab(4)
        present("LG 오류코드 사전 ${LgErrorDictionary.size()}종", list, "오류코드 사전 ${LgErrorDictionary.size()}종을 보여 줍니다.")
        evidence.record("FIELD", "오류코드 목록", "ALLOW", "", "${LgErrorDictionary.size()}종")
        refreshLogs()
    }

    private fun refreshRoutines() {
        val all = lifeOs.routines()
        val today = todayKey()
        val done = all.count { it.lastDoneDay == today }
        routineSummaryText.text = "오늘 루틴 ${all.size}개 중 ${done}개 완료"
        routinesContainer.removeAllViews()
        if (all.isEmpty()) {
            routinesContainer.addView(emptyLabel("루틴이 없습니다. 아래에서 이름과 항목을 적고 '등록'을 누르세요."))
            return
        }
        all.forEach { routine ->
            val isDone = routine.lastDoneDay == today
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 4, 0, 4)
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val info = TextView(this).apply {
                text = (if (isDone) "✔ " else "○ ") + routine.name + "\n" + routine.itemsLine
                textSize = 13f
                setTextColor(Color.parseColor(if (isDone) "#5A5A5A" else "#1A1A1A"))
            }
            val button = Button(this).apply {
                text = if (isDone) "완료됨" else "완료"
                textSize = 12f
                isEnabled = !isDone
                setOnClickListener { onRoutineDone(routine) }
            }
            row.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(button, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 48))
            routinesContainer.addView(row)
        }
    }

    private fun onRoutineDone(routine: RoutineItem) {
        val done = lifeOs.completeRoutine(routine.name)
        if (done == null) {
            present("루틴 완료 실패", "루틴을 완료 처리하지 못했습니다.", "루틴을 완료하지 못했습니다.")
            return
        }
        evidence.record("ROUTINE", "${routine.name} 루틴 완료(버튼)", "ALLOW", "", "1탭 완료 · 오늘 ${lifeOs.doneTodayCount()}/${lifeOs.routineCount()}")
        present(
            "루틴 완료 — ${routine.name}",
            "${routine.name} 루틴을 완료했습니다.\n\n항목: ${routine.itemsLine}\n오늘 진행: ${lifeOs.doneTodayCount()}/${lifeOs.routineCount()}",
            "${routine.name} 루틴 완료했습니다."
        )
        refreshRoutines()
        refreshCounters()
        refreshLogs()
    }

    private fun onAddRoutine() {
        val name = newRoutineInput.text.toString().trim()
        if (name.isBlank()) {
            present("루틴 이름 필요", "루틴 이름을 먼저 입력하세요. 예: 저녁운동", "루틴 이름을 입력하세요.")
            return
        }
        val items = routineItemsInput.text.toString()
            .split(Regex("[,/·]")).map { it.trim() }.filter { it.isNotEmpty() }
        val added = lifeOs.addRoutine(name, items)
        if (added == null) {
            present("루틴 등록 실패", "같은 이름의 루틴이 있거나 등록하지 못했습니다.", "루틴을 등록하지 못했습니다.")
            return
        }
        evidence.record("ROUTINE", "루틴 등록 ${added.name}", "ALLOW", "", added.itemsLine)
        newRoutineInput.setText("")
        routineItemsInput.setText("")
        present(
            "루틴 등록 — ${added.name}",
            "루틴을 등록했습니다.\n\n이름: ${added.name}\n항목: ${added.itemsLine}",
            "${added.name} 루틴을 등록했습니다."
        )
        refreshRoutines()
        refreshCounters()
        refreshLogs()
    }

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(Date())

    // ------------------------------------------------------- hardware check
    private fun appVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    private fun appVersionCode(): Long = try {
        PackageInfoCompat.getLongVersionCode(packageManager.getPackageInfo(packageName, 0))
    } catch (e: Exception) {
        0L
    }

    /**
     * 1-tap full hardware check. The scan is blocking (1 s microphone capture +
     * up to 10 s TextToSpeech init), so it runs on [hwExecutor] and only the
     * finished report comes back to the UI thread.
     */
    private fun runHardwareCheck(source: String) {
        if (hwRunning) {
            resultText.text = "하드웨어 점검 중입니다. 끝나면 결과가 이 화면에 나옵니다."
            return
        }
        hwRunning = true
        runHwCheckButton.isEnabled = false
        runHwCheckButton.text = "점검 중… (마이크 1초 캡처 · TTS 초기화)"
        hwCheckText.text = "하드웨어 점검 중입니다. 8개 영역을 실제 Android API로 측정합니다. (약 3~10초)"
        evidence.record("HWCHECK", "하드웨어 전체 점검 시작", "ALLOW", "", "source=$source")
        refreshLogs()
        hwExecutor.execute {
            val started = System.currentTimeMillis()
            var report: HardwareReport? = null
            var error: String? = null
            try {
                report = HardwareScanner(applicationContext).scan(appVersionName(), appVersionCode())
            } catch (e: Exception) {
                error = "${e.javaClass.simpleName}: ${e.message ?: "메시지 없음"}"
            }
            val elapsed = System.currentTimeMillis() - started
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                hwRunning = false
                runHwCheckButton.isEnabled = true
                runHwCheckButton.text = "전체 하드웨어 점검 실행"
                val result = report
                if (result == null) {
                    hwCheckText.text = "하드웨어 점검 실패: ${error ?: "알 수 없는 오류"}"
                    resultTitle.text = "하드웨어 점검 실패"
                    resultText.text = "점검을 끝까지 실행하지 못했습니다.\n\n원인: ${error ?: "알 수 없는 오류"}"
                    evidence.record("HWCHECK", "하드웨어 전체 점검", "FAIL", "", error ?: "알 수 없는 오류")
                    refreshLogs()
                    return@runOnUiThread
                }
                lastHwReport = result
                hwCheckText.text = renderHwReport(result)
                val summary = result.summary
                resultTitle.text = "하드웨어 점검 완료 — ${summary.verdict()}"
                resultText.text = buildString {
                    append(result.deviceLabel).append(" · ").append(result.androidLabel).append("\n")
                    append(summary.line()).append("\n\n")
                    append("소요 ").append(elapsed).append("ms · ").append(result.exportedAt).append("\n")
                    append("전체 리포트는 아래 '리포트 복사' 또는 'JSON 내보내기(technote-hwcheck/1)'로 꺼낼 수 있습니다.")
                }
                lastResultClip = result.toText()
                tts.speak(result.spokenSummary(), bt.isScoConnected() || bt.isScoAudioOn())
                evidence.record(
                    "HWCHECK", "하드웨어 전체 점검",
                    if (summary.fail == 0 && summary.needsPermission == 0) "ALLOW" else "FAIL",
                    "",
                    "${summary.line()} · ${elapsed}ms · source=$source"
                )
                refreshLogs()
            }
        }
    }

    private fun renderHwReport(report: HardwareReport): CharSequence {
        val sb = SpannableStringBuilder()
        fun colored(text: String, color: Int, bold: Boolean = false) {
            val start = sb.length
            sb.append(text)
            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (bold) sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        colored("통합 로컬 AI ${report.appVersion} · 하드웨어 자가점검\n", HW_TITLE, true)
        colored("${report.deviceLabel} · ${report.androidLabel}\n", HW_MUTED)
        colored("${report.exportedAt}\n\n", HW_MUTED)
        val summary = report.summary
        colored("요약: ", HW_TITLE, true)
        val summaryColor = when {
            summary.fail > 0 -> HW_FAIL
            summary.needsPermission > 0 -> HW_NEEDS
            else -> HW_PASS
        }
        colored(summary.line() + "\n", summaryColor, true)
        colored("판정: ${summary.verdict()}\n", summaryColor)
        HardwareGroups.ALL.forEach { group ->
            val groupItems = report.itemsOf(group.id)
            if (groupItems.isEmpty()) return@forEach
            sb.append("\n")
            colored("[${group.name}] ", HW_TITLE, true)
            colored(report.groupLine(group.id) + "\n", HW_MUTED)
            groupItems.forEach { item ->
                colored("  [${item.status.tag}] ", hwStatusColor(item.status), true)
                sb.append(item.name).append(" — ").append(item.value).append("\n")
                if (item.detail.isNotBlank()) {
                    colored("      · " + item.detail.replace("\n", "\n        ") + "\n", HW_HINT)
                }
            }
        }
        sb.append("\n")
        colored("PASS=정상 · FAIL=문제 · NEEDS_PERMISSION=권한 필요 · UNAVAILABLE=미탑재·측정 불가\n", HW_HINT)
        return sb
    }

    private fun hwStatusColor(status: CheckStatus): Int = when (status) {
        CheckStatus.PASS -> HW_PASS
        CheckStatus.FAIL -> HW_FAIL
        CheckStatus.NEEDS_PERMISSION -> HW_NEEDS
        CheckStatus.UNAVAILABLE -> HW_UNAVAILABLE
    }

    private fun copyHwReport() {
        val report = lastHwReport
        if (report == null) {
            resultText.text = "복사할 점검 리포트가 없습니다. 먼저 '전체 하드웨어 점검 실행'을 눌러 주세요."
            return
        }
        val text = report.toText()
        copyToClipboard("technote-hwcheck", text)
        lastResultClip = text
        resultTitle.text = "하드웨어 점검 리포트 복사됨"
        resultText.text = text
        evidence.record(
            "HWCHECK", "점검 리포트 복사", "ALLOW", "",
            "${report.summary.line()} · sha256 ${HardwareReport.sha256Hex(text).take(16)}"
        )
        refreshLogs()
    }

    private fun exportHwReport() {
        val report = lastHwReport
        if (report == null) {
            resultText.text = "내보낼 점검 리포트가 없습니다. 먼저 '전체 하드웨어 점검 실행'을 눌러 주세요."
            return
        }
        val json = report.toJson()
        val verified = HardwareReport.verify(json)
        val name = HardwareReport.suggestedFileName(report.exportedAt)
        val hash = HardwareReport.sha256Hex(json)
        val file = File(File(filesDir, "hwcheck").apply { mkdirs() }, name)
        val savedLocally = try {
            file.writeText(json, Charsets.UTF_8)
            true
        } catch (e: Exception) {
            false
        }
        pendingHwJson = json
        resultTitle.text = if (verified) "점검 리포트 준비됨" else "점검 리포트 검증 실패"
        resultText.text = buildString {
            append("JSON 리포트(").append(HardwareReport.SCHEMA).append(")를 만들었습니다.\n\n")
            append("파일: ").append(name).append("\n")
            if (savedLocally) append("앱 폴더: ").append(file.absolutePath).append("\n")
            append("크기: ").append(json.toByteArray(Charsets.UTF_8).size).append(" bytes\n")
            append("SHA-256: ").append(hash).append("\n")
            append("자체 검증(무결성): ").append(if (verified) "통과" else "실패").append("\n\n")
            append("이제 저장 위치(문서 폴더)를 고르면 같은 파일을 그곳에도 씁니다.")
        }
        lastResultClip = resultText.text?.toString().orEmpty()
        evidence.record(
            "HWCHECK", "점검 리포트 JSON 생성", if (verified) "ALLOW" else "FAIL", "",
            "$name · $hash · ${json.toByteArray(Charsets.UTF_8).size}B"
        )
        refreshLogs()
        try {
            createHwDocLauncher.launch(name)
        } catch (e: Exception) {
            resultText.text = "저장 위치 선택을 열지 못했습니다.\n앱 폴더에 저장했습니다: ${file.absolutePath}"
        }
    }

    private fun readUriText(uri: Uri): String? = try {
        contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
    } catch (e: Exception) {
        null
    }

    // ------------------------------------------------------------------ OCR
    private fun askPhotoSource() {
        val items = arrayOf("갤러리에서 사진 고르기", "카메라로 지금 찍기")
        AlertDialog.Builder(this)
            .setTitle("사진 글자 읽기")
            .setItems(items) { _, which ->
                if (which == 0) pickFromGallery("선택창") else takePhoto("선택창")
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun pickFromGallery(source: String) {
        try {
            galleryLauncher.launch("image/*")
            evidence.record("OCR", "갤러리 열기", "ALLOW", "", "사진 선택 화면 요청 / source=$source")
            refreshLogs()
        } catch (e: Exception) {
            present(
                "갤러리를 열지 못했습니다",
                "사진 선택 화면을 열 수 없습니다: ${e.javaClass.simpleName}\n\n다른 갤러리 앱을 설치했는지 확인해 주세요.",
                "갤러리를 열지 못했습니다."
            )
        }
    }

    private fun takePhoto(source: String) {
        val dir = File(cacheDir, "ocr").apply { mkdirs() }
        val file = File(dir, "ocr_${System.currentTimeMillis()}.jpg")
        val uri = try {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        } catch (e: Exception) {
            null
        }
        if (uri == null) {
            present("카메라를 열지 못했습니다", "사진 파일 위치를 만들지 못했습니다.", "카메라를 열지 못했습니다.")
            return
        }
        cameraUri = uri
        try {
            takePictureLauncher.launch(uri)
            evidence.record("OCR", "카메라 열기", "ALLOW", "", "사진 촬영 화면 요청 / source=$source")
            refreshLogs()
        } catch (e: Exception) {
            present(
                "카메라를 열지 못했습니다",
                "이 기기에서 카메라 앱을 찾지 못했습니다: ${e.javaClass.simpleName}\n\n갤러리에 저장된 사진으로 시도해 보세요.",
                "카메라 앱을 찾지 못했습니다."
            )
        }
    }

    private fun readImage(uri: Uri, sourceLabel: String) {
        resultTitle.text = "사진 글자 읽는 중"
        resultText.text = "$sourceLabel 사진에서 글자를 읽고 있습니다. 기기 안에서만 처리하며 인터넷은 쓰지 않습니다."
        imageExecutor.execute {
            val bitmap = decodeBitmap(uri)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (bitmap == null) {
                    resultTitle.text = "사진을 열지 못했습니다"
                    resultText.text = "선택한 사진을 읽을 수 없습니다. 다른 사진으로 다시 시도해 주세요."
                    evidence.record("OCR", "사진 열기($sourceLabel)", "FAIL", "", "비트맵 디코드 실패: $uri")
                    refreshLogs()
                    return@runOnUiThread
                }
                showOcrThumbnail(bitmap)
                runOcr(bitmap, sourceLabel)
            }
        }
    }

    private fun runOcr(bitmap: Bitmap, sourceLabel: String) {
        try {
            ocrClient.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result -> handleOcrText(result.text, sourceLabel) }
                .addOnFailureListener { e -> handleOcrFailure(e) }
        } catch (e: Exception) {
            handleOcrFailure(e)
        }
    }

    private fun handleOcrFailure(e: Exception) {
        val detail = "${e.javaClass.simpleName} ${e.message ?: ""}".trim()
        resultTitle.text = "글자 인식 실패"
        resultText.text = "오프라인 글자 인식에 실패했습니다.\n\n원인: $detail\n\n인터넷 없이 기기 안의 모델만 사용합니다. 사진을 다시 고르거나 조명을 밝게 해 보세요."
        ocrText.text = "인식 실패: $detail"
        saveOcrMemoryButton.isEnabled = false
        evidence.record("OCR", "사진 글자 읽기", "FAIL", "", detail)
        tts.speak("글자 인식에 실패했습니다.", bt.isScoConnected() || bt.isScoAudioOn())
        refreshLogs()
    }

    private fun handleOcrText(text: String, sourceLabel: String) {
        val summary = OcrText.summarize(text)
        lastOcrText = OcrText.forMemory(text)
        saveOcrMemoryButton.isEnabled = !summary.empty && lastOcrText.isNotBlank()
        ocrText.text = if (summary.empty) {
            "글자를 찾지 못했습니다. 밝은 곳에서 글자를 화면 가운데에 두고 다시 찍어 주세요."
        } else {
            text
        }

        // v0.6: OCR 직후 5줄 보고서를 자동으로 뽑아 둔다 (현장 탭에 저장).
        val report = if (summary.empty) null else {
            TechNoteFieldEngine.buildReport(lastOcrText, "", hasPhoto = true).also {
                lastReport = it
                reportHeaderText.text = it.headline
                reportText.text = it.text
            }
        }

        val body = if (summary.empty) {
            "사진에서 읽을 수 있는 글자를 찾지 못했습니다.\n\n· 글자를 화면 가운데 크게 두고 다시 찍어 보세요.\n· 그림자나 반사가 있으면 피해서 찍어 보세요.\n· 갤러리의 더 선명한 사진으로 시도해 보세요."
        } else {
            buildString {
                append("사진에서 읽은 글자 (").append(summary.lineCount).append("줄 · ")
                append(summary.charCount).append("자, ").append(sourceLabel).append(")\n\n")
                append(text)
                if (report != null) {
                    append("\n\n── 5줄 보고서 (자동 생성) ──\n")
                    append(report.text)
                    append("\n\n현장 탭에서 복사·기억 저장·음성 안내를 할 수 있습니다.")
                }
            }
        }
        val spoken = if (report == null) {
            summary.spoken
        } else {
            summary.spoken + " 5줄 보고서도 만들었습니다. 모델 " + report.model + ", " + report.codeLine + "."
        }
        present(
            if (summary.empty) "글자를 찾지 못했습니다"
            else if (report != null) "사진 글자 ${summary.lineCount}줄 + 5줄 보고서"
            else "사진 글자 — ${summary.lineCount}줄",
            body,
            spoken
        )
        selectTab(0)
        evidence.record(
            "OCR",
            "사진 글자 읽기($sourceLabel)",
            if (summary.empty) "FAIL" else "ALLOW",
            "",
            "줄 ${summary.lineCount} · 자 ${summary.charCount} · text_sha256 ${BackupJson.sha256Hex(text).take(16)}" +
                (if (report != null) " · 5줄 모델 ${report.model} · ${report.codeLine}" else "")
        )
        refreshLogs()
        refreshCounters()

        // v0.6: "사진 읽고 5줄 정리해서 기억해" — 보류해 둔 나머지 단계를 이어서 실행.
        val tail = chainTail
        if (tail.isNotEmpty() && !stopped) {
            chainTail = emptyList()
            evidence.record("CHAIN", "", "ALLOW", "", "OCR 완료 — 보류 ${tail.size}단계 재개: ${tail.joinToString(" → ")}")
            handler.postDelayed({
                runChain(tail, chainTailSource.ifBlank { "CHAIN" })
            }, 1200L)
        }
    }

    private fun saveOcrToMemory() {
        val text = lastOcrText
        if (text.isBlank()) {
            present("저장할 글자 없음", "먼저 사진에서 글자를 읽어 주세요.", "먼저 사진에서 글자를 읽어 주세요.")
            return
        }
        val id = localBrain.addMemoryText(text, "사진OCR")
        if (id == null) {
            present("기억 저장 실패", "글자를 기억에 저장하지 못했습니다.", "기억에 저장하지 못했습니다.")
            return
        }
        saveOcrMemoryButton.isEnabled = false
        evidence.record("MEMORY", "사진 글자 기억 저장", "ALLOW", "", "memory id=$id · ${text.length}자")
        present(
            "기억에 저장했습니다",
            "사진에서 읽은 글자를 assistant.db에 저장했습니다.\n\n길이: ${text.length}자\n저장된 기억: ${localBrain.memoryCount()}건\n\n찾으려면 \"기억 찾아줘 <키워드>\" 또는 기억 탭에서 검색하세요.",
            "사진 글자를 기억에 저장했습니다."
        )
        refreshMemories("")
        refreshCounters()
        refreshLogs()
    }

    private fun copyOcr() {
        val text = ocrText.text?.toString().orEmpty()
        if (text.isBlank()) {
            resultText.text = "복사할 글자가 없습니다."
            return
        }
        copyToClipboard("ocr-text", text)
        resultTitle.text = "읽은 글자 복사됨"
        resultText.text = text
    }

    private fun showOcrThumbnail(bitmap: Bitmap) {
        try {
            val maxHeight = 600
            val scale = if (bitmap.height > maxHeight) maxHeight.toFloat() / bitmap.height else 1f
            val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
            val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
            val thumb = Bitmap.createScaledBitmap(bitmap, width, height, true)
            ocrImage.setImageBitmap(thumb)
            ocrImage.visibility = View.VISIBLE
        } catch (e: Exception) {
            ocrImage.visibility = View.GONE
        }
    }

    private fun decodeBitmap(uri: Uri): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            null
        } else {
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / sample > 2600) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var bitmap = contentResolver.openInputStream(uri)
                ?.use { BitmapFactory.decodeStream(it, null, opts) }
            if (bitmap == null) {
                null
            } else {
                val rotation = exifRotation(uri)
                if (rotation != 0) {
                    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                    val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                    if (rotated != bitmap) bitmap.recycle()
                    bitmap = rotated
                }
                bitmap
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun exifRotation(uri: Uri): Int = try {
        contentResolver.openInputStream(uri)?.use { input ->
            when (ExifInterface(input).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    } catch (e: Exception) {
        0
    }

    // ------------------------------------------------------------------ tasks
    private fun refreshTasks() {
        tasksContainer.removeAllViews()
        val pending = localBrain.pendingTasks()
        val doneCount = localBrain.allTasks().count { it.done }
        workSummaryText.text = "남은 할 일 ${pending.size}개 · 완료한 일 ${doneCount}개"
        if (pending.isEmpty()) {
            tasksContainer.addView(emptyLabel("남은 할 일이 없습니다. 위에 입력하고 '추가'를 누르면 바로 저장됩니다."))
            return
        }
        pending.forEach { task ->
            val row = layoutInflater.inflate(R.layout.item_task, tasksContainer, false)
            row.findViewById<TextView>(R.id.taskContent).text = task.content
            row.findViewById<TextView>(R.id.taskMeta).text = "등록 " + stamp(task.createdAt)
            row.findViewById<Button>(R.id.taskDoneButton).setOnClickListener { onTaskDone(task) }
            tasksContainer.addView(row)
        }
    }

    private fun onTaskDone(task: TaskItem) {
        val ok = localBrain.completeTaskById(task.id)
        if (ok) {
            evidence.record("TASK", "완료(버튼) ${task.content}", "ALLOW", "", "task id=${task.id} 완료")
            present(
                "완료 — ${task.content}",
                "완료 처리했습니다.\n\n내용: ${task.content}\n완료 시각: ${stamp(System.currentTimeMillis())}\n남은 할 일: ${localBrain.pendingTaskCount()}개",
                "완료했습니다. ${task.content.take(40)}"
            )
        } else {
            present("완료 실패", "할 일을 완료 처리하지 못했습니다.", "완료 처리하지 못했습니다.")
        }
        refreshTasks()
        refreshCounters()
        refreshLogs()
    }

    private fun onAddTask() {
        val text = newTaskInput.text.toString().trim()
        if (text.isEmpty()) {
            resultText.text = "추가할 할 일 내용을 입력하세요."
            return
        }
        val id = localBrain.addTaskText(text)
        if (id == null) {
            present("할 일 저장 실패", "할 일을 저장하지 못했습니다.", "할 일을 저장하지 못했습니다.")
            return
        }
        newTaskInput.setText("")
        evidence.record("TASK", "할 일 추가(버튼) $text", "ALLOW", "", "task id=$id")
        present(
            "할 일 추가 — $text",
            "저장했습니다.\n\n내용: $text\n남은 할 일: ${localBrain.pendingTaskCount()}개",
            "할 일을 추가했습니다. ${text.take(40)}"
        )
        refreshTasks()
        refreshCounters()
        refreshLogs()
    }

    // --------------------------------------------------------------- memories
    private fun refreshMemories(keyword: String) {
        currentMemoryKeyword = keyword
        memoriesContainer.removeAllViews()
        val list = if (keyword.isBlank()) {
            localBrain.allMemories(100)
        } else {
            localBrain.searchMemories(keyword, 100)
        }
        memorySummaryText.text = if (keyword.isBlank()) {
            "기억 ${localBrain.memoryCount()}건 중 최근 ${list.size}건"
        } else {
            "\"$keyword\" 검색 결과 ${list.size}건"
        }
        if (list.isEmpty()) {
            memoriesContainer.addView(
                emptyLabel(
                    if (keyword.isBlank()) "저장된 기억이 없습니다. 위에 입력하고 '저장'을 누르세요."
                    else "이 단어가 들어간 기억이 없습니다. '전체'를 눌러 모두 보세요."
                )
            )
            return
        }
        list.forEach { memory ->
            val row = layoutInflater.inflate(R.layout.item_memory, memoriesContainer, false)
            row.findViewById<TextView>(R.id.memoryContent).text = memory.content
            row.findViewById<TextView>(R.id.memoryMeta).text =
                "[${memory.kind}] " + stamp(memory.createdAt)
            row.findViewById<Button>(R.id.memoryCopyButton).setOnClickListener {
                copyToClipboard("memory", memory.content)
                resultTitle.text = "기억 복사됨"
                resultText.text = memory.content
            }
            row.findViewById<Button>(R.id.memoryDeleteButton).setOnClickListener {
                confirmDeleteMemory(memory)
            }
            memoriesContainer.addView(row)
        }
    }

    private fun onAddMemory() {
        val text = newMemoryInput.text.toString().trim()
        if (text.isEmpty()) {
            resultText.text = "저장할 내용을 입력하세요."
            return
        }
        val id = localBrain.addMemoryText(text, "기억")
        if (id == null) {
            present("기억 저장 실패", "기억을 저장하지 못했습니다.", "기억을 저장하지 못했습니다.")
            return
        }
        newMemoryInput.setText("")
        evidence.record("MEMORY", "기억 저장(버튼) ${text.take(80)}", "ALLOW", "", "memory id=$id")
        present(
            "기억 저장 — ${text.take(24)}",
            "기억을 저장했습니다.\n\n내용: $text\n저장된 기억: ${localBrain.memoryCount()}건",
            "기억했습니다. ${text.take(40)}"
        )
        refreshMemories("")
        refreshCounters()
        refreshLogs()
    }

    private fun confirmDeleteMemory(memory: MemoryItem) {
        AlertDialog.Builder(this)
            .setTitle("기억 삭제")
            .setMessage("이 기억을 지울까요?\n\n${memory.content.take(200)}")
            .setNegativeButton("취소", null)
            .setPositiveButton("삭제") { _, _ ->
                val ok = localBrain.deleteMemoryById(memory.id)
                if (ok) {
                    evidence.record("MEMORY", "기억 삭제(버튼) ${memory.content.take(60)}", "ALLOW", "", "memory id=${memory.id} 삭제")
                }
                present(
                    if (ok) "기억 삭제됨" else "삭제 실패",
                    if (ok) "기억을 삭제했습니다.\n\n${memory.content.take(200)}\n\n남은 기억: ${localBrain.memoryCount()}건"
                    else "기억을 삭제하지 못했습니다.",
                    if (ok) "기억을 삭제했습니다." else "삭제하지 못했습니다."
                )
                refreshMemories(currentMemoryKeyword)
                refreshCounters()
                refreshLogs()
            }
            .show()
    }

    // ----------------------------------------------------------------- backup
    private fun updateBackupStatusFromDisk() {
        val file = backupManager.lastFile() ?: return
        val hash = backupManager.lastHash().orEmpty()
        val at = backupManager.lastExportedAt().orEmpty()
        backupStatusText.text = buildString {
            append("마지막 백업: ").append(file.name).append("\n")
            append("만든 시각: ").append(at).append("\n")
            append("크기: ").append(file.length() / 1024).append(" KB\n")
            append("SHA-256: ").append(hash).append("\n")
            append("위치: ").append(file.absolutePath)
        }
    }

    private fun exportBackup() {
        val result = backupManager.export(localBrain, evidence, lifeOs.exportForBackup())
        if (result == null) {
            backupStatusText.text = "백업 파일을 만들지 못했습니다. 저장 공간을 확인해 주세요."
            present("백업 실패", "백업 파일을 만들지 못했습니다. 저장 공간을 확인해 주세요.", "백업 파일을 만들지 못했습니다.")
            return
        }
        pendingBackupJson = result.json
        backupStatusText.text = buildString {
            append("백업 파일 생성 완료\n")
            append("이름: ").append(result.file.name).append("\n")
            append("크기: ").append((result.bytes / 1024).coerceAtLeast(1)).append(" KB\n")
            append("위치: ").append(result.file.absolutePath).append("\n")
            append("SHA-256: ").append(result.hash).append("\n")
            append("내용: 할 일 ").append(localBrain.allTasks().size)
            append(" · 기억 ").append(localBrain.memoryCount())
            append("건 · 증거 ").append(evidence.count()).append("건\n")
            append("아래에서 저장 위치(문서 폴더)를 고르면 그곳에도 같은 파일을 씁니다.")
        }
        evidence.record("BACKUP", "전체 백업 내보내기", "ALLOW", "", "${result.file.name} ${result.hash}")
        present(
            "백업 완료",
            "백업 파일을 만들었습니다.\n\n파일: ${result.file.name}\n크기: ${(result.bytes / 1024).coerceAtLeast(1)} KB\nSHA-256: ${result.hash}\n\n저장 위치를 고르면 문서 폴더에도 저장합니다.",
            "백업 파일을 만들었습니다. 저장 위치를 골라 주세요."
        )
        refreshLogs()
        try {
            createBackupDocLauncher.launch(result.file.name)
        } catch (e: Exception) {
            backupStatusText.append("\n\n(저장 위치 선택을 열지 못했습니다. '백업 파일 공유'로 보낼 수 있습니다.)")
        }
    }

    private fun shareBackup() {
        val file = backupManager.lastFile()
            ?: backupManager.export(localBrain, evidence, lifeOs.exportForBackup())?.file
        if (file == null) {
            present("공유할 백업 없음", "먼저 '전체 백업 내보내기'를 눌러 주세요.", "먼저 백업을 만들어 주세요.")
            return
        }
        try {
            startActivity(Intent.createChooser(backupManager.shareIntent(file), "백업 파일 보내기"))
            evidence.record("BACKUP", "백업 파일 공유", "ALLOW", "", file.name)
            refreshLogs()
        } catch (e: Exception) {
            present(
                "공유 실패",
                "백업 파일을 공유할 앱을 찾지 못했습니다: ${e.javaClass.simpleName}\n\n파일 위치: ${file.absolutePath}",
                "백업 파일을 공유하지 못했습니다."
            )
        }
    }

    private fun verifyBackup() {
        val (ok, _, detail) = backupManager.verifyLast()
        backupStatusText.text = detail
        present(
            if (ok) "백업 검증 통과" else "백업 검증 실패",
            detail,
            if (ok) "백업 파일 검증을 통과했습니다." else "백업 파일 검증에 실패했습니다."
        )
        evidence.record(
            "BACKUP", "백업 검증", if (ok) "ALLOW" else "FAIL", "",
            detail.replace("\n", " | ").take(300)
        )
        refreshLogs()
    }

    private fun verifyEvidenceLog() {
        val res = evidence.verifyChain(5000)
        val detail = buildString {
            append("증거 로그 해시체인 무결성 검사\n\n")
            append("검사한 기록: ").append(res.checked).append("건\n")
            append("· 해시 체인: ").append(res.chained).append("건\n")
            append("· v0.5 이전 기록: ").append(res.legacy).append("건\n")
            append("· 불일치: ").append(res.broken).append("건\n\n")
            append(res.detail)
            if (res.checked == 0) append("\n\n아직 기록이 없습니다.")
        }
        present(
            if (res.ok) "증거 체인 정상 (${res.checked}건)" else "증거 체인 불일치 (${res.broken}건)",
            detail,
            if (res.ok) "증거 로그 ${res.checked}건의 해시 체인이 모두 이어져 있습니다."
            else "증거 로그에 불일치가 ${res.broken}건 있습니다."
        )
        evidence.record(
            "EVIDENCE", "해시체인 무결성 검사", if (res.ok) "ALLOW" else "FAIL", "",
            "검사 ${res.checked} · 체인 ${res.chained} · 불일치 ${res.broken}" +
                (res.firstBrokenId?.let { " · 첫 지점 #$it" } ?: "")
        )
        refreshStateLine()
        refreshLogs()
    }

    // -------------------------------------------------------------------- view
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
            append("\nOCR: 기기 내장 한국어 모델 (오프라인)")
            append("\n접근성: ").append(
                when {
                    TechNoteAccessibilityService.isRunning() -> "켜짐 · 연결됨"
                    isAccessibilityServiceEnabled() -> "설정 켜짐 · 연결 대기"
                    else -> "꺼짐"
                }
            )
            append("\n네트워크: 인터넷 권한 없음 (오프라인 전용)")
            append("\n안전: ").append(stateMachine.statusLine())
            append("\n").append(chainSummary)
            append("\n루틴: ").append(lifeOs.routineCount()).append("개 · 오늘 ")
                .append(lifeOs.doneTodayCount()).append("개 완료")
        }
    }

    private fun refreshCounters() {
        appCountText.text = buildString {
            append("실행 가능 앱 ").append(governor.allowedAppCount()).append("개")
            append(" · 금융 앱 ").append(governor.blockedAppCount()).append("개 차단")
            append("\n할 일 ").append(localBrain.pendingTaskCount()).append("개 남음")
            append(" · 기억 ").append(localBrain.memoryCount()).append("건")
            append("\n루틴 ").append(lifeOs.routineCount()).append("개")
            append(" · 오늘 ").append(lifeOs.doneTodayCount()).append("개 완료")
            append(" · 오류코드 사전 ").append(LgErrorDictionary.size()).append("종")
        }
        allowlistText.text = buildString {
            append(governor.technologyNote())
            append("\n앱 실행은 \"이름 + 열어/켜줘\"로 말하면 됩니다. 금융 앱은 목록에서 제외되어 절대 실행되지 않습니다.")
            // v0.8: on-device LLM attribution required by the model license.
            append("\n로컬 AI: HyperCLOVA X SEED Text Instruct 0.5B (Q4_K_M) · llama.cpp · Powered by HyperCLOVA X")
        }
    }

    private fun showAppList() {
        governor.refreshIndex()
        val apps = governor.discoveredApps()
        if (apps.isEmpty()) {
            present(
                "설치 앱 없음",
                "실행 가능한 앱을 찾지 못했습니다.",
                "실행 가능한 앱을 찾지 못했습니다."
            )
            refreshCounters()
            return
        }
        val labels = apps.map { "${it.label}\n${it.packageName}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("설치 앱 ${apps.size}개 (금융 앱 제외) · 눌러서 실행")
            .setItems(labels) { _, which ->
                val app = apps[which]
                val res = appController.launchApp(app)
                evidence.record(
                    "COMMAND", "앱 목록에서 실행 ${app.label}",
                    if (res.ok) "ALLOW" else "FAIL", app.packageName, res.message
                )
                present(
                    if (res.ok) "실행 — ${app.label}" else "실행 실패 — ${app.label}",
                    "앱: ${app.label}\n패키지: ${app.packageName}\n결과: ${res.message}",
                    if (res.ok) "${app.label} 실행했습니다." else "실행에 실패했습니다."
                )
                refreshLogs()
            }
            .setNeutralButton("다시 검색") { _, _ -> showAppList() }
            .setPositiveButton("닫기", null)
            .show()
        refreshCounters()
    }

    private fun rescanApps() {
        governor.refreshIndex()
        refreshCounters()
        present(
            "앱 다시 검색",
            "실행 가능 앱 ${governor.allowedAppCount()}개 · 금융 앱 ${governor.blockedAppCount()}개 차단\n\n" +
                governor.blockedAppSummary(),
            "앱을 다시 검색했습니다. 실행 가능 앱 ${governor.allowedAppCount()}개."
        )
    }

    private fun updateAudioText() {
        val audioText = findViewById<TextView>(R.id.audioText)
        if (audioText == null) return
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
        copyToClipboard("governor-evidence", text)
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
    private fun emptyLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(Color.parseColor("#666666"))
        setPadding(8, 16, 8, 16)
    }

    private fun stamp(ms: Long): String =
        SimpleDateFormat("MM-dd HH:mm", Locale.KOREA).format(Date(ms))

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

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

    companion object {
        private const val KEY_TAB = "selected_tab"
        private const val PREFS_VOICE = "voiceos"
        private const val KEY_TTS_ENABLED = "tts_enabled"

        // v0.5 hardware report colours (same palette as the rest of the screen).
        private val HW_TITLE = 0xFF102A14.toInt()
        private val HW_MUTED = 0xFF555555.toInt()
        private val HW_HINT = 0xFF7A7A7A.toInt()
        private val HW_PASS = 0xFF1B5E20.toInt()
        private val HW_FAIL = 0xFFC62828.toInt()
        private val HW_NEEDS = 0xFFE65100.toInt()
        private val HW_UNAVAILABLE = 0xFF546E7A.toInt()
    }
}
