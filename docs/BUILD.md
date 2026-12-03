# Сборка IOT Kiosk

Gradle Wrapper 9.6.0 проверяет SHA-256 дистрибутива. Для сборки нужны JDK 17 или новее, Android SDK Platform 37.2, Build Tools 36.0.0 и доступ к Google Maven, Maven Central, Gradle Plugin Portal и Maven Mozilla при первом запуске. GeckoView закреплён на стабильной версии 161.0.20261118180411. Метаданные AAR требуют compileSdk 37.2. Приложение использует targetSdk 37 и minSdk 26.

## Windows

Из корня репозитория запустите в PowerShell

```powershell
.\scripts\build.ps1
.\scripts\build.ps1 -Flavor webview -Verify
```

Скрипт находит Java в обычной установке Android Studio и SDK в `%LOCALAPPDATA%\Android\Sdk`. Для другой установки задайте `JAVA_HOME` и `ANDROID_HOME`. Первый вызов собирает оба движка. Второй собирает WebView, выполняет JVM-тесты и Android Lint. `-Flavor gecko -Verify` проводит те же проверки для Gecko.

## Linux и macOS

```sh
bash gradlew :app:assembleWebviewDebug :app:assembleGeckoDebug
bash gradlew :app:testWebviewDebugUnitTest :app:testGeckoDebugUnitTest :app:lintWebviewDebug :app:lintGeckoDebug
bash gradlew ktlintCheck detekt --continue
```

В `app/build/outputs/apk/<flavor>/debug/` Gradle создаёт APK для armeabi-v7a, arm64-v8a, x86_64 и universal. Debug-варианты автоматически подписываются стандартным Android debug-ключом: `%USERPROFILE%\.android\debug.keystore`, alias `androiddebugkey` (Gradle создаёт ключ, если файла ещё нет). У них отдельный ID `ru.fhnb.iotkiosk.debug` и отдельные данные; это не production-ключ и они не обновляют `ru.fhnb.iotkiosk`. Не устанавливайте debug APK на NSPanel для проверки или обновления основной панели. Для NSPanel используйте production-ID WebView Release, подписанный ключом установленной панели, и процедуру сверки сертификата и `adb install -r` из [AGENTS.md](../AGENTS.md#как-подписать-обновление-для-установленной-панели). При переключении движка авторизация зависит от профиля выбранного движка.

## Релиз владельца

Для release-вариантов Gradle получает `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` и `KEY_PASSWORD` из окружения процесса сборки. Production-ключ и его резервную копию хранит владелец. Пакет подписанного релиза имеет ID `ru.fhnb.iotkiosk`. Debug-пакет имеет отдельный ID и может быть установлен рядом с ним только на тестовом устройстве.

```sh
bash gradlew :app:assembleRelease -PversionName=0.1.0.42 -PversionCode=10042
```

Локальная и CI-сборки получают стабильные обновления из `fhnb16/IOT-Kiosk`. Настройка `-PupdateRepository=владелец/репозиторий` позволяет явно выбрать собственный источник при отдельной сборке.

GitHub Actions собирает debug-варианты и запускает проверки на push и pull request. Push владельца в `master` после успешных проверок собирает release APK с versionCode `10000 + run_number`. Если настроены все секреты `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` и `KEY_PASSWORD`, APK подписываются, проверяются и публикуются как стабильный релиз `v<base>.<run_number>`; для публикации также нужно разрешение Actions на запись релизов. Если все секреты отсутствуют, APK и карты R8 публикуются как GitHub prerelease `v<base>.<run_number>-unsigned`. Такой unsigned APK нельзя установить или использовать для обновления Android-приложения; prerelease не заменяет стабильный релиз и не попадает в канал автообновлений. Частично настроенный набор секретов завершает job ошибкой. Debug-артефакты Actions предназначены для отдельного тестового устройства, не для обновления NSPanel.

Перед публикацией стабильного релиза `scripts/release_meta.py` вызывает `apksigner verify --print-certs` и `aapt dump badging` для каждого APK. Скрипт проверяет ID, minSdk, версию, флаг отладки, сертификат, три ABI и universal для обоих вариантов, библиотеки Gecko и ограничение 25 МиБ для WebView. В стабильный релиз входят восемь APK, две карты R8, контрольные суммы и `update.json`; unsigned prerelease содержит APK и карты R8 без манифеста обновления.

## Обновления панели с локальной подписью

На ПК с ключом панели соберите исходники нужного тега по инструкции в [AGENTS.md](../AGENTS.md). Укажите versionCode из основного `update.json` этого релиза. Следующий пример для PowerShell требует Python 3.11+ и Android Build Tools 36.0.0. Файл заметок — обычный текст UTF-8. Каталог назначения должен быть пустым.

```powershell
$version = '0.1.0.11'
$code = 10011
$toolsDir = "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0"
$env:JAVA_HOME = "$env:ProgramFiles\Android\Android Studio\jbr"
python scripts/release_meta.py --panel-flavor webview --version $version --code $code `
    --apksigner "$toolsDir\apksigner.bat" --aapt "$toolsDir\aapt.exe" `
    --notes build/local-notes.txt --destination "build/panel-release-assets/v$version"
```

В разделе Releases откройте редактирование того же тега. Прикрепите созданный universal APK, затем `update-<sha256 сертификата>-webview.json` с исходными именами. Сохраните изменения. Обычные установки продолжат получать APK из основного `update.json` CI. Если в более новом релизе отсутствует совместимый APK, панель показывает причину при проверке обновлений.
