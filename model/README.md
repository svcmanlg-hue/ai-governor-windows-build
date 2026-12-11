# Vosk 한국어 모델 (빌드 입력)

`v0.7.0-voiceos`는 이 폴더의 `vosk-model-small-ko-0.22.zip`을 빌드할 때 풀어서
APK `assets/vosk-ko`에 넣습니다. 그 zip은 **저장소에 커밋하지 않았습니다.**

이유: 풀린 모델의 `graph/HCLr.fst`가 181 MB로 GitHub 파일당 100 MB 제한을 넘고,
zip(87 MB) 한 덩어리를 push하면 이 환경에서는 `HTTP 413`으로 거부되었습니다.
APK 안에는 모델이 그대로 들어가므로 **폰에서는 아무것도 내려받지 않습니다.**

## 준비 (한 번)

```
tools/fetch-vosk-model.sh
```

스크립트가 하는 일:

```
curl -L -o model/vosk-model-small-ko-0.22.zip \
  https://alphacephei.com/vosk/models/vosk-model-small-ko-0.22.zip
sha256sum -c   # eea36124087fed26c59996a4761519458e3bd185e8ea9d9865ad8760c4a1d989
```

- 크기: 86,914,329 bytes
- SHA-256: `eea36124087fed26c59996a4761519458e3bd185e8ea9d9865ad8760c4a1d989`
- 풀린 크기: 264,364,749 bytes / 16개 파일 (앱이 첫 실행 때 `files/vosk-ko`로 복사)
- 출처: https://alphacephei.com/vosk/models (Apache-2.0)
