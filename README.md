# 통합 로컬 AI v1.0 — 삼성 노트로 넘기기 · 한글+영문 OCR · 쉬운 3줄 정리 · 번역 앱 연결 · 안경 자막

`app-debug.apk` → 배포 자산 이름 **TechNote_S26_v1.0.0-integrated.apk** (45 MB 분할 조각 + APK_JOIN_README.txt)
버전: `1.0.0-integrated` (versionCode 10) · 패키지: `com.technote.governor.step01`

**v1.0.0-integrated (2026-12-13)** — v0.9(`a2f2bc4`) 위에 올린 단일 기준선 빌드입니다.

- **삼성 노트로 바로 넘기기**: `노트 저장 [내용]` · `삼성 노트 정리` · `노트에 저장` · `노트로 보내`.
  내용을 말하지 않으면 **방금 만든 5줄 보고서 / 번역 / 요약 / 마지막 대답**을 그대로 넘깁니다.
  `assistant.db`(종류 `노트`)에 먼저 남기고 → 삼성 노트 `ACTION_SEND` → 없으면 노트 API →
  없으면 공유 시트. 저장 버튼은 삼성 노트 화면에서 마무리합니다(안드로이드 제약, 실기기 **UNVERIFIED**).
- **카메라: 한글 + 영문 OCR**: 같은 사진을 한글 인식기와 라틴 인식기로 두 번 읽어 합칩니다
  (`OcrMerge`). 모델은 둘 다 APK 안에 있어 다운로드가 없습니다.
- **명판이면 5줄 보고서, 문서면 쉬운 3줄**: 분류는 코드가 합니다(`DocumentReader`).
  일반·외국어 문서는 폰 안 0.5B 모델이 **쉬운 한국어 3줄**로 정리해 큰 글씨로 띄우고 읽어 줍니다.
  모델이 없으면 지어내지 않고 읽은 글 그대로 보여 줍니다.
- **번역 앱 연결**: `번역 앱 열어` · `파파고로 보내` · `구글 번역으로 보내` → 읽은 글자를
  파파고(`com.naver.labs.translator`) 또는 구글 번역(`com.google.android.apps.translate`)으로 넘깁니다.
- **안경 자막**: `안경 모드 켜/꺼`로 토글. 대답을 **한 줄 18자 안팎 · 최대 3줄**로 잘라 자막 알림
  (`안경 자막 1/3`)으로 보내고, 긴 답은 3줄씩 차례로 표시·낭독합니다(`GlassesFormatter`).
  실제 Rokid/Even 하드웨어 표시는 **UNVERIFIED**입니다.
- **앱 라우터 보강**: 삼성 노트·파파고·번역·하이 로키드·로키드·이븐·글라스·안경·브이380·에스제이캠·
  아오추안·내 파일·파일스·캘린더·카카오톡 등을 한국어 별칭으로 엽니다. 금융 앱 차단은 그대로입니다.
- 검증: 클린 `assembleDebug` 2회(바이트 동일) · 단위 테스트 **155개** 통과(신규 `IntegratedV100Test` 23) ·
  `lintDebug` **0 errors** · APK **495,780,099 bytes** · SHA-256 `38e9c9a9…1684` · `INTERNET` 권한 **0건** ·
  debug 서명 동일(v0.2~v0.9, 덮어 설치 시 DB 유지). 실기기 항목은 **UNVERIFIED**.
  자세한 내용은 `dist/RELEASE_NOTES_v1.0.0-integrated.md`와
  `dist/BUILD_EVIDENCE_v1.0.0-integrated.txt`.

---

## (이전 기록) 통합 로컬 AI v0.9 — 말로 하는 기억·할 일·다음 행동 · 손 안 대는 복귀 · 현장 5줄 보고서

`app-debug.apk` → 배포 자산 이름 **TechNote_S26_v0.9.0-assistant.apk** (45 MB 12조각 + APK_JOIN_README.txt)
버전: `0.9.0-assistant` (versionCode 9) · 패키지: `com.technote.governor.step01`

**v0.9.0-assistant (2026-12-13)** — v0.8(`9a923361`) 위에 올린 단일 기준선 빌드입니다.

- **말로 하는 기억·할 일·다음 행동**: `기억해 …` / `기억 알려줘` / `기억 찾아줘 …` /
  `할 일 추가 …` / `오늘 할 일`(미완료 중 **딱 1개**) / `완료`(방금 안내한 그 일만 완료 후 다음 1개) /
  `오늘 브리핑`. 결과가 중요한 문장은 **모델이 아니라 코드**가 판정합니다(`VoiceAssistant`,
  JVM 테스트 19건). DB는 새로 만들지 않고 기존 `assistant.db`·`lifeos.db`를 그대로 씁니다.
- **현장 5줄 보고서 + 카메라**: 화면의 **"사진"** 버튼(또는 `카메라`) → 찍고 돌아오면 오프라인 한글
  OCR → `[1.모델][2.에러/증상][3.예상원인][4.점검순서][5.조치메모]` 5줄로 정리해 저장하고 짧게 읽어 줍니다.
- **다른 앱에서 손 없이 복귀**: 다른 앱으로 나가면 지속 알림 1개("탭하면 바로 듣기 시작합니다",
  "다음 할 일" 버튼 포함). 탭하면 음성 화면이 앞으로 오면서 저절로 다시 듣습니다.
  **한계(정직하게)**: Android 12+는 백그라운드 마이크를 막으므로 다른 앱 위에서 "피클 돌아가"를
  **말로** 듣지는 못합니다(상시 마이크 없음). 복귀는 알림·앱 아이콘·설정 화면 경로입니다.
- 검증: 클린 `assembleDebug` 성공 · 단위 테스트 **132개** 통과 · `lintDebug` **0 errors** ·
  APK **495,738,505 bytes** · SHA-256 `68916ab3…` · `INTERNET` 권한 **0건** ·
  debug 서명 동일(v0.2~v0.8, 덮어 설치 시 DB 유지). 실기기 항목은 **UNVERIFIED**.
  자세한 내용은 `dist/RELEASE_NOTES_v0.9.0-assistant.md`와
  `dist/BUILD_EVIDENCE_v0.9.0-assistant.txt`.

---

## (이전 기록) 통합 로컬 AI v0.8 — 진짜 온디바이스 한국어 LLM · 손 안 대는 연속 음성 · 큰 글씨 HUD

`app-debug.apk` → 배포 자산 이름 **TechNote_DEVICE_TEST_LG_VELVET.apk** (또는 `TechNote_S26_v0.8.0-localai.apk`)
버전: `0.8.0-localai` (versionCode 8) · 패키지: `com.technote.governor.step01`

**v0.8.0-localai (2026-12-12)** — v0.7(`a562b4d`) 위에 올린 단일 기준선 빌드입니다.

- **진짜 로컬 LLM**: llama.cpp v1.1.1 + HyperCLOVA X SEED Text Instruct 0.5B (Q4_K_M GGUF)를
  APK 안에 넣었습니다. `assets/llm/model.gguf`(368,182,560 bytes, SHA-256
  `a3c309d7…2ddbe`), `files/llm/`로 한 번 복사한 뒤 다시 해시 검증합니다.
  **`INTERNET` 권한 0건** — 폰은 아무것도 내려받지 않습니다. 자세한 내용은
  `dist/RELEASE_NOTES_v0.8.0-localai.md`.
- **손 안 대는 음성**: 앱을 열면 스스로 듣고, 답하고, 다시 듣습니다. TTS가 말하는 동안에만
  마이크를 쉬고, 발화가 끝나면 저절로 재청취합니다. `예/아니오`, `1번/2번` 선택도 말로 합니다.
- **큰 글씨 HUD**: 검은 배경 + 44sp 글씨. 같은 문자열을 `files/hud/current.txt`와
  브로드캐스트 `com.technote.governor.HUD_UPDATE`로 내보내 안경·모니터 미러링에 대비합니다.
- **개발자 로그 제거**: 기본 화면에는 영어 디버그 줄이 없습니다. 전체 기능·진단은 `설정`이라고
  말하거나 상태 줄을 길게 눌러 들어갑니다(별도 화면, 런처 아이콘 하나).
- 검증: `assembleDebug` 성공 · 단위 테스트 113개 통과 · `lintDebug` 0 errors · APK 524,239,273 bytes.
  실기기(S26) 추론 속도·연속 듣기·TTS 타이밍·블루투스 SCO는 **UNVERIFIED**입니다.
- 모델 라이선스: HyperCLOVA X SEED Model License Agreement (Copyright © NAVER Corp.),
  **Powered by HyperCLOVA X.** 전문은 `model/HYPERCLOVAX-LICENSE.txt`와 APK `assets/llm/` 안에 있습니다.

---

## (이전 기록) 통합 로컬 AI v0.6 — 안전 상태기계 · 해시체인 증거 · 5줄 현장 보고서 · 루틴·브리핑 · 화면 읽기 · 앱 제어 · 오프라인

`app-debug.apk` → 배포 자산 이름 **TechNote_DEVICE_TEST_LG_VELVET.apk**
버전: `0.6.0-lifeos` (versionCode 6) · 패키지: `com.technote.governor.step01`

v0.5(`0.5.0-hwcheck`, `29dd44a`)와 **같은 저장소·같은 단일 기준선**을 올린 빌드입니다.
새 프로젝트나 V2/FINAL2가 아니라 `29dd44a` 위에 v0.6 기능을 더했습니다.
서명 인증서가 v0.2~v0.5와 같아서(debug, SHA-256 `c0b5a2a9…`) **덮어 설치하면 기존
`assistant.db`(할 일·기억)와 `evidence.db` 증거 로그가 그대로 남습니다.**

## v0.6에서 새로 구현된 것

### 1. 안전 상태기계 + 해시체인 증거 로그 (`GovernorStateMachine`, `EvidenceChain`/`EvidenceLogger`)
- 모든 명령은 `IDLE → LOCKED → EVIDENCE → VALIDATE → IDLE` 순서를 코드로 통과합니다.
  순서를 건너뛰는 전이는 **거부되고 기록**되며(화면 상태줄에 `거부 N회`), 결과를 검증하지
  않은 단계는 성공으로 표시하지 않습니다.
- **STOP**은 버튼 또는 `멈춰 / 취소 / 중단 / 그만 / 정지 / stop`(정확히 그 형태일 때)으로:
  음성인식 취소 · TTS 즉시 정지 · 연쇄 실행의 남은 단계 폐기 · 접근성 화면 동작 중지 ·
  블루투스 SCO 해제를 한 번에 합니다. STOP은 세대(generation)를 올리므로 이미 예약된
  단계는 자신이 옛 세대임을 보고 아무 것도 하지 않습니다.
- 증거 로그는 `prev_sha256`을 이어받는 **SHA-256 해시 체인**입니다. 각 기록의 해시는
  이전 기록의 해시를 포함하므로 한 글자만 바뀌어도 그 기록과 다음 기록의 연결이 끊깁니다.
  `백업 탭 → 무결성 검사`가 전체 체인을 다시 계산해 첫 불일치 지점(#id)을 알려 줍니다.
  v0.5 이전 기록(prev 없음)은 예전 방식의 기록별 해시로 검증해, 업그레이드해도 읽힙니다.

### 2. LG 현장 수리 통합 (`TechNoteFieldEngine`)
- **오프라인 오류코드 사전 27종**: 드럼세탁기·건조기·워시타워 `OE, IE, UE, dE, dE1, dE2,
  LE, FE, PE, tE, CL, CE, E1, E3`, 에어컨 `CH01, CH02, CH05, CH10, CH21, CH38, CH61`,
  냉장고 `Er FF, Er dH, Er CO, Er rS, Er FS, Er IF`. 각 코드마다 원인 요약 + 현장 점검 순서.
  같은 코드도 모델·연식에 따라 다를 수 있어 3번째 줄에 항상 매뉴얼 코드표 우선 확인을 붙입니다.
- **명판/에러 OCR → 5줄 표준 보고서 자동 추출**: 사진에서 읽은 글자(또는 붙여넣은 글자)에서
  모델명·에러코드·증상 키워드를 정규식으로 뽑아
  `[1. 모델] [2. 에러/증상] [3. 예상원인] [4. 점검순서] [5. 조치메모]` 5줄을 만듭니다.
  만들 때 **클립보드 자동 복사 + 기억 DB(5줄보고) 저장 + 음성 안내**를 한 번에 처리하고,
  현장 탭에서 다시 복사·저장·음성 안내할 수 있습니다.

### 3. 고용량 LLM 없는 생활·기억·루틴 엔진 (`LifeAssistantEngine`)
- **루틴**: 아침 / 출근 / 현장 / 약복용 / 저녁 기본 루틴 + 사용자 추가. `루틴 목록`,
  `아침 루틴 완료`, `루틴 등록 저녁운동 스트레칭, 정리정돈` 또는 루틴 탭 1탭 완료.
- **오늘 브리핑**: `오늘 브리핑해줘` → 날짜·루틴 진행·남은 할 일·오늘 기억·최근 현장 기록·
  안전 상태를 화면과 음성으로 한 번에.
- **똑똑한 기억 검색**: 부분일치(관리 → 관리비), 키워드 분리, 동의어(주차→주차장·파킹,
  약→약국·처방, 에러→오류·코드), 철자 유사(냉장구→냉장고)로 기억·할 일을 찾습니다.
- **연쇄 제어 8단계**: `~하고/~고` 복합 명령을 나눠 순차 실행하고 단계마다 증거를 남깁니다.
  `사진 읽고 5줄 정리해서 기억해`는 사진 선택을 기다린 뒤 OCR이 끝나면 나머지 단계를 이어서
  실행합니다. STOP이면 남은 단계는 버려집니다.

### 4. 화면
- 탭이 6개로 늘었습니다: `오늘 · 작업 · 기억 · 백업` + **`현장 · 5줄 보고서`** + **`루틴 · 브리핑`**.
- 상태줄에 `안전: 상태 IDLE · 세대 N · 전이 M회`, `증거 체인: 정상 N건`, 루틴 진행이 표시됩니다.

## v0.5에서 구현된 것 — 🔧 하드웨어 자가점검 (실측)

오늘 탭의 **`전체 하드웨어 점검 실행`** 버튼(또는 "하드웨어 점검해줘") 한 번으로 8개 영역을
실제 Android API로 측정하고, 항목별 `PASS / FAIL / NEEDS_PERMISSION / UNAVAILABLE`과
실측값(숫자·모델명·연결 기기명)을 화면에 표시합니다.

| 영역 | 실제 호출 | 표시하는 실측값 |
|---|---|---|
| 기기·OS | `Build.*` | 제조사·모델·device·product·hardware, Android 릴리스/API, 보안 패치, ABI(64비트) |
| 메모리·저장소·배터리 | `ActivityManager.MemoryInfo`, `StatFs`, `ACTION_BATTERY_CHANGED` | 총/가용 RAM MB, lowMemory, 저장소 전체/여유/사용 %, 잔량 %, 충전 상태·전원·온도·건강 |
| 네트워크(오프라인) | `ConnectivityManager` + `NetworkCapabilities` | Wi-Fi/셀룰러/이더넷/VPN/오프라인, 인터넷 검증 여부 |
| 오디오·마이크·TTS | `AudioManager.getDevices`, `AudioRecord` 실캡처, `TextToSpeech` | 입출력 장치 목록, 1초 16kHz PCM의 RMS·최대 진폭(디지털 무음이면 FAIL), TTS 초기화·ko-KR 지원·엔진 |
| 블루투스 | `BluetoothAdapter`, `AudioManager.isBluetoothScoAvailableOffCall` | 켜짐/꺼짐, 페어링 기기 이름·타입(CLASSIC/LE/DUAL)·주소, SCO 가능 여부 |
| 카메라·OCR | `FEATURE_CAMERA_ANY`, `CameraManager.getCameraIdList()`, ML Kit 한국어 클라이언트 + 번들 모델 자산 | 카메라 대수·전/후면, 한국어 OCR 클라이언트 생성과 `Kore_ctc` 모델이 APK 안에 있는지 |
| 센서 | `SensorManager` | 전체 센서 개수, 가속도·자이로·지자기·근접·조도·만보계 각각의 이름/제조사/범위 |
| 앱 제어·접근성 | `QUERY_ALL_PACKAGES` 조회, `TechNoteAccessibilityService.isRunning()` | 실행 가능 앱 수·금융 차단 수, 접근성 `켜짐·연결됨 / 설정 켜짐·연결 대기 / 꺼짐` |

- **가짜 PASS 없음**: 권한이 없으면 `NEEDS_PERMISSION`, 하드웨어가 없거나 OS가 값을 안 주면
  `UNAVAILABLE`, API가 답했는데 문제면 `FAIL`입니다. 이 판정 규칙은
  `HardwareCheckUnitTest`(15건)가 검증합니다(예: `UNAVAILABLE`을 `PASS`로 바꾼 JSON은 무결성 검증 실패).
- **리포트 내보내기**: `리포트 복사`(클립보드 전체 텍스트)와 `JSON 내보내기`
  (`schema: technote-hwcheck/1`, `counts`, `items[group,id,name,status,value,detail]`,
  `integrity.sha256`). 내보낸 뒤 다시 읽어 SHA-256이 같은지 화면에 표시합니다.
  앱 폴더(`files/hwcheck/TechNoteHwCheck_*.json`)에도 같은 파일을 남깁니다.
- 점검은 워커 스레드에서 실행되며(마이크 1초 + TTS 초기화), 화면·증거 로그
  (`HWCHECK` 단계)에 결과가 남습니다.

## v0.4에서 구현된 것 — 접근성(AccessibilityService) 화면 읽기·앱 제어

### 1. `TechNoteAccessibilityService`
- `AccessibilityService` + `res/xml/accessibility_service_config.xml`
  (`canRetrieveWindowContent`, `canPerformGestures`, window state/content 이벤트)
- 매니페스트: `android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"`
  (시스템만 바인딩할 수 있는 권한. 앱이 스스로 켜지 못하고 **사용자가 설정에서 켜야** 함)
- 현재 화면의 **포그라운드 패키지명**과 텍스트/버튼/설명 노드를 BFS로 수집
  (깊이 25, 노드 500개 상한, 라벨 노드 200개 상한)

### 2. 말로 하는 화면 제어 (`ControlCommandParser`, 순수 Kotlin)
| 명령 | 동작 |
|---|---|
| `화면 읽어줘` / `지금 화면 읽어줘` / `읽어줘` | 화면 글자를 모아 중복 제거·요약 → 화면 + 한국어 TTS 낭독 |
| `확인 눌러줘` / `설정 버튼 눌러줘` / `좋아요 클릭해줘` | 텍스트·contentDescription 매칭 → 접근성 클릭, 실패 시 좌표 터치 |
| `아래로 내려줘` / `스크롤 내려줘` | 스크롤 노드 `ACTION_SCROLL_FORWARD`, 없으면 화면 쓸기 |
| `위로 올려줘` / `화면 올려줘` | `ACTION_SCROLL_BACKWARD` / 화면 쓸기 |
| `뒤로 가기` / `이전 화면으로` | `GLOBAL_ACTION_BACK` |
| `홈으로` / `홈 화면으로 가줘` | `GLOBAL_ACTION_HOME` |

- **다른 기능을 가로채지 않음**: `사진 읽어줘`·`글자 읽어줘`는 OCR, `유튜브 켜줘`는 앱 실행,
  `할 일 추가 …`·`기억 찾아줘 …`는 로컬 두뇌로 그대로 갑니다 (JVM 검증).
- **UI 노드 매칭**: 정확한 텍스트 > contentDescription > 시작/포함 > 글자 순서 > 유사 철자.
  서로 다른 이름이 같은 점수로 올라오면 **누르지 않고** 후보를 알려 줍니다.
  같은 이름이 여러 개면 그중 누를 수 있는 노드를 먼저 고릅니다.

### 3. 음성 명령 연쇄 실행 (`CommandChain`)
- 한 문장을 `그리고 / 그다음 / 하고 나서`와 `~하고/~고` 복합형으로 나눠 순서대로 실행합니다.
  - `유튜브 열어 그리고 화면 읽어줘` → 앱 실행 → 3.5초 뒤 새 화면 읽기
  - `아래로 내려줘 그리고 확인 눌러줘` → 스크롤 → 누르기
  - `사진 읽고 5줄 정리해서 기억해` → 사진 OCR 완료를 기다린 뒤 보고서 생성·저장
- v0.6에서 **최대 8단계**로 늘었고, STOP(버튼·멈춰/취소/중단)이면 예약된 남은 단계는 실행하지 않습니다.
- 각 단계는 단일 명령과 똑같은 판정·증거 기록을 남깁니다(`CHAIN` 기록 1건 + 단계별 `CONTROL`).

### 4. 오늘 탭의 접근성 상태 카드
- 상태 표시: `켜짐 · 연결됨` / `설정 켜짐 · 연결 대기` / `꺼짐`
- `접근성 설정 열기` 1탭 → `Settings.ACTION_ACCESSIBILITY_SETTINGS`
- `지금 화면 읽어줘` 1탭 버튼
- 서비스가 꺼져 있으면 명령 시 켜는 방법(4단계)을 화면과 음성으로 안내합니다.

### 5. 금융·결제 앱 차단 (접근성에서도 동일 규칙)
- 포그라운드 패키지/앱 이름을 `AppNameMatcher`의 기존 금융 차단 목록으로 검사합니다
  (카카오뱅크, 토스, KB, 신한, 우리, 하나, 농협, 삼성페이, 카카오페이 …).
- 금융 앱이 화면에 있으면 **읽기·누르기·스크롤·뒤로·홈 6동작을 모두 거부**하고
  빈 결과를 돌려줍니다. 화면 글자도 읽지 않고, 노드도 만지지 않습니다.
- `결제 눌러줘` / `송금 눌러줘`처럼 **누르려는 대상에 금융 단어**가 있어도 거부합니다.

### 6. v0.3 기능 그대로 유지
- 오프라인 한국어 ML Kit OCR(번들 모델), 4탭 `오늘 · 작업 · 기억 · 백업`
- 비금융 앱 실행(설치 앱 전체 발견, 금융 앱 이중 차단), 로컬 SQLite 할 일/기억/오늘 요약
- JSON 전체 백업 + SHA-256 검증, 한국어 TTS, 블루투스 SCO, 온디바이스 STT, STOP, 증거 로그

## 첫 사용 (실기기)

1. Release 자산 `TechNote_DEVICE_TEST_LG_VELVET.apk` 다운로드 → 설치
2. 앱 실행 → **오늘** 탭 → `접근성 설정 열기`
3. 설정 → 접근성 → 설치된 서비스(또는 다운로드한 서비스) → **통합 로컬 AI 화면 읽기** 켜기 → 허용
4. 앱으로 돌아오면 상태가 `켜짐 · 연결됨`으로 바뀝니다
5. 확인 순서 (권장)
   - `유튜브 열어 그리고 화면 읽어줘` → 유튜브가 열리고 화면 글자를 읽는지
   - `아래로 내려줘` → 목록이 넘어가는지
   - `홈으로` → 홈 화면으로 오는지
   - 카카오뱅크/토스를 연 상태에서 `화면 읽어줘` → **차단** 안내가 나오는지
6. 접근성 서비스를 켜지 않아도 사진 OCR·할 일·기억·백업·앱 실행은 그대로 동작합니다.

## 앱이 요청하는 권한 (최종 APK 실제 값)

| 권한 | 이유 |
|---|---|
| `RECORD_AUDIO` | 음성 명령 |
| `MODIFY_AUDIO_SETTINGS` | 블루투스 SCO 라우팅 |
| `BLUETOOTH`, `BLUETOOTH_ADMIN` (maxSdk 30) | 헤드셋 연결 확인 (Android 11 이하) |
| `BLUETOOTH_CONNECT` | 헤드셋 확인 (Android 12+) |
| `QUERY_ALL_PACKAGES` | 설치 앱 전체 발견 |
| `ACCESS_NETWORK_STATE` | v0.5 하드웨어 점검이 Wi-Fi/셀룰러/오프라인 상태를 읽는 용도(정상 권한, 대화상자 없음). **연결 상태를 읽는 권한일 뿐 네트워크를 열 수 없음** |
| `com.technote.governor.step01.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | AndroidX 자동 추가(앱 내부 리시버 보호) |

- `android.permission.INTERNET`은 **없습니다** (`aapt dump permissions` 0건).
- 접근성 서비스는 **권한을 추가로 요청하지 않습니다**: 시스템이
  `BIND_ACCESSIBILITY_SERVICE`로 바인딩하고, 사용자가 설정에서 켜야만 동작합니다.
- 카메라 권한도 요청하지 않습니다(기기 카메라 앱에 파일 URI를 넘기는 방식).

## 명령 예시

```
[하드웨어 자가점검 — v0.5]
하드웨어 점검 / 하드웨어 점검해줘 / 기기 점검해줘 / 하드웨어 진단 / 자가진단
(오늘 탭의 "전체 하드웨어 점검 실행" 버튼과 같은 동작)

[현장 — v0.6]
사진 읽고 5줄 정리해서 기억해      (OCR → 모델·코드 → 5줄 → 복사·저장·음성)
5줄 보고서 만들어 메모: 배수 필터 이물 제거
에러코드 OE / 냉장고 Er FF 뜻 / 에러코드 목록

[루틴·브리핑 — v0.6]
오늘 브리핑해줘 / 루틴 목록 / 아침 루틴 완료 / 루틴 등록 저녁운동 스트레칭, 정리정돈

[화면 제어 — 접근성]
화면 읽어줘 / 지금 화면 읽어줘
확인 눌러줘 / 설정 버튼 눌러줘 / 좋아요 클릭해줘
아래로 내려줘 / 위로 올려줘
뒤로 가기 / 홈으로
유튜브 열어 그리고 화면 읽어줘        (연쇄 실행)

[사진 글자 읽기 — 오프라인]
사진 읽기 / 글자 읽기 / 카메라로 글자 읽기 / 갤러리에서 사진 읽기
백업 / 전체 백업 내보내기

[로컬 두뇌]
할 일 추가 우유 사기 / 할 일 목록 / 다 했어 / 완료 우유 사기
기억해 3층 건물 관리비 12월 20일 납부 / 기억 찾아줘 관리비 / 기억 목록
오늘 요약 / 도움말

[노트 · 번역 · 안경 — v1.0]
노트 저장 관리비 12월 20일 납부 / 삼성 노트 정리 / 노트에 저장 / 노트로 보내
(사진으로 만든 5줄 보고서 뒤에 "노트에 저장" 한 마디면 그 보고서가 노트로 갑니다)
번역 앱 열어 / 파파고로 보내 / 구글 번역으로 보내
안경 모드 켜 / 안경 모드 꺼 / 안경 모드
하이 로키드 열어 / 이븐 열어 / 글라스 열어 / 파파고 열어 / 삼성 노트 열어 / 내 파일 열어

[앱 실행 — 금융 앱 제외]
유튜브 켜줘 / 카톡 열어줘 / 네이버 지도 실행 / 설정 열어 / 알람 보여줘
```

## 빌드 · 검증

```bash
export JAVA_HOME=/workspace/.toolchain/jdk-17.0.21.1+2
export GRADLE_USER_HOME=/workspace/.toolchain/gradle-home
./gradlew clean assembleDebug        # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug                  # 0 errors
./gradlew testDebugUnitTest          # v1.0 JUnit 155건 (신규 IntegratedV100Test 23 포함)

# 순수 로직 JVM 검증 (APK에 들어가는 같은 코드) — 215건
java -cp <kotlin-compiler-embeddable.jar>:<kotlin-stdlib.jar>:<trove4j.jar>:<annotations.jar> \
  org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -classpath <kotlin-stdlib.jar> -d out \
  app/src/main/java/com/technote/governor/step01/AppNameMatcher.kt \
  app/src/main/java/com/technote/governor/step01/BrainCommandParser.kt \
  app/src/main/java/com/technote/governor/step01/FieldCommand.kt \
  app/src/main/java/com/technote/governor/step01/BackupJson.kt \
  app/src/main/java/com/technote/governor/step01/ControlCommand.kt \
  app/src/main/java/com/technote/governor/step01/UiScreen.kt \
  tools/MatcherCheck.kt tools/BrainCommandCheck.kt tools/OcrBackupCheck.kt tools/ControlCheck.kt
for c in MatcherCheck BrainCommandCheck OcrBackupCheck ControlCheck; do
  java -cp out:<kotlin-stdlib.jar> com.technote.governor.step01.$c
done
```

APK 확인:
```bash
aapt dump badging   app-debug.apk | grep -E "package:|uses-permission|native-code"
aapt dump permissions app-debug.apk                       # INTERNET 0건
aapt dump xmltree app-debug.apk AndroidManifest.xml | grep BIND_ACCESSIBILITY_SERVICE
aapt dump xmltree app-debug.apk res/xml/accessibility_service_config.xml
apksigner verify --print-certs app-debug.apk
```

빌드 환경: JDK 17 (Temurin 17.0.21.1), Gradle 8.7(wrapper), AGP 8.5.2, Kotlin 1.9.24,
compileSdk/targetSdk 34, minSdk 26, build-tools 34.0.0

CI: `.github/workflows/android-build.yml`은 연결된 GitHub App에 `workflows` 쓰기 권한이 없어
저장소에 커밋되어 있지 않습니다. 이번 APK도 로컬 toolchain에서 빌드했습니다.

## 실기기 미검증 항목 (UNVERIFIED)

- LG V50 / Galaxy S25·S26 설치·실행, **접근성 서비스 실제 바인딩**(설정에서 켠 뒤 연결되는지)
- **타 앱 화면 읽기**: 앱별로 노드가 얼마나 노출되는지, 스크롤 컨테이너 인식, 글자 요약 품질
- **타 앱 버튼 누르기**: 접근성 클릭이 막힌 앱(게임·일부 보안 앱), 좌표 터치 대체 동작
- 연쇄 실행의 3.5초 대기로 앱이 충분히 뜨는지(기기 성능별 차이)
- 블루투스 헤드셋(E12, Q36) STT·SCO, 기기 TTS 한국어 음성
- 실제 사진의 한국어 OCR 정확도, 카메라·갤러리 인텐트, SAF 저장 위치 동작
- 제조사(삼성/LG) 접근성 설정 화면의 서비스 이름 표기

## 실기기 미검증 항목 (UNVERIFIED)

### v0.6에서 실기기로 확인해야 하는 것

- 상태기계 전이와 STOP: 실제 발화/TTS/연쇄 실행 중 STOP이 즉시 멈추는지(특히 긴 TTS, 8단계 연쇄)
- 해시체인: 기기에서 명령을 여러 번 실행한 뒤 `백업 탭 → 무결성 검사`가 `정상 N건`으로 나오는지,
  `evidence_log.jsonl`의 `prev_sha256`이 실제 SQLite 기록과 이어지는지
- 5줄 보고서: 실제 명판 사진의 OCR 품질, 모델명 추출 정확도, 클립보드 붙여넣기, `5줄보고` 기억 검색
- 오류코드 사전: LG 가전 모델 매뉴얼과 코드 의미가 맞는지(사전은 현장 참고용, 매뉴얼 우선)
- 루틴·브리핑: `lifeos.db` 첫 생성 시 기본 루틴 5개, 1탭 완료, 날짜가 바뀔 때 오늘 완료가 초기화되는지
- 연쇄 8단계의 실제 대기 시간(기기 성능별 3.5초), 사진 선택 후 OCR 완료 시 남은 단계 재개
- 6개 탭과 현장·루틴 화면이 LG VELVET 작은 화면에서 스크롤 가능한지

### v0.5 하드웨어 점검에서 실기기로 확인해야 하는 것

- LG V50에서 마이크 1초 캡처가 `PASS`(RMS>0)로 나오는지, 이어폰/헤드셋 연결 시 입력 장치가 바뀌는지
- 기기 TTS 엔진(삼성/LG/Google)의 ko-KR 지원 판정과 실제 발화
- Bluetooth를 켠 상태에서 E12·Q36이 `페어링된 기기`에 이름·타입으로 나오는지
- 접근성 서비스를 켠 뒤 `접근성 서비스: 켜짐 · 연결됨`으로 바뀌는지
- `JSON 내보내기` → 문서 폴더 저장 → 다시 읽은 SHA-256 일치 표시
- 아직 어느 값도 이 환경에서 측정된 것이 아닙니다: 빌드 환경에는 안드로이드 기기가 없어
  점검 코드는 컴파일·단위 테스트까지만 검증되었습니다(UNVERIFIED).

---

## v0.7.0-voiceos — 폰 안에서만 말로 알아듣고 소리로 답하는 버전

목표: **인터넷도 구글 음성팩도 없이**, 글씨를 읽기 힘든 상태에서도 입으로 말만 하면
모든 기능을 쓰고, 결과는 블루투스/글래스 음성으로 듣고, 외부 모니터·XREAL 안경에는
큰 글씨 자막으로 보이는 것.

### 바뀐 것
- **폰 내장 오프라인 한국어 인식 (`org.vosk` + `vosk-model-small-ko-0.22`)**
  - `com.alphacephei:vosk-android:0.3.47` + `net.java.dev.jna:jna:5.13.0@aar`
  - 모델은 저장소의 `model/vosk-model-small-ko-0.22.zip`(86,914,329 bytes)을 빌드 시
    `unpackVoskModel` 태스크가 `assets/vosk-ko`로 풀어 APK에 넣습니다. 폰에서는 아무것도
    내려받지 않습니다 (`INTERNET` 권한 0건 유지).
  - 첫 실행 때 APK 자산(264,364,749 bytes / 16개 파일)을 앱 전용 저장소(`files/vosk-ko`)로
    한 번 복사하고, `vosk-ko.uuid` 마커로 다시 복사하지 않습니다.
  - 16 kHz 모노 PCM 을 `AudioRecord`(VOICE_RECOGNITION, 실패 시 MIC)로 직접 읽어
    `Recognizer.acceptWaveForm` 에 넣습니다. 말이 끝나고 1.2초 조용하면 그 문장을 확정합니다.
  - 엔진이 준비되지 않았을 때만 기기의 구글 음성인식(오프라인 팩이 있는 경우)이 보조 폴백입니다.
- **음성 중심 화면 (VoiceOS HUD)** — 화면 맨 위에
  `상태(대기/듣는 중/실행 중/완료/중단)` · `🎤 말하기`(116dp, 30sp) · `■ STOP` ·
  `🔊 소리 ON/OFF` · `자막만 크게` · 검은 배경 고대비 카드
  `방금 들은 말 → 실행 결과 → 다음 할 일 1개`.
  `자막만 크게`는 기존 6탭 화면을 숨기고 자막 카드만 남깁니다(모니터·글래스용).
- **새 음성 명령** — `지금 뭐야`, `다시 말해줘`, `다시 읽어줘`, `오늘 뭐해`,
  `자막만 크게`, `원래대로`. 기존 `화면 읽어줘 / 사진 읽어줘 / 멈춰` 등은 그대로입니다.
- `versionCode 7`, `versionName 0.7.0-voiceos`, 앱 이름 `통합 로컬 AI v0.7`,
  debug 서명 유지(v0.2~v0.6과 동일 키 → 덮어 설치 시 assistant.db / evidence.db / lifeos.db 보존).

### 빌드
```
./gradlew clean assembleDebug     # unpackVoskModel → assets/vosk-ko → APK
./gradlew lintDebug               # 0 errors
./gradlew testDebugUnitTest       # 단위 테스트 전체
```
APK는 약 136 MB 입니다(모델 264 MB를 deflate 한 자산 + arm64/armeabi-v7a libvosk·JNA).
이 환경의 GitHub 업로드 한도(1회 약 50 MB) 때문에 릴리스 자산은 4조각 + `APK_JOIN_README.txt`로
올렸습니다. 붙이면 원본과 바이트 단위로 같습니다(`SHA256SUMS.txt`).

모델 zip(87 MB)은 저장소에 커밋하지 않았습니다. 풀린 `graph/HCLr.fst`(181 MB)가 GitHub
파일당 100 MB 제한을 넘고, 87 MB zip 한 덩어리 push는 이 환경에서 `HTTP 413`으로 거부됩니다.
새로 clone한 뒤 **한 번** 받아 두면 됩니다:

```
tools/fetch-vosk-model.sh     # 내려받고 SHA-256 확인 (eea36124…d989)
./gradlew clean assembleDebug
```

자세한 내용은 `model/README.md`. APK 안에는 모델이 들어가므로 폰에서는 내려받지 않습니다.

### v0.7에서 실기기로 확인해야 하는 것 (UNVERIFIED)
- 실제 한국어 발화 인식률(조용한 실내/현장 소음), 첫 실행 모델 복사 시간과 저장 공간 여유
- E12·Q36·AI 안경 **SCO 마이크로 말했을 때** Vosk 가 받아쓰는지, SCO 연결 대기 600 ms가 충분한지
- 외부 모니터/XREAL 안경에서 자막 카드 크기·대비가 실제로 읽히는지
- `지금 뭐야 / 다시 말해줘 / 오늘 뭐해`의 TTS 응답과 STOP 즉시 중단
- 264 MB 복사 중 앱을 닫았을 때 다음 실행에서 이어서/처음부터 설치되는지
