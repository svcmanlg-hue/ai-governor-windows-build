# 통합 로컬 AI v0.2 (Android, debug APK)

`app-debug.apk` → 배포 자산 이름 **TechNote_DEVICE_TEST_LG_VELVET.apk**
버전: `0.2.0-unified` (versionCode 2) · 패키지: `com.technote.governor.step01`

## 이 빌드에서 실제로 구현된 것

| 항목 | 상태 |
|---|---|
| 오프라인 전용 (INTERNET 권한 없음) | 구현됨 |
| 설치된 앱 전체 동적 발견 (`QUERY_ALL_PACKAGES` + PackageManager) | 구현됨 |
| 금융/결제/증권 앱 하드 차단 (패키지 토큰 + 화면 라벨, 실행 직전 재검증) | 구현됨 |
| 앱 이름 일치: 한/영, 줄임말(카톡→카카오톡), 유사 철자, 붙여쓰기 | 구현됨 · JVM 검증 33/33 PASS |
| 이름이 여러 앱과 겹치면 실행하지 않고 후보를 알려줌 | 구현됨 |
| 로컬 두뇌 `LocalBrain` (SQLite `assistant.db`): 할 일·기억·오늘 요약 | 구현됨 |
| 한국어 명령 해석 (할 일 추가/목록/완료, 기억해/찾아줘, 오늘 요약, 도움말) | 구현됨 · JVM 검증 20/20 PASS |
| 화면 + 텍스트 + 한국어 TTS 동시 출력 (`Locale.KOREA`) | 구현됨 |
| 결과 복사 버튼 (구조화 결과 카드) | 구현됨 |
| 블루투스 SCO 오디오 라우팅 (헤드셋 마이크 / TTS 출력) | 구현됨 (코드 경로) |
| Android `SpeechRecognizer` (오프라인 우선 요청, 12+ 온디바이스 우선) | 구현됨 |
| STOP 버튼 (STT 취소 + TTS 정지 + SCO 해제) | 구현됨 |
| 증거 로그 (SQLite `evidence.db` + `evidence_log.jsonl`, SHA-256) | 구현됨 |
| LG V50 · Galaxy S25/S26 실기기 런타임 | **UNVERIFIED** (이 환경에 실기기 없음) |
| 접근성 기반 타 앱 화면 자동 조작 | **미포함** (AccessibilityService를 사용자가 켜야 하는 영역) |

## 명령 예시

```
할 일 추가 우유 사기
할 일 목록 / 할일 보여줘
다 했어            (남은 할 일이 1개면 완료, 여러 개면 어느 것인지 물음)
완료 우유 사기
기억해 3층 건물 관리비 12월 20일 납부
기억 찾아줘 관리비   /   관리비 찾아줘
기억 목록
오늘 요약
도움말

유튜브 켜줘 / 카톡 열어줘 / 네이버 지도 실행 / 설정 열어 / 알람 보여줘
```

## 앱 발견과 판정

```
[앱 인덱스] PackageManager.queryIntentActivities(ACTION_MAIN + CATEGORY_LAUNCHER)
   └ 금융 앱(패키지 토큰·라벨) 제외 → "실행 가능 앱 N개 · 금융 앱 M개 차단" 화면 표시

[명령] 금융 키워드 검사 → 앱 이름 추출("켜줘/열어/실행" 제거) → 이름 점수 계산
   ├ BLOCK : 금융 키워드/패키지 → 즉시 차단
   ├ FAIL  : 일치 없음 / 동점(모호) → 실행 안 함, 후보·사유 안내
   └ ALLOW : AppController.launch() → decide() 재검증 → startActivity
```

이름 점수: 정확 일치 1000 · 별칭 900+ · 이름 포함 800+ · 글자 순서 700+ · 유사 철자 600+ · 패키지명 550+.
`지도`처럼 여러 앱과 같은 점수로 겹치면 실행하지 않고 "여러 앱이 일치합니다"로 되묻습니다.

## 금융 차단

- 명령 키워드: 은행, 카드, 송금, 이체, 결제, 대출, 예금, 적금, 계좌, 증권, 주식, 투자, 코인,
  토스, 카카오뱅크/페이, 케이뱅크, 신한, 국민/우리/하나/농협은행, 삼성페이, 페이코, 네이버페이, bank, payment, wallet 등
- 패키지 토큰: kakaobank, toss, kbcard, kbank, shinhan, wooribank, hanabank, nh.smart,
  spay/samsungpay, kakaopay, payco, naverpay, naverfin, bank, card, securities 등
- 라벨 단어: 은행·뱅크·카드·증권·주식·뱅킹·토스·삼성페이 등 (페이스북은 예외)
- 앱 인덱스 생성 시 제외 + 실행 직전 재검증의 이중 차단

## 증거 로그

- SQLite: `evidence.db` (테이블 `evidence`)
- 파일: `files/evidence_log.jsonl` (append-only, 한 줄 = JSON 한 건)
- 앱 화면에서 50건 표시, "로그 복사"로 전체 텍스트 클립보드 복사
- 각 행 sha256 = (ts|stage|command|decision|pkg|result|device) 해시 → 사후 변조 확인

## 설치 (실기기)

1. Release 자산 `TechNote_DEVICE_TEST_LG_VELVET.apk` 다운로드
2. "출처를 알 수 없는 앱 설치" 허용 후 설치 (debug 서명 APK)
3. 첫 실행 시 마이크 / (Android 12+) 주변 기기 권한 허용
4. 화면에 표시되는 "실행 가능 앱 N개 · 금융 앱 M개 차단" 확인
5. Bluetooth 헤드셋(E12, Q36 등) 페어링 → "음성 입력" → "유튜브 켜줘" / "할 일 목록"

## 빌드 · 검증

```bash
./gradlew clean assembleDebug
# 산출물: app/build/outputs/apk/debug/app-debug.apk

# 순수 로직(앱 이름 일치 / 한국어 명령 해석) JVM 검증
java -cp <kotlin-compiler-embeddable.jar>:<kotlin-stdlib.jar> \
  org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -classpath <kotlin-stdlib.jar> \
  -d out tools/MatcherCheck.kt tools/BrainCommandCheck.kt \
  app/src/main/java/com/technote/governor/step01/AppNameMatcher.kt \
  app/src/main/java/com/technote/governor/step01/BrainCommandParser.kt
java -cp out:<kotlin-stdlib.jar> com.technote.governor.step01.MatcherCheck
java -cp out:<kotlin-stdlib.jar> com.technote.governor.step01.BrainCommandCheck
```

APK 확인:
```bash
aapt dump badging app-debug.apk | grep -E "package:|uses-permission"
apksigner verify --print-certs app-debug.apk
```

빌드 환경: JDK 17 (Temurin 17.0.21.1), Gradle 8.7(wrapper), AGP 8.5.2, Kotlin 1.9.24,
compileSdk/targetSdk 34, minSdk 26, build-tools 34.0.0

CI: `.github/workflows/android-build.yml`은 이 저장소에 커밋되어 있지 않습니다
(연결된 GitHub App에 `workflows` 쓰기 권한이 없음). 이번 APK는 로컬 toolchain에서 빌드했습니다.

## 실기기 미검증 항목 (UNVERIFIED)

- LG V50 / Galaxy S25·S26 에서의 실제 설치·실행
- 기기에서 발견되는 앱 개수와 금융 앱 라벨 분류 결과
- 실제 Bluetooth 헤드셋 마이크 STT 인식 품질, SCO 라우팅
- 기기 TTS 엔진의 한국어 음성 유무 및 헤드셋 출력
- 한국어 발음 변형(사투리·빠른 발음)에 대한 인식률
