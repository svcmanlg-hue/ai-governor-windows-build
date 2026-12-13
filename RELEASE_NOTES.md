# TechNote v0.9.0-assistant — 릴리스 노트 (요약)

버전 `0.9.0-assistant` (versionCode 9) · 기준선 v0.8.0-localai `9a923361` 위
전문: `dist/RELEASE_NOTES_v0.9.0-assistant.md`

**말로 기억·할 일을 남기고, "오늘 할 일"로 지금 할 일 하나를 듣고, "완료"로 다음 하나를
이어서 듣습니다. 카메라로 명판을 찍으면 오프라인 OCR → 5줄 보고서로 저장·낭독합니다.
이 모든 판정은 0.5B 모델이 아니라 코드가 합니다(단위 테스트 19건).**

- 새 명령: 기억해 / 기억 알려줘 / 기억 찾아줘 / 할 일 추가 / 오늘 할 일 / 완료 / 보고서 / 오늘 브리핑
- DB 추가 없음: 기존 `assistant.db`(tasks·memories), `lifeos.db`(routines) 재사용
- 다른 앱 복귀: 지속 알림 탭 → 음성 화면 복귀 + 자동 재청취(백그라운드 마이크는 없음 — 한계 명시)
- 검증: 클린 assembleDebug · 132 tests 0 failures · lint 0 errors · APK 495,738,505 bytes ·
  SHA-256 `68916ab3547fb3f5feb6127f80ee1ee5ca5d84d18918cb3e8c1ff64aab25d813` · INTERNET 0건
- 실기기(S26) 항목은 UNVERIFIED

---

# TechNote v0.8.0-localai — 릴리스 노트

버전 `0.8.0-localai` (versionCode 8) · 패키지 `com.technote.governor.step01`
기준선: `svcmanlg-hue/ai-governor-windows-build` (v0.7.0-voiceos `a562b4d` 위)
빌드 시각: 2026-12-12 20:48 KST

## 한 줄

**인터넷 없이 폰 안에서 도는 진짜 한국어 LLM(HyperCLOVA X SEED 0.5B)을 넣고, 손을 대지 않아도
말로만 시작하고 말로만 멈추는 화면 하나로 바꿨습니다.**

## 1. 진짜 온디바이스 로컬 AI (가짜 응답 없음)

| 항목 | 값 |
|---|---|
| 엔진 | llama.cpp **v1.1.1** (Android NDK 27.1, arm64-v8a, OpenMP off) |
| 모델 | **HyperCLOVA X SEED Text Instruct 0.5B**, Q4_K_M GGUF (네이버, 한국어 우선) |
| 모델 파일 | 368,182,560 bytes · SHA-256 `a3c309d7d17621bb3d2d2bc91f76521db568f6249c61638e035b8c09e2b2ddbe` |
| 들어가는 곳 | APK `assets/llm/model.gguf` (무압축 저장) → 첫 실행 때 `files/llm/model.gguf`로 복사 후 SHA-256 재검증 |
| 네이티브 | `libtechnotellm.so`(JNI 다리) + `libllama.so` `libggml.so` `libggml-cpu.so` `libggml-base.so` |
| 대화 형식 | ChatML (`<|im_start|>system … <|im_end|>`, `<|im_start|>assistant`) — 모델 GGUF 템플릿과 같은 바이트를 `LlmText.kt`가 만듦 |
| 인터넷 | **`INTERNET` 권한 0건** (aapt로 확인). 폰은 아무것도 내려받지 않음 |

- v0.6/v0.7의 실패 원인이던 "고정 명령어만 알아듣기"를 없앴습니다. 앱 실행·멈춤·상태처럼
  **코드가 확실히 아는 일만 코드가 처리**하고, 나머지 모든 문장은 로컬 LLM이 한국어로 답합니다.
  `VoiceRouter`가 그 경계이고, "거지 같은 거는 뭐야 이게"가 앱 이름으로 오인되지 않는 것을
  단위 테스트로 고정했습니다.
- 모델이 실패하면 **실패한 이유를 그대로 말합니다.** 지어낸 답으로 넘어가지 않습니다.

## 2. 손을 대지 않는 연속 음성 (팔을 쓸 수 없는 사용자 기준)

- 앱을 열면 권한 확인 후 **스스로 듣기 시작**하고, 한 번 말이 끝나면 답하고, 답이 끝나면
  **저절로 다시 듣습니다.** 버튼을 누를 일이 없습니다.
- **TTS가 말하는 동안에만** 마이크를 멈추고(자기 목소리를 듣지 않게), 발화가 끝나는 즉시
  다시 듣습니다. TTS가 '끝' 신호를 못 보내는 경우를 대비해 글자 수 기준 감시 타이머가 있고,
  `tts.isSpeaking`이면 절대 듣기를 시작하지 않습니다.
- **말로 하는 선택**: 애매한 앱 이름은 "1번 카카오톡, 2번 카톡. 번호로 말해 주세요"라고 묻고
  `1번 / 일 번 / 첫 번째 / 둘` 같은 대답을 알아듣습니다. 예/아니오도 받습니다(`VoiceChoice`).
- **STOP**: `멈춰 / 그만 / 정지 / 중지 / 스톱` → 생성 중단·TTS 정지·듣기 중단을 한 번에.
- 화면에는 `듣는 중 / 생각 중 / 말하는 중 / 멈춤`만 크게 나옵니다.

## 3. AI 안경식 큰 글씨 HUD (미러링 준비)

- 기본 화면: **검은 배경 + 44sp 굵은 흰 글씨** 한 덩어리, 위에 들은 말, 아래에 큰 상태.
- 같은 문장을 두 곳에 동시에 내보냅니다:
  - 파일 `files/hud/current.txt`, `files/hud/last-answer.txt`
  - 브로드캐스트 `com.technote.governor.HUD_UPDATE` (`state`, `heard`, `text`, `ts`)
- 즉, 지금 화면의 글자와 안경/모니터로 보낼 글자가 **항상 같은 문자열**입니다.
  실제 안경 페어링은 아직 없습니다(UNVERIFIED).

## 4. 개발자 로그 제거

- v0.6 스크린샷에서 화나게 했던 `STT: 사용 가능… 전이 8회… 증거 체인… SCO 끊김… SM-S942N`
  같은 영어 디버그 줄과 버튼 더미는 **기본 화면에서 전부 사라졌습니다.**
- 전체 기능(오늘/작업/기억/백업)과 진단 정보는 `설정`이라고 말하거나 상태 줄을 길게 눌러
  들어가는 별도 화면(`MainActivity`)에만 있습니다. 런처 아이콘도 하나입니다.

## 검증한 것 (이 작업 환경에서 실제로 확인)

```
./gradlew :app:assembleDebug      → BUILD SUCCESSFUL
./gradlew :app:testDebugUnitTest  → 113 tests, 0 failures
./gradlew :app:lintDebug          → 0 errors, 182 warnings (전부 스타일/버전 안내)
aapt2 dump badging                → versionCode 8, versionName 0.8.0-localai,
                                    launchable SimpleVoiceActivity, native-code arm64-v8a,
                                    android.permission.INTERNET 0건
merged manifest                   → RECORD_AUDIO, MODIFY_AUDIO_SETTINGS, BLUETOOTH(≤30),
                                    BLUETOOTH_ADMIN(≤30), BLUETOOTH_CONNECT,
                                    ACCESS_NETWORK_STATE, QUERY_ALL_PACKAGES
APK                               → 524,239,273 bytes
  assets/llm/model.gguf           368,182,560 (stored)
  assets/llm/LICENSE-hyperclovax.txt / NOTICE.txt / model.sha256 / uuid
  assets/vosk-ko/*                264,364,749 (deflated → 87 MB)
  lib/arm64-v8a/libtechnotellm.so JNI 심볼 7개 export 확인 (llvm-readelf)
  lib/arm64-v8a/libllama.so, libggml*.so, libvosk.so, libmlkit_google_ocr_pipeline.so
```

추가로 **같은 모델·같은 프롬프트를 x86 리눅스에서 실제로 돌려** 한국어 답이 나오는 것을
확인했습니다(llama.cpp 1.1.1-dev 빌드 b13171, 4스레드):

| 질문 | 실제 출력 |
|---|---|
| 에어컨 실외기에서 물이 새면 어떻게 해 | "에어컨 실외기에서 물이 새면 즉시 전문가에게 점검을 받아야 합니다. …" |
| 너는 누구야 | "저는 이성문님의 휴대폰 안에서 인터넷 없이 혼자 돌아가는 비서입니다. …" |
| 물 새는 거 고치는 방법 알려줘 | "… 물이 새는 부위를 확인해야 해. …" |

## 검증하지 못한 것 (UNVERIFIED — 실기기 필요)

- S26(SM-S942N)에서의 **토큰 생성 속도**(x86 4스레드 참고값: 초당 71~85토큰, 폰은 더 느림)
- 첫 실행 모델 복사(약 630 MB) 시간과 저장공간 여유
- Vosk 연속 듣기 루프가 실제 마이크·블루투스 이어폰에서 끊기지 않는지
- TTS 시작/끝 신호와 재청취 타이밍이 겹치지 않는지
- 블루투스 SCO(마이크/이어폰) 음성 경로
- 안경·모니터 미러링(채널만 준비)

## 알려진 한계

1. **0.5B 모델의 한계**: 한국어 문장은 자연스럽지만 사실관계는 틀릴 수 있습니다(날씨·뉴스는
   알 수 없다고 답하도록 프롬프트로 눌렀지만 100% 지켜지지 않음). 앱 실행·OCR·기억·상태처럼
   결과가 중요한 동작은 모델을 거치지 않습니다.
2. **APK 크기**: 이 작업 환경은 파일 하나가 512 MiB를 넘으면 저장할 수 없습니다. 1.5B 모델
   (APK 1.2 GB)은 만들 수 없어 0.5B를 넣었습니다. 더 큰 모델은 "앱과 모델을 따로 배포"하는
   방식이 필요합니다.
3. 첫 실행에 마이크 권한을 **한 번은 손으로** 허용해야 합니다(안드로이드 시스템 대화상자).
   그 뒤로는 손이 필요 없습니다.
4. 카메라 촬영은 안드로이드 카메라 앱을 여는 방식이라 셔터는 눌러야 합니다.

## 라이선스 고지

- HyperCLOVA X SEED Text Instruct 0.5B — HyperCLOVA X SEED Model License Agreement,
  Copyright © NAVER Corp. **Powered by HyperCLOVA X.**
  라이선스 전문 `model/HYPERCLOVAX-LICENSE.txt` 및 APK `assets/llm/LICENSE-hyperclovax.txt`.
- llama.cpp v1.1.1 — MIT. Vosk / vosk-model-small-ko-0.22 — Apache-2.0.


---

## 통합 로컬 AI v0.6 — `0.6.0-lifeos` (debug APK)

### 다운로드
- `TechNote_DEVICE_TEST_LG_VELVET.apk` (debug 서명, versionCode 6)
- `SHA256SUMS.txt` (APK 해시)

### v0.6에서 새로 된 것
- **안전 상태기계 (`GovernorStateMachine`)** — 모든 명령이 `IDLE → LOCKED → EVIDENCE →
  VALIDATE → IDLE`을 코드로 통과합니다. 순서를 건너뛴 전이는 거부·기록되고, 검증하지 않은
  결과는 성공으로 표시하지 않습니다.
- **STOP 즉시 중단** — 버튼 또는 `멈춰 / 취소 / 중단 / 그만 / 정지 / stop`으로 음성인식·TTS·
  연쇄 실행의 남은 단계·접근성 화면 동작·블루투스 SCO를 한 번에 멈춥니다. STOP은 세대를 올려
  이미 예약된 단계가 실행되지 않게 합니다.
- **해시체인 증거 로그 (`EvidenceChain` + `EvidenceLogger`)** — 각 기록이 이전 기록의
  `prev_sha256`을 이어받습니다. `백업 탭 → 무결성 검사`가 전체 체인을 다시 계산해 첫 불일치
  지점(#id)을 알려 줍니다. v0.5 이전 기록은 예전 방식 기록별 해시로 함께 검증합니다.
- **LG 오류코드 오프라인 사전 27종** — 세탁기·건조기·워시타워 `OE, IE, UE, dE, dE1, dE2, LE,
  FE, PE, tE, CL, CE, E1, E3`, 에어컨 `CH01, CH02, CH05, CH10, CH21, CH38, CH61`, 냉장고
  `Er FF, Er dH, Er CO, Er rS, Er FS, Er IF`. 코드마다 원인 요약 + 현장 점검 순서.
- **명판/에러 OCR → 5줄 표준 보고서** — `[1. 모델] [2. 에러/증상] [3. 예상원인]
  [4. 점검순서] [5. 조치메모]`를 자동 생성하고 클립보드 복사·기억 DB(5줄보고) 저장·음성 안내를
  한 번에 처리합니다. `사진 읽고 5줄 정리해서 기억해` 한마디로도 됩니다.
- **생활·기억·루틴 엔진 (`LifeAssistantEngine`)** — 아침/출근/현장/약복용/저녁 루틴 등록·1탭
  완료, `오늘 브리핑해줘`(루틴·할 일·기억·현장 기록·안전 상태를 화면+음성), 부분일치·동의어·
  유사 철자 기억 검색.
- **연쇄 제어 8단계** — `~하고/~고` 복합 명령을 순차 실행하고 단계마다 증거를 남깁니다.
- **6탭 화면** — `오늘 · 작업 · 기억 · 백업 · 현장 · 루틴`.
- 앱 이름 `통합 로컬 AI v0.6`, versionCode 6 / versionName `0.6.0-lifeos`,
  minSdk 26 / targetSdk 34, **INTERNET 권한 0건**, v0.5와 같은 debug 서명(덮어 설치 시 DB 보존).

### 그대로 유지된 것 (v0.1~v0.5)
- 오프라인 음성/텍스트 명령, 비금융 앱 실행, SQLite 두뇌(할 일·기억·오늘 요약)
- ML Kit 한국어 OCR(번들 모델), 접근성 화면 읽기/누르기/스크롤/뒤로/홈
- 8영역 하드웨어 자가점검(실측 PASS/FAIL/NEEDS_PERMISSION/UNAVAILABLE)
- JSON 전체 백업 + SHA-256 검증, 화면+텍스트+한국어 TTS, 블루투스 SCO, 온디바이스 STT
- 금융·결제 앱 차단(실행·접근성 모두)

### 검증 상태 (NO VERIFY → NO PASS)
PASS (이 환경에서 실제 실행)
- `./gradlew clean assembleDebug` → BUILD SUCCESSFUL
- `./gradlew lintDebug` → **0 errors**
- `./gradlew testDebugUnitTest` → **59/59 통과** (v0.4~v0.5 28 + v0.6 LifeOsUnitTest 31)
- APK: versionCode 6 / `0.6.0-lifeos` / 앱 이름 `통합 로컬 AI v0.6`,
  `aapt dump permissions` **INTERNET 0건**, debug 서명 SHA-256 `c0b5a2a9…` (v0.5와 동일)
- 푸시 후 새 디렉터리 재클론 → 클린 빌드 APK 바이트/SHA-256 일치
- GitHub Release 업로드 후 재다운로드 SHA-256 검증

UNVERIFIED (LG VELVET 실기기 필요)
- 상태기계·STOP의 실제 발화/TTS/연쇄 중 즉시 중단, 해시체인 무결성 검사 실기기 결과
- 실제 명판 사진 OCR 품질과 모델명 추출, 오류코드 사전의 모델별 정확성
- lifeos.db 루틴 시드·1탭 완료·날짜 전환, 6탭 스크롤, 8단계 연쇄 대기 시간

---

## 통합 로컬 AI v0.5 — `0.5.0-hwcheck` (debug APK)

### 다운로드
- `TechNote_DEVICE_TEST_LG_VELVET.apk` (debug 서명, versionCode 5)
- `SHA256SUMS.txt` (APK 해시)

### v0.5에서 새로 된 것 — 🔧 하드웨어 자가점검
- **`전체 하드웨어 점검 실행` 1탭**(오늘 탭) 또는 **"하드웨어 점검해줘"** 한마디로 8개 영역을
  실제 Android API로 측정합니다. 결과는 항목별 `PASS / FAIL / NEEDS_PERMISSION / UNAVAILABLE`과
  실측값(숫자·모델명·연결 기기명)으로 화면에 표시됩니다.
- **측정 항목**
  - 기기·OS: 제조사/모델/device/product/hardware, Android 릴리스·API, 보안 패치, ABI
  - 메모리·저장소·배터리: 총/가용 RAM MB·lowMemory, 내부 저장소 전체/여유/사용 %, 잔량 %·충전 상태·온도
  - 네트워크: Wi-Fi/셀룰러/이더넷/오프라인, 인터넷 검증 여부(오프라인이어도 정상 동작)
  - 오디오·마이크·TTS: 입출력 장치 목록, **1초 실제 마이크 캡처의 RMS·최대 진폭**, TTS 초기화·ko-KR
  - 블루투스: 활성 여부, 페어링 기기 이름/타입(E12·Q36 등), SCO 가능 여부 (API 30 이하/31+ 권한 분기)
  - 카메라·OCR: 카메라 대수·전/후면, ML Kit 한국어 클라이언트 생성 + APK 번들 모델 확인
  - 센서: 전체 개수 + 가속도·자이로·지자기·근접·조도·만보계 각각
  - 앱 제어·접근성: 실행 가능 앱 수·금융 차단 수, `TechNoteAccessibilityService` 바인딩 상태
- **리포트 내보내기**: `리포트 복사`(전체 텍스트) / `JSON 내보내기`
  (`schema: technote-hwcheck/1`, `counts`, `items[]`, `integrity.sha256`).
  내보낸 뒤 다시 읽어 SHA-256 일치를 화면에 표시하고, 앱 폴더에도 같은 파일을 남깁니다.
- **가짜 PASS 없음**: 권한 없음 → `NEEDS_PERMISSION`, 미탑재/측정 불가 → `UNAVAILABLE`,
  API가 답했는데 문제(디지털 무음, Bluetooth 꺼짐, 번들 모델 없음 등) → `FAIL`.
  이 규칙은 JUnit 15건이 검증합니다.
- 앱 이름 `통합 로컬 AI v0.5`, versionCode 5 / versionName `0.5.0-hwcheck`

### 그대로 유지된 것 (v0.1~v0.4)
- 접근성 화면 읽기·버튼 누르기·스크롤·뒤로·홈, 음성 연쇄 실행
- 오프라인 한국어 ML Kit OCR(번들 모델, INTERNET 권한 없음), 4탭 `오늘·작업·기억·백업`
- 설치된 비금융 앱 전체 발견·실행, 앱 이름 일치(한/영·줄임말·오타), 모호하면 실행 안 함
- 로컬 두뇌(`assistant.db`), JSON 전체 백업 + SHA-256 검증
- 화면 + 텍스트 + 한국어 TTS 동시 출력, STOP, 블루투스 SCO, 온디바이스 STT, 증거 로그

### 검증 상태 (NO VERIFY → NO PASS)
PASS (이 환경에서 실제 실행)
- `./gradlew clean assembleDebug` → BUILD SUCCESSFUL, 0 errors
- `./gradlew lintDebug` → **0 errors**
- `./gradlew testDebugUnitTest` → **28/28 통과** (기존 13 + 하드웨어 점검 리포트/명령 15)
- `technote-hwcheck/1` JSON을 외부 python json 파서로 읽고 SHA-256 재계산 → 일치
- aapt: versionCode 5 / versionName 0.5.0-hwcheck / **INTERNET 0건** /
  `ACCESS_NETWORK_STATE` 명시 선언
- apksigner: debug 서명 v2, 인증서 SHA-256 기존과 동일(덮어 설치 시 DB 유지)
- APK 안에 `HardwareScanner`, `HardwareReport`, `CheckStatus` 클래스 존재

UNVERIFIED (실기기에서 확인해야 함)
- LG V50에서의 실제 측정값 전부: 마이크 RMS, 페어링된 E12/Q36 이름·타입, SCO,
  기기 TTS 엔진의 ko-KR 판정, 센서 목록, 카메라 대수, 접근성 바인딩
- `JSON 내보내기` → SAF 문서 저장 → 다시 읽기 SHA-256 일치 표시

---

## 통합 로컬 AI v0.4 — `0.4.0-control` (debug APK)

### 다운로드
- `TechNote_DEVICE_TEST_LG_VELVET.apk` (debug 서명, versionCode 4)
- `SHA256SUMS.txt` (APK 해시)

### v0.4에서 새로 된 것 — 접근성 화면 읽기·앱 제어
- **`TechNoteAccessibilityService`**: 현재 화면의 포그라운드 패키지와 텍스트/버튼 노드를 읽고,
  말한 명령을 실제 화면에서 실행합니다. 사용자가 설정에서 한 번 켜야 동작합니다.
- **명령**
  - `화면 읽어줘` → 화면 글자 요약을 화면 + 한국어 TTS로
  - `확인 눌러줘` / `설정 버튼 눌러줘` → 텍스트·contentDescription 매칭 후 접근성 클릭
    (클릭이 막히면 좌표 터치)
  - `아래로 내려줘` / `위로 올려줘` → 스크롤 (없으면 화면 쓸기)
  - `뒤로 가기` / `홈으로` → `GLOBAL_ACTION_BACK` / `GLOBAL_ACTION_HOME`
- **음성 연쇄 실행**: `유튜브 열어 그리고 화면 읽어줘`처럼 한 문장으로 앱 실행 → 화면 읽기.
  `그리고 / 그다음 / 하고 나서`로 최대 4단계, STOP이면 남은 단계 취소
- **오늘 탭 접근성 카드**: 상태(켜짐·연결됨 / 설정 켜짐·연결 대기 / 꺼짐),
  `접근성 설정 열기`, `지금 화면 읽어줘` 버튼
- **금융·결제 앱 차단 유지(강화)**: 금융 앱이 앞에 있으면 읽기·누르기·스크롤·뒤로·홈을
  모두 거부하고 빈 결과 반환. `결제 눌러줘`처럼 대상에 금융 단어가 있어도 거부
- 앱 이름 `통합 로컬 AI v0.4`, versionCode 4 / versionName `0.4.0-control`

### 그대로 유지된 것 (v0.3)
- 오프라인 한국어 ML Kit OCR(번들 모델, INTERNET 권한 없음), 4탭 `오늘·작업·기억·백업`
- 설치된 비금융 앱 전체 발견·실행, 앱 이름 일치(한/영·줄임말·오타), 모호하면 실행 안 함
- 로컬 두뇌(`assistant.db`), JSON 전체 백업 + SHA-256 검증
- 화면 + 텍스트 + 한국어 TTS 동시 출력, STOP, 블루투스 SCO, 온디바이스 STT, 증거 로그

### 검증 상태 (NO VERIFY → NO PASS)
PASS (이 환경에서 실제 실행)
- `./gradlew clean assembleDebug` → BUILD SUCCESSFUL, 0 errors
- `./gradlew lintDebug` → **0 errors** (109 warnings, 기존 수준)
- `./gradlew testDebugUnitTest` → **13/13 통과** (접근성 파서·노드 매칭·금융 차단)
- 순수 Kotlin JVM 검증 **215/215** (기존 89 + 신규 126)
- aapt: versionCode 4 / versionName 0.4.0-control / **INTERNET 0건** /
  `BIND_ACCESSIBILITY_SERVICE` 서비스 + `accessibility_service_config`
  (`canRetrieveWindowContent`, `canPerformGestures`) 확인
- apksigner: debug 서명 v2, 인증서 SHA-256 `c0b5a2a9…` (v0.3과 동일 → 덮어 설치 시 DB 유지)
- APK 안에 `TechNoteAccessibilityService`, `ControlCommandParser`, `UiNodeMatcher`,
  `ScreenTextSummary`, `ControlPolicy`, `CommandChain` 클래스 존재

UNVERIFIED (실기기에서 확인해야 함)
- 접근성 서비스 실제 바인딩, 타 앱 화면 읽기/누르기/스크롤, 앱별 노드 노출 차이
- 연쇄 실행 대기(3.5초) 후 새 화면 인식, Bluetooth SCO, 기기 TTS 한국어
- 실제 사진 OCR 정확도, 제조사 접근성 설정 화면의 서비스 표기
