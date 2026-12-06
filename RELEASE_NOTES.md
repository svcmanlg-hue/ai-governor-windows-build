## STEP-01 로컬 AI 거버너 — debug APK

### 다운로드
- `TechNote_DEVICE_TEST_LG_VELVET.apk` (debug 서명)
- `SHA256SUMS.txt` (APK 해시)

### 포함 기능
- 오프라인 우선 설계: 인터넷 권한 없음, 외부 클라우드 API 의존 없음
- 블루투스 SCO 오디오 라우팅: 헤드셋 마이크 입력(STT) + TTS 출력
- Android SpeechRecognizer(오프라인 우선) + 화면 텍스트 명령 입력 대체 경로
- 한국어 TextToSpeech(`Locale.KOREA`)로 실행 결과(성공/차단/실패) 낭독
- 앱 실행 허용목록 9종: 설정, 시계/알람, 캘린더, 카메라, 연락처, 전화, 계산기, 메모, 브라우저
  (PackageManager 동적 해석 → LG V50 / Galaxy 공통 동작 목표)
- 금융/결제 앱 하드 차단(키워드 + 패키지명, 실행 직전 재검증)
- 실제 STOP 버튼: SpeechRecognizer.cancel() + TextToSpeech.stop() + SCO 해제 + 대기명령 폐기
- 증거 로그: SQLite + `evidence_log.jsonl`, 각 기록에 SHA-256 포함, 앱 내 열람/복사

### 검증 상태 (NO VERIFY → NO PASS)
- PASS: GitHub Actions에서 `gradle assembleDebug` 성공, APK 생성·해시·매니페스트 확인 (워크플로 로그 참조)
- UNVERIFIED: LG V50 / Galaxy S25·S26 실기기 설치·실행, 실제 헤드셋 마이크 STT 품질,
  기기 TTS 한국어 음성, OEM 패키지명 해석 결과

### 설치
debug 서명 APK이므로 "출처를 알 수 없는 앱 설치"를 허용한 뒤 설치하세요.

### 사용
1. 앱 실행 → 마이크/주변기기 권한 허용
2. Bluetooth 헤드셋 페어링 후 "음성 입력" → "설정 열어" / "카메라 열어"
3. 실패하면 "명령 실행" 텍스트 입력으로 같은 명령 수행
4. 화면 하단 증거 로그에서 매 판정(ALLOW/BLOCK/FAIL)과 SHA-256 확인
