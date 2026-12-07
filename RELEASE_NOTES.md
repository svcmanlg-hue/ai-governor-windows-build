## 통합 로컬 AI v0.2 — `0.2.0-unified` (debug APK)

### 다운로드
- `TechNote_DEVICE_TEST_LG_VELVET.apk` (debug 서명, versionCode 2)
- `SHA256SUMS.txt` (APK 해시)

### v0.2에서 새로 된 것
- **설치된 앱 전체 실행**: `QUERY_ALL_PACKAGES` + PackageManager로 기기의 모든 실행 가능 앱을
  발견하고, 말한 이름으로 실행합니다. (v0.1은 9개 허용목록만 가능)
  - `유튜브 켜줘`, `카톡 열어줘`, `네이버 지도 실행`, `설정 열어`
  - 한/영 이름, 줄임말(카톡→카카오톡), 유사 철자(유투브), 붙여쓰기 모두 처리
  - 이름이 여러 앱과 겹치면 실행하지 않고 후보를 알려 줍니다
- **금융 앱 이중 차단**: 인덱스 생성 시 제외 + 실행 직전 재검증. 화면에 "금융 앱 N개 차단" 표시
- **로컬 두뇌(`LocalBrain`, SQLite `assistant.db`)**:
  - 할 일: `할 일 추가 ...`, `할 일 목록`, `다 했어`, `완료 ...`
  - 기억: `기억해 ...`, `기억 찾아줘 <키워드>`, `<키워드> 찾아줘`, `기억 목록`
  - 요약: `오늘 요약` (남은 할 일 + 오늘 기억 + 최근 실행 기록)
  - 내장 현장 참고 노트 5건(검색 가능, [내장참고] 표시)
- **화면 + 텍스트 + 음성 동시 출력**: 결과 카드(제목/본문)와 한국어 TTS가 같은 내용을 동시에 전달,
  `결과 복사` 버튼 추가
- 버전 `0.2.0-unified` (versionCode 2), 앱 이름 `통합 로컬 AI v0.2`

### 그대로 유지된 것
- 인터넷 권한 없음 (오프라인 전용)
- 블루투스 SCO 마이크 입력 + TTS 출력 라우팅
- SpeechRecognizer 오프라인 우선 (Android 12+ 온디바이스 인식기 우선)
- STOP 버튼: STT 취소 + TTS 정지 + SCO 해제
- 증거 로그: SQLite + `evidence_log.jsonl`, SHA-256, 앱 내 열람/복사

### 검증 상태 (NO VERIFY → NO PASS)
PASS (이 환경에서 실제 실행)
- `./gradlew clean assembleDebug` → BUILD SUCCESSFUL, 0 errors
- aapt: versionCode 2 / versionName 0.2.0-unified / `QUERY_ALL_PACKAGES` 있음 / `INTERNET` 없음
- apksigner: debug 서명 v2 검증 통과
- 앱 이름 일치 규칙 JVM 검증 33/33 PASS (한국어·영문·줄임말·오타·금융 차단·오탐 방지)
- 한국어 명령 해석 JVM 검증 20/20 PASS (할 일·기억·요약·앱 명령 분리)

UNVERIFIED (실기기에서 확인해야 함)
- LG V50 / Galaxy S25·S26 설치·실행, 발견 앱 수, 금융 앱 라벨 분류
- 실제 헤드셋 마이크 STT 품질, SCO 라우팅, 기기 TTS 한국어 음성
- 접근성 기반 타 앱 화면 자동 조작은 포함하지 않음 (사용자가 AccessibilityService를 켜야 하는 영역)

### 설치
debug 서명 APK입니다. "출처를 알 수 없는 앱 설치"를 허용한 뒤 설치하세요.

### 사용
1. 앱 실행 → 마이크/(Android 12+) 주변 기기 권한 허용
2. 상단 배너에서 "실행 가능 앱 N개 · 금융 앱 M개 차단" 확인
3. "음성 입력" 또는 텍스트 입력으로 명령
   - 앱: `유튜브 켜줘`, `카톡 열어줘`
   - 할 일: `할 일 추가 우유 사기`, `할 일 목록`, `다 했어`
   - 기억: `기억해 ...`, `기억 찾아줘 관리비`
   - 요약: `오늘 요약`
4. 결과는 화면 카드·텍스트·음성으로 동시에 출력, "결과 복사"로 텍스트 복사
5. STOP을 누르면 음성인식·발화·SCO가 즉시 중단
6. 하단 증거 로그에서 모든 판정(ALLOW/BLOCK/FAIL)과 SHA-256 확인
