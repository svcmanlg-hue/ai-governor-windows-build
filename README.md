# STEP-01 로컬 AI 거버너 (Android, debug APK)

`app-debug.apk` → 배포 자산 이름 **TechNote_DEVICE_TEST_LG_VELVET.apk**

## 이 빌드에서 실제로 구현된 것

| 항목 | 상태 |
|---|---|
| 오프라인 우선 (인터넷 권한 없음) | 구현됨 |
| 블루투스 SCO 오디오 라우팅 (마이크/TTS) | 구현됨 (코드 경로) |
| Android `SpeechRecognizer` (오프라인 우선 요청) | 구현됨 |
| 온디바이스 음성인식 (Android 12+, 있으면 우선 사용) | 구현됨 |
| 화면 텍스트 명령 입력 (대체 경로) | 구현됨 |
| 한국어 `TextToSpeech` 결과 낭독 (`Locale.KOREA`) | 구현됨 |
| 앱 제어 허용목록 (PackageManager 동적 해석) | 구현됨 (9종) |
| 금융/결제 앱 하드 차단 (코드) | 구현됨 |
| STOP 버튼 (STT 취소 + TTS 정지 + SCO 해제) | 구현됨 |
| 증거 로그 (SQLite + `evidence_log.jsonl` + SHA-256) | 구현됨 |
| 앱 내 로그 열람 / 복사 | 구현됨 |
| LG V50 · Galaxy S26 실기기 런타임 | **UNVERIFIED** (이 환경에 실기기 없음) |

## 허용목록 (실행 가능한 앱)

설정 · 시계/알람 · 캘린더 · 카메라 · 연락처 · 전화 · 계산기 · 메모 · 브라우저

목록에 없는 앱은 절대 ALLOW 되지 않습니다(FAIL 처리).

## 금융 차단

- 명령 키워드: 은행, 카드, 송금, 이체, 결제, 대출, 증권, 주식, 토스, 카카오뱅크, 카카오페이,
  케이뱅크, 신한, 국민은행, 우리은행, 하나은행, 농협, 삼성페이, 페이코, 네이버페이, bank, payment, wallet 등
- 패키지 토큰: kakaobank, toss, kbcard, kbank, shinhan, wooribank, hanabank, nh.smart,
  spay/samsungpay, kakaopay, payco, naverpay, naverfin, bank 등
- 기기에 설치된 금융 앱은 런처 목록에서 자동 탐지해 화면에 표시하고, 실행 직전 재검증에서 다시 차단합니다.

## 판정 흐름

```
음성/텍스트 명령 → GovernorEngine.decide()
   ├ BLOCK  : 금융 키워드/패키지 → 즉시 차단, TTS로 사유 낭독
   ├ FAIL   : 허용목록에 없음 / 대상 앱 미설치 → 미실행, 사유 낭독
   └ ALLOW  : AppController.launch() → 실행 직전 재검증(decide 재호출) → 패키지 실행
                └ 실패 시 FAIL 기록
   → EvidenceLogger: SQLite + evidence_log.jsonl, SHA-256(ts|stage|command|decision|pkg|result|device)
```

## 증거 로그

- SQLite: `evidence.db` (테이블 `evidence`)
- 파일: `files/evidence_log.jsonl` (append-only, 한 줄 = JSON 한 건)
- 앱 화면에서 50건 표시, "로그 복사"로 전체 텍스트 클립보드 복사
- 각 행의 sha256은 해당 행 필드 전체의 해시 → 사후 변조 여부 확인 가능

## 설치 (실기기)

1. Release 자산 `TechNote_DEVICE_TEST_LG_VELVET.apk` 다운로드
2. "출처를 알 수 없는 앱 설치" 허용 후 설치 (debug 서명 APK)
3. 첫 실행 시 마이크 / (Android 12+) 주변 기기 권한 허용
4. Bluetooth 헤드셋(E12, Q36 등)을 페어링한 뒤 "음성 입력" → "설정 열어" 처럼 명령

## 빌드

```bash
./gradlew assembleDebug
# 산출물: app/build/outputs/apk/debug/app-debug.apk
```

CI: 워크플로 파일 `.github/workflows/android-build.yml`은 **아직 이 저장소에 없습니다**
(연결된 GitHub App 설치 권한에 `workflows`가 없어 push가 403으로 거부됨).
파일 내용은 준비되어 있으므로, GitHub 연결에서 Actions/워크플로 쓰기를 허용하거나
GitHub 웹 편집기로 해당 경로에 파일을 추가하면 다음 push부터 자동 빌드·Release 첨부가 동작합니다.

빌드 환경: JDK 17, Gradle 8.7(wrapper), AGP 8.5.2, Kotlin 1.9.24, compileSdk/targetSdk 34, minSdk 26

## 실기기 미검증 항목 (UNVERIFIED)

- LG V50 / Galaxy S25·S26 에서의 실제 설치·실행
- 실제 Bluetooth 헤드셋 마이크로의 STT 인식 품질, SCO 라우팅 동작
- 기기 TTS 엔진의 한국어 음성 유무 및 헤드셋 출력
- OEM별 앱 패키지명 해석 결과 (예: LG 기본 앱)
- 런처별 금융 앱 자동 탐지 결과
