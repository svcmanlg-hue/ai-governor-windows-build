# 통합 로컬 AI v0.3 — 현장 OCR · 작업 · 기억 · 백업

`app-debug.apk` → 배포 자산 이름 **TechNote_DEVICE_TEST_LG_VELVET.apk**
버전: `0.3.0-field` (versionCode 3) · 패키지: `com.technote.governor.step01`
APK 크기: 26.4 MB (arm64-v8a + armeabi-v7a)

v0.2(`0.2.0-unified`)와 **같은 저장소·같은 단일 기준선**을 올린 빌드입니다.
새로 만든 프로젝트나 복제본이 아니라 `b998022` 위에 기능을 더했습니다.

## v0.3에서 새로 구현된 것

### 1. 오프라인 사진·카메라 글자 읽기 (OCR)
- **오늘** 탭에 버튼 두 개:
  - `사진 글자 읽기 — 갤러리에서 고르기` (`ActivityResultContracts.GetContent`)
  - `사진 글자 읽기 — 카메라로 찍기` (`TakePicture` + FileProvider 전체 해상도 촬영)
- 음성·텍스트 명령도 같은 동작을 합니다.
  - `사진 읽기` / `사진 글자 읽기` / `글자 읽기` / `OCR` → 갤러리·카메라 선택창
  - `카메라로 글자 읽기` / `사진 찍어서 읽기` → 카메라
  - `갤러리에서 사진 읽기` / `앨범 사진 읽기` → 갤러리
- 읽은 글자는 **화면 + 텍스트 + 한국어 TTS**로 동시에 나오고, 결과 카드의
  **`기억에 저장`** 버튼 한 번으로 `assistant.db`(기억, 종류 `사진OCR`)에 저장됩니다.
- 사진은 EXIF 회전을 보정해 최대 2600px로 디코드한 뒤 ML Kit에 넘깁니다.

**정말 오프라인인가 — 확인한 근거**
- 사용 라이브러리: `com.google.mlkit:text-recognition-korean:16.0.1` (bundled/standalone 판)
- 한국어 인식 모델이 APK 안에 들어 있습니다:
  `assets/mlkit-google-ocr-models/gocr/gocr_models/line_recognition_legacy_mobile/Kore_ctc/optical/lstm_model.fb` (795,904 bytes) 등
- 네이티브 엔진도 APK 안에 있습니다: `lib/arm64-v8a/libmlkit_google_ocr_pipeline.so`,
  `lib/armeabi-v7a/libmlkit_google_ocr_pipeline.so`
- ML Kit의 전송(telemetry) 라이브러리 `com.google.android.datatransport:transport-backend-cct`가
  `android.permission.INTERNET`을 요구했지만, 매니페스트 병합에서 **거부(REJECTED)** 되었습니다.
  증거: `app/build/outputs/logs/manifest-merger-debug-report.txt`
  ```
  uses-permission#android.permission.INTERNET
  ADDED from app/src/main/AndroidManifest.xml (tools:node="remove")
  REJECTED from [com.google.android.datatransport:transport-backend-cct:2.3.3] .../AndroidManifest.xml
  ```
- 최종 APK `aapt dump permissions`에 `android.permission.INTERNET`이 **없습니다**.
  안드로이드에서 INTERNET 권한이 없으면 앱은 소켓을 열 수 없으므로, 텔레메트리 코드가
  남아 있어도 무엇도 내보낼 수 없습니다.

### 2. 4탭 현장 흐름 (`오늘 · 작업 · 기억 · 백업`)
음성/텍스트 명령줄, STOP, 결과 카드(화면+텍스트+TTS)는 탭 위에 그대로 있습니다.
- **오늘**: 오늘 요약, 사진 글자 읽기(갤러리/카메라), 읽은 글자 + `기억에 저장`/`복사`,
  실행 가능 앱 수·금융 앱 차단 수, `설치 앱 목록`(항목을 누르면 바로 실행), `앱 다시 검색`
- **작업**: 남은 할 일 목록 + 항목마다 **`완료`** 버튼(입력 없이 1탭), 위 입력창의 `추가`
  (명령 문법 없이 바로 저장), 남은/완료 개수 표시
- **기억**: 검색창(키워드) + `검색`/`전체`, 기억마다 `복사`/`삭제`, 새 기억 입력 + `저장`,
  내장 현장 참고 노트 5건 포함
- **백업**: 아래 3번

### 3. 전체 백업 (JSON) + SHA-256 검증
- **`전체 백업 내보내기 (JSON)`** 한 번:
  1. 할 일·기억·증거 로그 전체를 JSON 한 파일로 만듭니다.
  2. 앱 전용 외부 저장소에 씁니다(저장 권한 불필요):
     `/sdcard/Android/data/com.technote.governor.step01/files/TechNoteBackup/TechNoteBackup_YYYYMMDD_HHMMSS.json`
     같은 폴더에 `SHA256SUMS.txt`도 씁니다.
  3. 곧바로 저장 위치 선택창(`ACTION_CREATE_DOCUMENT`)이 떠서 **문서 폴더 등 원하는 곳에도**
     같은 파일을 저장할 수 있습니다.
  4. `백업 파일 공유`(FileProvider + `ACTION_SEND`)로 카카오톡·메일·드라이브로 바로 보낼 수 있습니다.
- 파일 형식 `technote-backup/1`: `tasks`, `memories`, `evidence`, `counts`, `integrity`.
  `integrity.sha256`은 같은 JSON에서 해시 값만 `PENDING`으로 바꾼 문자열의 SHA-256입니다.
  앱의 `백업 검증 (SHA-256)` 버튼이 파일을 다시 읽어 이 값을 재계산해 비교합니다.
  (앱 없이도 검증 가능: 해시 값을 `PENDING`으로 바꿔 SHA-256을 계산하면 됩니다.)
- **증거 로그 뷰어**를 백업 탭으로 옮겼고, `무결성 검사` 버튼이 기록마다 SHA-256을 다시
  계산해 일치/불일치 건수를 보여 줍니다.

### 4. 그대로 유지된 것 (v0.2)
- 인터넷 권한 없음 (오프라인 전용), `QUERY_ALL_PACKAGES`로 설치 앱 전체 동적 발견
- 금융/결제 앱 이중 차단(인덱스 제외 + 실행 직전 재검증), 이름이 겹치면 실행하지 않고 후보 안내
- 로컬 두뇌 `LocalBrain` (SQLite `assistant.db`): 할 일·기억·오늘 요약
- 한국어 명령 해석, 앱 이름 일치(한/영·줄임말·오타), 화면+텍스트+한국어 TTS
- 블루투스 SCO 오디오 라우팅, Android 12+ 온디바이스 SpeechRecognizer 우선
- STOP 버튼(STT 취소 + TTS 정지 + SCO 해제), 증거 로그(SQLite + evidence_log.jsonl, SHA-256)

## 앱이 요청하는 권한 (최종 APK 실제 값)

| 권한 | 이유 |
|---|---|
| `RECORD_AUDIO` | 음성 명령 |
| `MODIFY_AUDIO_SETTINGS` | 블루투스 SCO 라우팅 |
| `BLUETOOTH`, `BLUETOOTH_ADMIN` (maxSdk 30) | 헤드셋 연결 확인 (Android 11 이하) |
| `BLUETOOTH_CONNECT` | 헤드셋 확인 (Android 12+) |
| `QUERY_ALL_PACKAGES` | 설치 앱 전체 발견 |
| `ACCESS_NETWORK_STATE` | ML Kit 내부 전송 라이브러리가 자동 추가. **연결 상태를 읽는 권한일 뿐 네트워크를 열 수 없음** |
| `com.technote.governor.step01.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | AndroidX 자동 추가(앱 내부 리시버 보호) |

`android.permission.INTERNET`은 **없습니다**. 카메라 권한도 요청하지 않습니다
(기기 카메라 앱에 파일 URI를 넘겨 촬영하는 방식).

## 명령 예시

```
사진 읽기 / 글자 읽기 / 카메라로 글자 읽기 / 갤러리에서 사진 읽기
백업 / 전체 백업 내보내기

할 일 추가 우유 사기 / 할 일 목록 / 다 했어 / 완료 우유 사기
기억해 3층 건물 관리비 12월 20일 납부 / 기억 찾아줘 관리비 / 기억 목록
오늘 요약 / 도움말
유튜브 켜줘 / 카톡 열어줘 / 네이버 지도 실행 / 설정 열어 / 알람 보여줘
```

## 설치 (실기기)

1. Release 자산 `TechNote_DEVICE_TEST_LG_VELVET.apk` 다운로드
2. "출처를 알 수 없는 앱 설치" 허용 후 설치 (debug 서명 APK)
3. 첫 실행 시 마이크 / (Android 12+) 주변 기기 권한 허용
4. **오늘** 탭에서 `사진 글자 읽기 — 갤러리에서 고르기`로 오류 코드가 찍힌 사진을 골라
   글자가 화면에 나오고 음성으로 읽히는지 확인
5. **작업** 탭에서 `완료` 1탭, **기억** 탭에서 검색, **백업** 탭에서 `전체 백업 내보내기` →
   저장 위치 선택 → `백업 검증 (SHA-256)` 순서로 확인

## 빌드 · 검증

```bash
export JAVA_HOME=/workspace/.toolchain/jdk-17.0.21.1+2
export GRADLE_USER_HOME=/workspace/.toolchain/gradle-home
./gradlew clean assembleDebug
# 산출물: app/build/outputs/apk/debug/app-debug.apk

# 순수 로직 JVM 검증 (APK에 들어가는 같은 코드)
java -cp <kotlin-compiler-embeddable.jar>:<kotlin-stdlib.jar>:<trove4j.jar>:<annotations.jar> \
  org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -classpath <kotlin-stdlib.jar> -d out \
  app/src/main/java/com/technote/governor/step01/AppNameMatcher.kt \
  app/src/main/java/com/technote/governor/step01/BrainCommandParser.kt \
  app/src/main/java/com/technote/governor/step01/FieldCommand.kt \
  app/src/main/java/com/technote/governor/step01/BackupJson.kt \
  tools/MatcherCheck.kt tools/BrainCommandCheck.kt tools/OcrBackupCheck.kt
java -cp out:<kotlin-stdlib.jar> com.technote.governor.step01.MatcherCheck
java -cp out:<kotlin-stdlib.jar> com.technote.governor.step01.BrainCommandCheck
java -cp out:<kotlin-stdlib.jar> com.technote.governor.step01.OcrBackupCheck sample-backup.json
# sample-backup.json은 Python json 파서로도 열리고, 해시를 PENDING으로 바꿔 SHA-256을
# 다시 계산하면 integrity.sha256과 같습니다.
```

APK 확인:
```bash
aapt dump badging   app-debug.apk | grep -E "package:|uses-permission|native-code"
aapt dump permissions app-debug.apk        # INTERNET 없음 확인
apksigner verify --print-certs app-debug.apk
```

빌드 환경: JDK 17 (Temurin 17.0.21.1), Gradle 8.7(wrapper), AGP 8.5.2, Kotlin 1.9.24,
compileSdk/targetSdk 34, minSdk 26, build-tools 34.0.0

CI: `.github/workflows/android-build.yml`은 연결된 GitHub App에 `workflows` 쓰기 권한이 없어
저장소에 커밋되어 있지 않습니다. 이번 APK도 로컬 toolchain에서 빌드했습니다.

## 실기기 미검증 항목 (UNVERIFIED)

- LG V50 / Galaxy S25·S26 설치·실행
- **실제 사진에서의 한국어 OCR 정확도** (글자 크기·각도·조명·반사에 따라 다름)
- 카메라 앱 인텐트·갤러리 선택 동작, 촬영 사진의 회전 보정 결과
- 기기에서 발견되는 앱 개수와 금융 앱 라벨 분류 결과
- 실제 Bluetooth 헤드셋(E12, Q36) STT 품질, SCO 라우팅, 기기 TTS 한국어 음성
- 저장 위치 선택(SAF)에서 제조사 파일 앱별 동작 차이
- 접근성 기반 타 앱 화면 자동 조작은 포함하지 않았습니다(사용자가 접근성 서비스를 켜야 하는 영역).
