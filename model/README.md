# 온디바이스 로컬 LLM (빌드 입력)

`v0.8.0-localai`는 이 폴더의 GGUF 파일 하나를 APK `assets/llm/model.gguf`로 넣습니다.
APK 안에 들어가므로 **폰에서는 아무것도 내려받지 않고**, 앱은 여전히 `INTERNET` 권한이
없습니다(완전 오프라인).

## 모델

| 항목 | 값 |
|---|---|
| 모델 | HyperCLOVA X SEED Text Instruct 0.5B (네이버, 한국어 우선 소형 instruct 모델) |
| 양자화 | Q4_K_M GGUF |
| 파일 | `hyperclovax-seed-0.5b-instruct-q4_k_m.gguf` |
| 크기 | 368,182,560 바이트 |
| SHA-256 | `a3c309d7d17621bb3d2d2bc91f76521db568f6249c61638e035b8c09e2b2ddbe` |
| 채팅 형식 | ChatML (`<|im_start|>role ... <|im_end|>`), `app/src/main/java/.../LlmText.kt`가 같은 바이트를 만든다 |
| 받는 곳 | https://huggingface.co/mradermacher/HyperCLOVAX-SEED-Text-Instruct-0.5B-GGUF |
| 원본 | https://huggingface.co/naver-hyperclovax/HyperCLOVAX-SEED-Text-Instruct-0.5B |
| 라이선스 | HyperCLOVA X SEED Model License Agreement → `HYPERCLOVAX-LICENSE.txt` |

라이선스 조건에 따라 모델 문서와 함께 라이선스 전문과 고지가 APK `assets/llm/`에
같이 들어가고(`LICENSE-hyperclovax.txt`, `NOTICE.txt`), 앱 화면과 이 저장소 문서에
"Powered by HyperCLOVA X"를 표시합니다.

이 파일은 저장소에 커밋하지 않았습니다. 368 MB는 GitHub 파일당 100 MB 제한을 넘고,
이 환경의 push는 50 MB에서 거부되기 때문입니다. APK 안에는 모델이 그대로 들어갑니다.

## 준비 (한 번)

```
tools/fetch-llm-model.sh
```

## 왜 0.5B인가

- 이 작업 환경은 파일 하나가 512 MiB를 넘으면 저장할 수 없습니다(fuse 파일시스템 제한).
  APK는 Vosk 음성모델까지 합쳐 약 495 MB로, 그 한계 안에서 가장 큰 한국어 모델이 0.5B급입니다.
- 1.5B급(Q4_K_M 약 1.1 GB)은 APK가 1.2 GB가 되어 이 환경에서 만들 수도, 50 MB 단위로
  나눠 올릴 수도 없습니다. 다음 버전에서 모델만 따로 배포하는 방식(예: 앱은 모델 없이
  배포하고, 모델 파일을 내려받아 앱 폴더에 넣는 방식)을 검토해야 합니다.
- 품질은 실측으로 확인했습니다: 한국어 문장은 자연스럽지만 0.5B라서 사실관계는 틀릴 수
  있습니다. 잠금화면·앱 실행·OCR·기억 같은 고정 동작은 모델을 거치지 않고 코드가 처리합니다.
