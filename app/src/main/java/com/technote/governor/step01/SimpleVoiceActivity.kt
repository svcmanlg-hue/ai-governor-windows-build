package com.technote.governor.step01

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.Executors

/**
 * v0.8.0-localai — the only screen most of the time.
 *
 * The user has no use of his arms: nothing here has to be tapped. The screen is
 * a black, high-contrast HUD with one huge line of text, the app starts
 * listening by itself, and every turn ends by itself:
 *
 *   준비 → 듣는 중 → (말이 끝남) → 생각 중 → 말하는 중 → 듣는 중 → …
 *
 * Listening is paused only while TTS is actually talking, then resumed with no
 * touch. "예/아니오" and "1번/2번" answers are understood in code (VoiceChoice),
 * app launches go through GovernorEngine, and every other sentence is answered
 * by the on-device LLM (LocalLlm) and read out loud.
 *
 * Developer logs, hashes, SCO state and English diagnostics are NOT on this
 * screen; they live in the settings/diagnostics screen (MainActivity), which
 * opens by voice ("설정") or by a long press on the state line.
 */
class SimpleVoiceActivity : AppCompatActivity() {

    // ---------------------------------------------------------------- views
    private lateinit var root: LinearLayout
    private lateinit var stateText: TextView
    private lateinit var heardText: TextView
    private lateinit var answerText: TextView
    private lateinit var answerScroll: ScrollView
    private lateinit var hintText: TextView
    private lateinit var micButton: Button
    private lateinit var stopButton: Button
    private lateinit var cameraButton: Button

    // --------------------------------------------------------------- engines
    private lateinit var tts: TtsSpeaker
    private lateinit var vosk: VoskSpeechEngine
    private lateinit var llm: LocalLlm
    private lateinit var governor: GovernorEngine
    private lateinit var bluetooth: BluetoothAudioHelper
    private lateinit var assistant: AssistantSession
    private lateinit var notifier: AssistantNotifier
    private lateinit var noteBridge: NoteBridge
    private lateinit var translateSender: TranslateSender
    private lateinit var glasses: GlassesBridge

    /**
     * v1.0 offline OCR: the Korean recogniser reads Korean + Latin letters, the
     * Latin recogniser reads an English/European page better. Both bundled
     * models stay inside the APK, so nothing is downloaded.
     *
     * v0.9 used a lazy TextRecognizer field, which meant onDestroy created the
     * ML Kit client even in a session that never took a photo; here the clients
     * are created on the first photo only and closed only if they exist.
     */
    private var koreanOcr: TextRecognizer? = null
    private var latinOcr: TextRecognizer? = null
    private var cameraUri: Uri? = null
    private var ocrBusy = false

    /** v1.0 glasses: the pages last published and which one is being shown. */
    private var glassesPages: List<GlassesPage> = emptyList()
    private var glassesPageIndex = 0
    private val pageQueue = ArrayDeque<String>()

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "voice-turn") }
    private var micRetries = 0

    // ---------------------------------------------------------------- state
    private var bootStarted = false
    private var booted = false
    private var ttsSpeaking = false
    private var llmBusy = false
    private var generationSerial = 0
    private var speakSerial = 0
    private var lastAnswer = ""
    private var pendingChoice: List<LaunchableApp>? = null
    private var pausedByActivity = true

    /** v0.9: 촬영 → 복귀 → OCR → 5줄 보고서. The camera app is the one on the phone. */
    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { ok -> onPhotoTaken(ok) }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.RECORD_AUDIO] == true) {
            startBoot()
        } else {
            val message = "마이크 허용이 필요합니다. 화면에 뜨는 허용을 한 번만 눌러 주세요."
            showAnswer(message)
            setState("마이크 권한 필요", COLOR_WARN)
            speak(message)
            main.postDelayed({ requestPermissionsIfNeeded() }, 20_000)
        }
    }

    // ------------------------------------------------------------- lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()

        tts = TtsSpeaker(this).also {
            it.onSpeechDone = { main.post { onTtsFinished() } }
            it.init()
        }
        vosk = VoskSpeechEngine(this).also { engine ->
            engine.onStatus = { _, text -> runOnUiThread { if (!booted) setState(text, COLOR_IDLE) } }
            engine.onPartial = { partial -> heardText.text = partial }
            engine.onResult = { text -> main.post { onHeard(text) } }
            engine.onError = { reason -> main.post { onListenError(reason) } }
        }
        llm = LocalLlm(this).also { model ->
            model.onStatus = { _, text -> if (!booted) setState(text, COLOR_IDLE) }
        }
        governor = GovernorEngine(this)
        bluetooth = BluetoothAudioHelper(this)
        bluetooth.start()
        assistant = AssistantSession(this)
        notifier = AssistantNotifier(this)
        noteBridge = NoteBridge(this)
        translateSender = TranslateSender(this)
        glasses = GlassesBridge(this)
        setState("준비 중", COLOR_IDLE)
        showAnswer("손대지 마세요. 말로만 쓰는 화면입니다.")
        hintText.text = "준비되면 저절로 듣기 시작합니다"
        requestPermissionsIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        pausedByActivity = false
        // Back in front: the ongoing "come back" notification has done its job.
        notifier.hide()
        if (booted && !ttsSpeaking && !ocrBusy) main.postDelayed({ beginListening() }, 400)
    }

    override fun onPause() {
        super.onPause()
        pausedByActivity = true
        pauseListening()
        // v0.9: leaving for another app ("카카오톡 열어") leaves one notification
        // whose tap brings this screen back and it starts listening again.
        notifier.show()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        runIntentCommand()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            vosk.release()
        } catch (t: Throwable) {
            // engine already gone
        }
        try {
            llm.release()
        } catch (t: Throwable) {
            // engine already gone
        }
        tts.shutdown()
        bluetooth.stopReceiver()
        notifier.hide()  // no-op when the notification was never shown
        glasses.hide()
        // Only close what was actually created (v0.9 created the OCR client here
        // even when no photo was ever taken).
        koreanOcr?.close()
        latinOcr?.close()
        koreanOcr = null
        latinOcr = null
        worker.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }

    // ------------------------------------------------------------------- boot
    private fun requestPermissionsIfNeeded() {
        val missing = mutableListOf<String>()
        if (!has(Manifest.permission.RECORD_AUDIO)) missing.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !has(Manifest.permission.BLUETOOTH_CONNECT)
        ) {
            missing.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        // v0.9: the "come back from another app" notification needs this on 13+.
        // It is optional: refusing it only takes the notification away.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !has(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isEmpty()) {
            startBoot()
            return
        }
        try {
            permissionLauncher.launch(missing.toTypedArray())
        } catch (t: Throwable) {
            val message = "마이크 허용이 필요합니다. 설정에서 마이크를 허용해 주세요."
            showAnswer(message)
            setState("마이크 권한 필요", COLOR_WARN)
            speak(message)
        }
    }

    private fun has(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun startBoot() {
        if (bootStarted) return
        bootStarted = true
        val firstTime = !VoskModelInstaller.isInstalled(this) || !LlmModelInstaller.isInstalled(this)
        setState("준비 중", COLOR_IDLE)
        speak(
            if (firstTime) {
                "시작합니다. 처음 한 번은 준비에 시간이 걸립니다. 조금만 기다려 주세요."
            } else {
                "시작합니다."
            }
        )
        vosk.prepareAsync()
        llm.prepareAsync()
        pollReady()
    }

    private fun pollReady() {
        main.postDelayed({
            val voskDone = vosk.status == VoskStatus.READY || vosk.status == VoskStatus.FAILED
            val llmDone = llm.status == LlmStatus.READY || llm.status == LlmStatus.FAILED
            if (voskDone && llmDone) onEnginesReady() else pollReady()
        }, 600)
    }

    private fun onEnginesReady() {
        if (booted) return
        booted = true
        val hear = if (vosk.isReady()) {
            "음성인식이 준비됐습니다."
        } else {
            "음성인식을 열지 못했습니다. " + vosk.statusText
        }
        val brain = if (llm.isReady()) {
            "로컬 AI 준비됐습니다."
        } else {
            "로컬 AI는 아직 준비되지 않았습니다."
        }
        speak("$hear $brain 말씀하세요.")
        if (!vosk.isReady()) retryVosk()
        runIntentCommand()
    }

    /** A notification was tapped: come back and do the one thing it promised. */
    private fun runIntentCommand() {
        if (!booted) return  // onCreate with the extra runs it once engines are ready
        val command = intent?.getStringExtra(AssistantNotifier.EXTRA_COMMAND) ?: return
        intent?.removeExtra(AssistantNotifier.EXTRA_COMMAND)
        when (command) {
            AssistantNotifier.COMMAND_NEXT_TASK -> handleAssistant(AssistantCommand.NextTask)
            else -> resumeListening()
        }
    }

    private fun retryVosk() {
        main.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            if (vosk.isReady()) return@postDelayed
            vosk.prepareAsync()
            retryVosk()
        }, 15_000)
    }

    // ------------------------------------------------------------- listening
    private fun beginListening() {
        if (pausedByActivity || isFinishing || isDestroyed) return
        if (!booted || ttsSpeaking || ocrBusy) return
        // Never listen while the phone is still talking, or it hears itself.
        if (tts.isSpeaking) return
        if (!vosk.isReady()) {
            setState("음성인식 준비 안 됨", COLOR_WARN)
            return
        }
        val started = vosk.startListening(continuous = true)
        if (started) {
            micRetries = 0
            setState("듣는 중", COLOR_LISTEN)
            hintText.text = "말씀하세요. 끝나면 알아서 알아듣습니다"
        } else if (micRetries++ < 6) {
            main.postDelayed({ beginListening() }, 350)
        } else {
            // The app must never stay deaf after a phone call took the mic:
            // keep trying slowly instead of giving up silently.
            setState("마이크 기다리는 중", COLOR_WARN)
            hintText.text = "마이크를 다시 잡는 중입니다"
            micRetries = 0
            main.postDelayed({ beginListening() }, 5_000)
        }
    }

    private fun pauseListening() {
        try {
            vosk.cancel()
        } catch (t: Throwable) {
            // already stopped
        }
    }

    private fun resumeListening() {
        if (pausedByActivity || isFinishing || isDestroyed) return
        if (!booted || ttsSpeaking) return
        main.postDelayed({ beginListening() }, 250)
    }
    private fun onListenError(reason: String) {
        if (reason.contains("중단")) return
        setState("다시 듣는 중", COLOR_WARN)
        main.postDelayed({ resumeListening() }, 500)
    }

    // ----------------------------------------------------------------- a turn
    private fun onHeard(text: String) {
        val heard = text.trim()
        heardText.text = if (heard.isEmpty()) "" else "들은 말 · $heard"
        if (heard.isEmpty()) {
            resumeListening()
            return
        }

        if (LlmText.isStopCommand(heard)) {
            stopEverything()
            return
        }

        // v1.0: 안경 모드 · 노트로 넘기기 · 번역 앱으로 넘기기는 코드가 정한다.
        // These run before the assistant grammar so "노트에 저장" is a note, and
        // before the app router so "번역 앱 열어" is not a random app search.
        GlassesFormatter.modeCommand(heard)?.let {
            handleGlassesMode(it)
            return
        }
        NoteCommandParser.parse(heard)?.let {
            handleNote(it)
            return
        }
        TranslateCommandParser.parse(heard)?.let {
            handleTranslate(it)
            return
        }

        // v0.9: 기억 · 할 일 · 다음 행동 · 보고서는 코드가 정한다 (모델이 아니라).
        // This runs before the app-choice prompt so "완료" is never read as an app name.
        val assist = VoiceAssistant.parse(heard)
        if (assist != null) {
            pendingChoice = null
            handleAssistant(assist)
            return
        }

        // A pending "1번/2번, 예/아니오" question owns this sentence.
        val choice = pendingChoice
        if (choice != null && !LlmText.isStopCommand(heard)) {
            handleChoice(heard, choice)
            return
        }

        val plan = VoiceRouter.plan(heard)
        when (plan.route) {
            VoiceRouter.Route.EMPTY -> resumeListening()

            VoiceRouter.Route.STOP -> stopEverything()

            VoiceRouter.Route.SETTINGS -> {
                speak("설정과 진단 화면을 엽니다.")
                main.postDelayed({
                    try {
                        startActivity(Intent(this, MainActivity::class.java))
                    } catch (t: Throwable) {
                        speak("설정 화면을 열지 못했습니다.")
                    }
                }, 700)
            }

            VoiceRouter.Route.STATUS -> speak(statusSpeech())

            VoiceRouter.Route.REPEAT -> {
                if (lastAnswer.isBlank()) speak("아직 대답한 것이 없습니다.")
                else speak(lastAnswer)
            }

            VoiceRouter.Route.CAMERA -> capturePhoto()

            VoiceRouter.Route.APP_LIST -> speak(governor.appIndexSummary())

            VoiceRouter.Route.APP_OPEN -> openApp(heard, plan.appQuery)

            VoiceRouter.Route.QUESTION -> askLocalAi(heard)
        }
    }

    // ------------------------------------------------------ v1.0 note & apps
    /** "안경 모드 켜/꺼/안경 모드" — the subtitle mirror toggle. */
    private fun handleGlassesMode(cmd: GlassesModeCommand) {
        when (cmd) {
            GlassesModeCommand.ON -> {
                glasses.setEnabled(true)
                speak(GlassesFormatter.modeOnSpeech())
            }

            GlassesModeCommand.OFF -> {
                glasses.setEnabled(false)
                speak(GlassesFormatter.modeOffSpeech())
            }

            GlassesModeCommand.STATUS -> {
                if (!glasses.isEnabled()) {
                    glasses.setEnabled(true)
                    speak(GlassesFormatter.modeOnSpeech())
                } else {
                    speak(GlassesFormatter.modeStateSpeech(true))
                }
            }
        }
    }

    /** "노트에 저장" — keep it in assistant.db, then hand it to Samsung Notes. */
    private fun handleNote(cmd: NoteCommand.Save) {
        val body = NoteText.bodyFor(cmd.content, lastAnswer, assistant.lastReport?.text.orEmpty())
        if (body.isBlank()) {
            speak(NoteText.askSpeech())
            return
        }
        if (llmBusy) {
            generationSerial++
            llm.cancel()
            llmBusy = false
        }
        assistant.storeNote(body)
        setState("노트로 보내는 중", COLOR_THINK)
        val target = noteBridge.send(body)
        val speech = when (target) {
            NoteTarget.SAMSUNG_NOTES -> NoteText.sentToSamsungNotesSpeech(body)
            NoteTarget.NOTE_APP -> NoteText.sentToNoteAppSpeech(body)
            NoteTarget.SHARE_SHEET -> NoteText.sentToShareSheetSpeech(body)
            NoteTarget.FAIL -> NoteText.failedSpeech()
        }
        // The body stays on screen (and spoken) so nothing is lost if the notes
        // app cannot open.
        speak(speech, body)
    }

    /** "파파고로 보내" — hand the camera's text to the translate app. */
    private fun handleTranslate(cmd: TranslateCommand.Send) {
        val text = cmd.content.ifBlank { assistant.lastOcrText.trim() }
        val used = translateSender.send(cmd.app, text)
        if (used == null) {
            speak(TranslateCommandParser.missingSpeech())
            return
        }
        speak(
            TranslateCommandParser.sentSpeech(used, text.isNotBlank()),
            if (text.isNotBlank()) text else null
        )
    }

    // ------------------------------------------------------ v0.9 assistant
    /** 기억 · 할 일 · 다음 할 일 · 보고서: database work the model must not do. */
    private fun handleAssistant(cmd: AssistantCommand) {
        if (llmBusy) {
            generationSerial++
            llm.cancel()
            llmBusy = false
        }
        setState("처리 중", COLOR_THINK)
        val result = try {
            assistant.handle(cmd)
        } catch (t: Throwable) {
            BrainResult(
                "ASSIST_ERROR",
                "처리하지 못했습니다",
                "요청을 처리하지 못했습니다: ${t.javaClass.simpleName}\n\n다시 말해 주세요.",
                "처리하지 못했습니다. 다시 말해 주세요."
            )
        }
        lastAnswer = result.spoken
        speak(result.spoken, result.body)
    }

    private fun askLocalAi(question: String) {
        if (llmBusy) {
            // Barge-in: a new question replaces the one being answered.
            generationSerial++
            llm.cancel()
        }
        if (!llm.isReady()) {
            speak("로컬 AI가 준비되지 않았습니다. " + shortReason(llm.statusText))
            return
        }
        llmBusy = true
        setState("생각 중", COLOR_THINK)
        hintText.text = "잠깐 생각합니다. 멈추려면 멈춰라고 말하세요"
        val serial = ++generationSerial
        worker.execute {
            val answer = llm.ask(question)
            main.post {
                if (serial != generationSerial) return@post
                llmBusy = false
                if (answer.isBlank()) {
                    speak("대답을 만들지 못했습니다. " + shortReason(llm.statusText))
                } else {
                    lastAnswer = answer
                    speak(answer)
                }
            }
        }
    }

    private fun openApp(heard: String, query: String) {
        val decision = governor.decide(heard)
        when (decision.verdict) {
            Verdict.ALLOW -> {
                val intent = decision.launchIntent
                if (intent != null) {
                    try {
                        startActivity(intent)
                        speak("${decision.label} 열었습니다.")
                    } catch (t: Throwable) {
                        speak("${decision.label} 앱을 열지 못했습니다.")
                    }
                } else {
                    speak("${decision.label} 실행 화면을 찾지 못했습니다.")
                }
            }

            Verdict.BLOCK -> speak("금융이나 결제 앱은 말로 열지 않습니다.")

            Verdict.FAIL -> {
                val candidates = governor.appCandidates(heard, 3)
                if (candidates.size >= 2) {
                    askChoice(candidates)
                } else if (candidates.size == 1) {
                    val only = candidates.first()
                    speak("${only.label} 앱을 찾았습니다. 맞으면 예, 아니면 아니오라고 말하세요.")
                    pendingChoice = candidates
                } else {
                    speak("그 이름의 앱을 찾지 못했습니다. " + shortReason(query))
                }
            }
        }
    }

    // --------------------------------------------------------------- choices
    private fun askChoice(candidates: List<LaunchableApp>) {
        pendingChoice = candidates
        speak(VoiceChoice.question(candidates.map { it.label }))
    }

    private fun handleChoice(heard: String, candidates: List<LaunchableApp>) {
        val result = VoiceChoice.parse(heard, candidates.size)
        when (result.kind) {
            VoiceChoice.Kind.NUMBER -> {
                pendingChoice = null
                launchCandidate(candidates[result.number - 1])
            }

            VoiceChoice.Kind.YES -> {
                pendingChoice = null
                launchCandidate(candidates.first())
            }

            VoiceChoice.Kind.NO -> {
                pendingChoice = null
                speak("알겠습니다. 취소했습니다.")
            }

            VoiceChoice.Kind.NONE -> {
                val plan = VoiceRouter.plan(heard)
                if (plan.route == VoiceRouter.Route.QUESTION || plan.route == VoiceRouter.Route.APP_OPEN) {
                    pendingChoice = null
                    onHeard(heard)
                    return
                }
                speak("다시 말해 주세요. " + VoiceChoice.question(candidates.map { it.label }))
            }
        }
    }

    private fun launchCandidate(app: LaunchableApp) {
        try {
            startActivity(governor.launchIntentFor(app))
            speak("${app.label} 열었습니다.")
        } catch (t: Throwable) {
            speak("${app.label} 앱을 열지 못했습니다.")
        }
    }

    // ------------------------------------------------------------------ stop
    private fun stopEverything() {
        generationSerial++
        llm.cancel()
        speakSerial++
        ttsSpeaking = false
        tts.stop()
        pageQueue.clear()
        pauseListening()
        llmBusy = false
        setState("멈춤", COLOR_STOP)
        main.postDelayed({ speak("멈췄습니다.") }, 120)
    }

    // ------------------------------------------------------------------ speak
    private fun speak(text: String, display: String? = null) {
        val spoken = SubtitleHud.clean(text)
        if (spoken.isEmpty()) {
            resumeListening()
            return
        }
        pauseListening()
        ttsSpeaking = true
        setState("말하는 중", COLOR_SPEAK)
        showAnswer(display ?: spoken)
        HudMirror.publish(this, "말하는 중", heardText.text.toString().removePrefix("들은 말 · "), spoken)

        // v1.0: 안경 모드면 같은 대답을 18자·3줄 자막으로도 내보내고, 페이지가
        // 여럿이면 세 줄씩 차례로 읽는다(화면과 안경이 같은 순서).
        glassesPages = if (glasses.isEnabled()) GlassesFormatter.pages(spoken) else emptyList()
        glassesPageIndex = 0
        pageQueue.clear()
        if (glassesPages.isNotEmpty()) {
            glasses.publish("말하는 중", spoken)
            if (glassesPages.size > 1) {
                glassesPages.drop(1).forEach { page -> pageQueue.addLast(page.lines.joinToString(" ")) }
            }
        }

        val first = if (glassesPages.size > 1) glassesPages.first().lines.joinToString(" ") else spoken
        val serial = ++speakSerial
        val useSco = bluetooth.isScoConnected()
        tts.speak(first, useSco)
        // Watchdog: if the TTS engine never reports "done" (no voice, killed),
        // listening must still come back by itself.
        scheduleTtsWatchdog(serial, first)
    }

    /** The TTS fallback timer, shared by the first page and the pages after it. */
    private fun scheduleTtsWatchdog(serial: Int, spoken: String) {
        val estimated = (1_500 + spoken.length * 180L).coerceAtMost(20_000L)
        main.postDelayed({
            if (serial == speakSerial && ttsSpeaking) {
                // TTS never said it finished: stop it so the microphone does not
                // record the phone's own voice, then listen again.
                tts.stop()
                ttsSpeaking = false
                pageQueue.clear()
                resumeListening()
            }
        }, estimated)
    }

    private fun onTtsFinished() {
        if (!ttsSpeaking) {
            if (booted) resumeListening()
            return
        }
        // More subtitle pages to read: keep the same turn going, no listening in
        // between, and move the glasses/notification to the next page.
        val next = pageQueue.removeFirstOrNull()
        if (next != null) {
            glassesPageIndex++
            if (glassesPages.isNotEmpty()) glasses.publishPage("말하는 중", glassesPages, glassesPageIndex)
            val serial = ++speakSerial
            tts.speak(next, bluetooth.isScoConnected())
            scheduleTtsWatchdog(serial, next)
            return
        }
        ttsSpeaking = false
        resumeListening()
    }

    // ------------------------------------------------------------------ camera
    /** v0.9: 촬영 → 복귀 → OCR → 5줄 보고서 → assistant.db. */
    private fun capturePhoto() {
        val dir = File(cacheDir, "ocr").apply { mkdirs() }
        val file = File(dir, "ocr_${System.currentTimeMillis()}.jpg")
        val uri = try {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        } catch (t: Throwable) {
            null
        }
        if (uri == null) {
            speak(VoiceAssistant.cameraFailedSpeech())
            return
        }
        cameraUri = uri
        try {
            takePictureLauncher.launch(uri)
            showAnswer("카메라를 엽니다.\n명판이나 안내문을 찍고 확인을 누르면\n돌아와서 한글과 영어를 함께 읽습니다.")
            setState("카메라", COLOR_IDLE)
        } catch (t: Throwable) {
            speak(VoiceAssistant.cameraFailedSpeech())
        }
    }

    private fun onPhotoTaken(ok: Boolean) {
        val uri = cameraUri
        if (!ok || uri == null) {
            speak(VoiceAssistant.cameraCancelledSpeech())
            return
        }
        readPhoto(uri)
    }

    private fun readPhoto(uri: Uri) {
        ocrBusy = true
        setState("글자 읽는 중", COLOR_THINK)
        showAnswer("사진에서 글자를 읽고 있습니다.\n기기 안에서만 처리하며 인터넷은 쓰지 않습니다.")
        worker.execute {
            val bitmap = decodeBitmap(uri)
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (bitmap == null) {
                    ocrBusy = false
                    speak("사진을 열지 못했습니다. 다시 찍어 주세요.")
                    return@post
                }
                runOcr(bitmap)
            }
        }
    }

    private fun runOcr(bitmap: Bitmap) {
        val input = InputImage.fromBitmap(bitmap, 0)
        try {
            koreanRecognizer().process(input)
                .addOnSuccessListener { korean -> readLatinToo(input, korean.text) }
                .addOnFailureListener { e -> onOcrFailed(e) }
        } catch (t: Throwable) {
            onOcrFailed(t)
        }
    }

    private fun koreanRecognizer(): TextRecognizer =
        koreanOcr ?: TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
            .also { koreanOcr = it }

    private fun latinRecognizer(): TextRecognizer =
        latinOcr ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .also { latinOcr = it }

    /** v1.0: the same photo also goes through the Latin model, then both merge. */
    private fun readLatinToo(input: InputImage, koreanText: String) {
        try {
            latinRecognizer().process(input)
                .addOnSuccessListener { latin -> onOcrTexts(koreanText, latin.text) }
                .addOnFailureListener { onOcrTexts(koreanText, "") }
        } catch (t: Throwable) {
            onOcrTexts(koreanText, "")
        }
    }

    /**
     * v1.0: 한글 + 영문 OCR 결과를 합친 뒤, 명판이면 5줄 보고서, 일반 문서면
     * 폰 안 AI의 쉬운 한글 3줄 정리로 간다.
     */
    private fun onOcrTexts(koreanText: String, latinText: String) {
        val merged = OcrMerge.merge(koreanText, latinText)
        if (merged.isEmpty) {
            ocrBusy = false
            speak(DocumentReader.emptySpeech())
            return
        }
        when (DocumentReader.classify(merged.text)) {
            DocumentKind.FIELD_NAMEPLATE -> {
                ocrBusy = false
                val result = assistant.onCameraText(merged.text)
                lastAnswer = result.spoken
                speak(result.spoken, result.body)
            }

            DocumentKind.DOCUMENT -> summarizeDocument(merged.text)
        }
    }

    /** 일반/외국어 문서: 온디바이스 0.5B가 쉬운 한국어 3줄로 정리한다. */
    private fun summarizeDocument(text: String) {
        assistant.rememberOcrText(text)
        setState("문서 정리 중", COLOR_THINK)
        showAnswer(
            "사진에서 글자를 읽었습니다.\n쉬운 말 세 줄로 정리합니다.\n기기 안에서만 처리하며 인터넷은 쓰지 않습니다."
        )
        if (!llm.isReady()) {
            ocrBusy = false
            val lines = DocumentReader.fallbackSummary(text)
            if (lines.isEmpty()) {
                speak(DocumentReader.emptySpeech())
                return
            }
            assistant.storeSummary(text, lines)
            lastAnswer = DocumentReader.summarySpeech(lines)
            speak(
                DocumentReader.fallbackSpeech(lines),
                DocumentReader.body(text, lines, DocumentKind.DOCUMENT, fromModel = false)
            )
            return
        }
        if (llmBusy) {
            generationSerial++
            llm.cancel()
        }
        llmBusy = true
        val serial = ++generationSerial
        worker.execute {
            val raw = llm.summarizeDocument(text)
            main.post {
                if (serial != generationSerial) return@post
                llmBusy = false
                ocrBusy = false
                var lines = DocumentReader.normalizeSummary(raw)
                val fromModel = lines.isNotEmpty()
                if (!fromModel) lines = DocumentReader.fallbackSummary(text)
                if (lines.isEmpty()) {
                    speak(DocumentReader.emptySpeech())
                    return@post
                }
                assistant.storeSummary(text, lines)
                lastAnswer = DocumentReader.summarySpeech(lines)
                speak(
                    if (fromModel) DocumentReader.summarySpeech(lines)
                    else DocumentReader.fallbackSpeech(lines),
                    DocumentReader.body(text, lines, DocumentKind.DOCUMENT, fromModel)
                )
            }
        }
    }

    private fun onOcrFailed(e: Throwable) {
        ocrBusy = false
        val detail = "${e.javaClass.simpleName} ${e.message ?: ""}".trim()
        speak(
            "글자 인식에 실패했습니다.",
            "글자 인식 실패\n\n$detail\n\n다시 찍으려면 화면의 사진을 누르세요."
        )
    }

    private fun decodeBitmap(uri: Uri): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / sample > 2000) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    } catch (t: Throwable) {
        null
    }

    // ------------------------------------------------------------------- hud
    private fun setState(label: String, color: Int) {
        stateText.text = "● $label"
        stateText.setTextColor(color)
        HudMirror.publish(this, label, "", answerText.text.toString())
    }

    private fun showAnswer(text: String) {
        answerText.text = text
        root.post { scrollToTop() }
    }

    private fun scrollToTop() {
        answerScroll.scrollTo(0, 0)
    }

    private fun statusSpeech(): String = buildString {
        append("지금은 ")
        append(stateText.text.toString().removePrefix("● ").trim().ifEmpty { "대기" })
        append(" 상태입니다. ")
        append(if (llm.isReady()) "로컬 AI는 준비됐습니다. " else "로컬 AI는 준비되지 않았습니다. ")
        if (lastAnswer.isNotBlank()) append("마지막 대답은 ").append(SubtitleHud.clip(lastAnswer, 60)).append(" 입니다.")
        else append("아직 대답한 것이 없습니다.")
    }

    private fun shortReason(text: String): String {
        val cleaned = SubtitleHud.clean(text)
        return SubtitleHud.clip(cleaned, 60)
    }

    // -------------------------------------------------------------------- ui
    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(18), dp(20), dp(18), dp(12))
        }

        stateText = TextView(this).apply {
            textSize = 32f
            setTextColor(COLOR_IDLE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            // Voice is the normal way into settings; this long press is for a
            // helper standing next to the phone.
            setOnLongClickListener {
                try {
                    startActivity(Intent(this@SimpleVoiceActivity, MainActivity::class.java))
                } catch (t: Throwable) {
                    // ignore
                }
                true
            }
        }

        heardText = TextView(this).apply {
            textSize = 24f
            setTextColor(Color.parseColor("#BBBBBB"))
            maxLines = 3
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(6))
        }

        answerText = TextView(this).apply {
            textSize = 44f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setLineSpacing(dp(6).toFloat(), 1.0f)
        }
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.BLACK) }
        scroll.addView(answerText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        answerScroll = scroll

        hintText = TextView(this).apply {
            textSize = 22f
            setTextColor(Color.parseColor("#888888"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }

        micButton = Button(this).apply {
            text = "말하기"
            textSize = 30f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1565C0"))
            }
            setOnClickListener {
                if (vosk.isListening()) {
                    pauseListening()
                    setState("쉬는 중", COLOR_IDLE)
                } else {
                    ttsSpeaking = false
                    tts.stop()
                    beginListening()
                }
            }
        }

        stopButton = Button(this).apply {
            text = "멈춰"
            textSize = 26f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#B71C1C"))
            }
            setOnClickListener { stopEverything() }
        }

        cameraButton = Button(this).apply {
            text = "사진"
            textSize = 22f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#37474F"))
            }
            setOnClickListener { capturePhoto() }
        }

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(stopButton, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginEnd = dp(8) })
            addView(cameraButton, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginStart = dp(8) })
        }

        root.addView(stateText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(heardText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        root.addView(hintText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(micButton, LinearLayout.LayoutParams(dp(170), dp(170)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(10)
        })
        root.addView(buttonRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        setContentView(root)

        try {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                )
        } catch (t: Throwable) {
            // older window manager: full screen is a bonus, not a requirement
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
    ).toInt()

    companion object {
        private val COLOR_LISTEN = Color.parseColor("#69F0AE")
        private val COLOR_THINK = Color.parseColor("#FFD54F")
        private val COLOR_SPEAK = Color.parseColor("#4FC3F7")
        private val COLOR_STOP = Color.parseColor("#FF8A80")
        private val COLOR_WARN = Color.parseColor("#FFAB40")
        private val COLOR_IDLE = Color.parseColor("#B0BEC5")
    }
}
