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

В `app/build/outputs/apk/<flavor>/debug/` Gradle создаёт APK для armeabi-v7a, arm64-v8a, x86_64 и universal. У обоих debug-вариантов ID `ru.fhnb.iotkiosk.debug`. Для запуска WebView на указанной в задании панели используйте свой авторизованный ADB

```sh
adb connect 192.168.1.189:5555
adb -s 192.168.1.189:5555 install -r app/build/outputs/apk/webview/debug/app-webview-universal-debug.apk
adb -s 192.168.1.189:5555 shell am start -n ru.fhnb.iotkiosk.debug/ru.fhnb.iotkiosk.LauncherActivity
```

При переключении движка Android сохраняет данные приложения, если APK имеют одну подпись и совместимый versionCode. Авторизация в браузере зависит от профиля выбранного движка.

## Релиз владельца

Для release-вариантов Gradle получает `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` и `KEY_PASSWORD` из окружения процесса сборки. Production-ключ и его резервную копию хранит владелец. Пакет подписанного релиза имеет ID `ru.fhnb.iotkiosk`. Debug устанавливается рядом с ним.

```sh
bash gradlew :app:assembleRelease -PversionName=0.1.0.42 -PversionCode=10042 -PupdateRepository=fhnb16/IOTKiosk
```

Локальный исходный адрес проверки обновлений соответствует ТЗ, `fhnb16/IOTKiosk`. Workflow передаёт имя репозитория, где выполняется сборка, через `-PupdateRepository`. Это учитывает дефис в имени текущего origin, `fhnb16/IOT-Kiosk`.

GitHub Actions собирает debug-варианты и запускает проверки на push и pull request. Push владельца в `master` после успешных проверок собирает стабильный релиз и публикует его с тегом `v<base>.<run_number>`. Значение versionCode равно `10000 + run_number`. Для публикации нужны секреты репозитория `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` и разрешение Actions на запись релизов. При отсутствии ключа публикация завершается ошибкой. Для физической проверки debug-артефакты скачиваются из соответствующего запуска Actions.

Перед публикацией `scripts/release_meta.py` вызывает `apksigner verify --print-certs` и `aapt dump badging` для каждого APK. Скрипт проверяет ID, minSdk, версию, флаг отладки, сертификат, три ABI и universal для обоих вариантов, библиотеки Gecko и ограничение 25 МиБ для WebView. В релиз входят восемь APK, две карты R8, контрольные суммы и `update.json`.
