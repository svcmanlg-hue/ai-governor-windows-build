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
