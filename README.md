# koebako

Офлайн-ввод голосом для Android на [tinyasr](https://github.com/dkaraush/tinyasr) (Telegram):
голосовая клавиатура (IME) и системный сервис распознавания речи (`RecognitionService`).
Модель en-ru-uk (~35 МиБ) лежит в APK, интернет не нужен.

## Что умеет

- **Системный голосовой ввод.** Настройки → Язык и ввод → Голосовой ввод → koebako. Любое
  приложение, спрашивающее у Android распознавание речи (`SpeechRecognizer`), получает текст от koebako.
- **Голосовая клавиатура.** Subtype с `imeSubtypeMode="voice"` — именно это ищет кнопка Voice input
  в FlorisBoard (и других клавиатурах). Слова появляются по мере речи и вставляются в поле через
  `InputConnection.commitText`. Кнопка RU/EN/UK переключает язык, `⌨` возвращает к обычной клавиатуре.
- Языки: русский, английский, украинский (модель `en-ru-uk`).

## Как устроено

- `third_party/tinyasr` — исходники tinyasr (Apache-2.0), коммит `c2e03f26`.
- `engine/` — Rust JNI-обёртка: `Models::load_file`, streaming-сессия, события `commit`/`partial`
  склеиваются в строку `delta\u0001partial` (Kotlin ничего не парсит). Поток прибивается к big-ядрам,
  `tinyasr_set_threads`, `low_cpu=true`.
- `app/` — Kotlin без AndroidX: `Engine` (JNI + распаковка модели из assets в `filesDir`),
  `Listener` (AudioRecord 16 кГц моно → сессия), `VoiceImeService`, `VoiceRecognizer`, `SetupActivity`.

## Сборка

Нужны JDK 17, Android SDK (platform 35, build-tools 35), NDK r27c, Rust stable с target
`aarch64-linux-android` и `cargo-ndk`.

```
scripts/fetch-models.sh     # модели в app/src/main/assets (sha256 проверяются)
scripts/build-engine.sh     # libkoebako.so -> app/src/main/jniLibs/arm64-v8a
./gradlew assembleDebug
```

`scripts/build.sh` делает всё сразу. `ANDROID_HOME` и `ANDROID_NDK_HOME` можно переопределить.

## Установка

```
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

1. Открыть «koebako» → «Разрешить микрофон».
2. «Включить клавиатуру» → включить koebako в списке.
3. «Сделать голосовым вводом системы» → выбрать koebako (пункт может называться
   «Распознавание речи» / «Голосовой ввод»).

## Проверка движка на хосте

```
cargo run --release --example host_check -- <asr.tzf> <silero_vad.onnx> ru <16k.wav>
```

## Ограничения

- На телефоне не запускалось (сборка без устройства). Мерено только на 4-ядерном VPS:
  на 6.7 с русской речи 2.1 с вычислений в `low_cpu` (≈0.5 с худший всплеск), текст совпал с эталоном.
- ~120 МиБ RSS в процессе клавиатуры, пока модель загружена.
- `EXTRA_AUDIO_SOURCE` (чужой аудиопоток в RecognitionService) игнорируется — пишется с микрофона.
- APK подписан отладочным ключом.
