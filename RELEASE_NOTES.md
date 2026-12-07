## 통합 로컬 AI v0.3 — `0.3.0-field` (debug APK)

### 다운로드
- `TechNote_DEVICE_TEST_LG_VELVET.apk` (debug 서명, versionCode 3, 26.4 MB)
- `SHA256SUMS.txt` (APK 해시)

### v0.3에서 새로 된 것
- **오프라인 사진·카메라 글자 읽기(OCR)**: 오늘 탭의 두 버튼 또는 `사진 읽기` / `글자 읽기` /
  `카메라로 글자 읽기` / `갤러리에서 사진 읽기` 명령. 읽은 글자를 화면·텍스트·한국어 TTS로
  동시에 보여 주고, `기억에 저장` 1탭으로 `assistant.db`에 저장합니다.
  - ML Kit 한국어 **번들 모델**이 APK 안에 들어 있어 인터넷 없이 동작합니다
    (`assets/mlkit-google-ocr-models/.../Kore_ctc/…`, `lib/.../libmlkit_google_ocr_pipeline.so`)
  - ML Kit 전송 라이브러리가 요구한 `INTERNET` 권한은 매니페스트 병합에서 제거(REJECTED) —
    최종 APK에 인터넷 권한이 없습니다.
- **4탭 현장 흐름**: `오늘 · 작업 · 기억 · 백업`
  - 오늘: 오늘 요약 · 사진 글자 읽기 · 실행 가능 앱 수와 설치 앱 목록(눌러서 실행)
  - 작업: 남은 할 일 목록 + 항목마다 `완료` 1탭, 입력창에서 바로 추가
  - 기억: 키워드 검색 + `복사`/`삭제`, 새 기억 저장, 내장 현장 참고 노트
  - 백업: 아래
- **전체 백업(JSON) + 검증**
  - `전체 백업 내보내기` 1탭 → `Android/data/com.technote.governor.step01/files/TechNoteBackup/`
    에 할 일·기억·증거 로그를 한 파일로 저장 + `SHA256SUMS.txt`
  - 이어서 저장 위치 선택창이 떠서 문서 폴더 등 원하는 곳에도 저장, `백업 파일 공유`로 전송
  - `백업 검증 (SHA-256)`: 파일을 다시 읽어 해시 재계산·비교
  - `무결성 검사`: 증거 로그 기록별 SHA-256 재계산 결과(일치/불일치) 표시
- 버전 `0.3.0-field` (versionCode 3), 앱 이름 `통합 로컬 AI v0.3`
- APK에는 arm64-v8a·armeabi-v7a 네이티브 라이브러리만 포함(에뮬레이터용 x86 제외, 약 22 MB 절감)

### 그대로 유지된 것
- 인터넷 권한 없음 (오프라인 전용), `QUERY_ALL_PACKAGES` 기반 설치 앱 전체 발견
- 금융 앱 이중 차단, 앱 이름 일치(한/영·줄임말·오타), 모호하면 실행 안 함
- 로컬 두뇌(`assistant.db`): 할 일·기억·오늘 요약
- 화면 + 텍스트 + 한국어 TTS 동시 출력, STOP 버튼, 블루투스 SCO 라우팅
- 증거 로그(SQLite + `evidence_log.jsonl`, SHA-256)

### 검증 상태 (NO VERIFY → NO PASS)
PASS (이 환경에서 실제 실행)
- `./gradlew clean assembleDebug` → BUILD SUCCESSFUL, 0 errors
- aapt: versionCode 3 / versionName 0.3.0-field / `QUERY_ALL_PACKAGES` 있음 /
  **INTERNET 없음** / native-code arm64-v8a, armeabi-v7a
- 매니페스트 병합 로그: `INTERNET` 요청이 `tools:node="remove"`로 REJECTED,
  FileProvider·mlkitinitprovider 등록 확인
- APK 안에 한국어 OCR 모델 asset과 OCR 네이티브 라이브러리 존재 확인
- apksigner: debug 서명 v2 검증 통과
- JVM 검증: 앱 이름 일치 33/33 · 한국어 명령 해석 20/20 · v0.3 OCR/백업 36/36 (총 89/89)
- 백업 JSON을 Python json 파서로 파싱하고 해시를 독립 재계산해 일치 확인
- Android lint: 0 errors

UNVERIFIED (실기기에서 확인해야 함)
- LG V50 / Galaxy S25·S26 설치·실행
- 실제 사진의 한국어 OCR 정확도, 카메라·갤러리 인텐트, 촬영 사진 회전 보정
- 발견 앱 수·금융 앱 분류, 헤드셋 STT·SCO, 기기 TTS 한국어 음성
- 제조사 파일 앱의 저장 위치 선택(SAF) 동작 차이
