# Работа с IOT Kiosk

IOT Kiosk — домашний экран и веб-панель для SONOFF NSPanel Pro 120 и других Android-устройств начиная с API 26. Требования, критерии M0–M7 и уточнения владельца находятся в [SPEC.md](SPEC.md). Уточнения в конце ТЗ относятся к исходным разделам. Фактическое состояние реализации сверяйте с исходниками, артефактами и отчётами в `docs/`.

## Устройство и режим разработки

- Основной вариант для NSPanel Pro 120 — `webview`. У модели 120 экран 750 × 1334. Владелец подтвердил работу Яндекс.Дома со штатным WebView. Проверяйте версию провайдера, прошивку, ABI и доступные датчики на конкретном экземпляре.
- Для отладки используйте физическую панель `192.168.1.189:5555` по ADB. Владелец разрешил проверку на устройстве. После завершения реализации соберите APK, при успехе установите его по ADB и переходите к сценариям на панели. Используйте `-s`, сверяйте ID и подпись при обновлении существующей установки и сохраняйте её пользовательские данные. Эмуляторы для этого проекта не запускайте.
- Все тесты, lint, проверочные сборки и проверку подписей выполняйте в конце задачи, после интеграции изменений. Во время разработки можно читать API, писать тесты и готовить фикстуры. В последнем прогоне фиксируйте команду, вариант сборки и результат. Ошибку исправляйте и повторяйте затронутую проверку.
- Владелец вручную отправляет изменения в Git. Оставляйте рабочее дерево для его просмотра. Публикацию релизов выполняет настроенный workflow после соответствующего push в `master`. Не запускайте push, публикацию или изменение настроек репозитория от имени владельца.
- В исходном задании разрешена параллельная работа агентов. Делите её по владельцам файлов. Изменения общих контрактов, манифеста, зависимостей и финальный запуск Gradle координирует один исполнитель.

## Где менять код

| Область | Точка входа |
|---|---|
| Жизненный цикл, режимы, запуск приложений, интеграция контроллеров | `app/src/main/java/ru/fhnb/iotkiosk/LauncherActivity.kt` |
| Compose-экраны, шторка и настройки | `PanelUi.kt`, `SettingsUi.kt`, общая `PanelTheme` |
| Настройки панели, PIN, восстановление и Device Owner | `PanelState.kt`. Импорт, экспорт и пресеты используют профиль панели |
| Общая политика веб-навигации | `app/src/main/java/ru/fhnb/iotkiosk/web/` |
| Реализации движков | `app/src/webview/` и `app/src/gecko/`. Изменения публичного контракта `PanelBrowser` вносите в оба варианта |
| Редактор страницы, правила и DOM-данные | `app/src/main/assets/kiosk-dom/`, `DomLibrary.kt` |
| Расписание, заставка, погода, ассистент и навигация | `app/src/main/java/ru/fhnb/iotkiosk/features/` |
| LAN-пульт | `LanSession.kt` обслуживает сеть, `LanController.kt` проверяет операции, `remote.html` и `remote.js` находятся в assets |
| Самообновление и выпуск | `Updates.kt`, `UpdateHttp.kt`, `scripts/release_meta.py`, `.github/workflows/android.yml` |

Пути без префикса в таблице относятся к `app/src/main/java/ru/fhnb/iotkiosk/`. Оба движка используют один Android-модуль `:app`. Часть многомодульной архитектуры из SPEC остаётся проектным требованием.

## Правила реализации

- Пишите Android-код на Kotlin. Для настроек и экранов используйте Compose, для областей распознавания жестов — классические View. На небольшом экране оставляйте видимую область страницы и отдельный путь к управлению. Для пользовательских строк предусмотрите русский и английский варианты.
- Используйте графитовую палитру и мятный акцент из общей темы, отступы с шагом 4 dp, области касания от 48 dp. Размеры проверяйте с увеличенным шрифтом, в портрете и ландшафте. Функции жёстко ограниченные возможностями ОС показывайте после проверки этих возможностей.
- Сохраняйте работоспособность без специальных прав. Для привилегированной операции сначала проверьте доступ, сохраните исходное состояние, предусмотрите откат и понятную причину отказа. Наличие пакета менеджера или файла `su` само по себе не подтверждает выдачу прав приложению.
- Оба движка должны одинаково ограничивать доверенные HTTPS-origin. Проверяйте origin и основной фрейм в точке доставки сообщения. При выходе со страницы входа соблюдайте границы профиля браузера. Пароли, PIN, cookie, токены сеанса и значения форм авторизации исключайте из логов, отчётов и экспорта.
- Учитывайте слабое железо. Снимайте listener, callback и sensor registration вместе с владельцем. Декодируйте фотографии под экран. Повторные запросы ограничивайте числом попыток и интервалом. Останавливайте фоновые наблюдатели страницы при её скрытии.
- Описывайте отдельно сведения производителя, наблюдения владельца, результат локального теста и измерения конкретной панели. Если ADB недоступен, сохраните точную ошибку. Не заполняйте матрицы оценочными значениями.

## Финальная сборка

Подготовьте JDK и Android SDK из [docs/BUILD.md](docs/BUILD.md). В Windows скрипт ищет JBR Android Studio и SDK в стандартных каталогах. Из корня проекта в PowerShell

```powershell
.\scripts\build.ps1 -Flavor both -Verify
.\gradlew.bat ktlintCheck detekt --continue
.\scripts\test-browser-dom.ps1
```

Для параллельной отладочной установки берите APK из `app/build/outputs/apk/<flavor>/debug/`. Для обновления основной панели используйте процедуру ниже. Профили авторизации WebView и Gecko раздельные.

Релизные секреты передаются через переменные окружения, перечисленные в [docs/BUILD.md](docs/BUILD.md). Ключ, пароли и локальные файлы подписи храните вне Git. Проверяйте APK обоих движков, ABI и universal, minSdk, ID и сертификат. Укажите назначение ключа, когда отдаёте сборку разработчика или локальный релиз-кандидат.

## Как подписать обновление для установленной панели

На панели установлена WebView Universal `0.1.0.16`, `versionCode=10016`, собранная из `43cb45f` с исправлением углов Яндекс.Дома и запаса по краям при сдвиге экрана. Агент собрал **`:app:assembleWebviewRelease` для `ru.fhnb.iotkiosk`** и подписал сборку локальным ключом разработчика. Для релиза отдельно подготовлен APK из чистого тега `v0.1.0.11` в `build/panel-release-assets/v0.1.0.11`. Android сверяет сертификат приложения при каждом обновлении поверх пользовательских данных.

| Назначение | Хранилище и alias на этой машине | SHA-256 сертификата подписанта |
|---|---|---|
| Основная установка панели, `ru.fhnb.iotkiosk` | `D:\Git\IOTKiosk\build\local-signing\development-only.p12`, PKCS#12, alias `local-verification` | `39942498032401bfe1cf69530cdb71094500e74cd030f2c8681ad8afe841d014` |
| Отдельное приложение `ru.fhnb.iotkiosk.debug` | `%USERPROFILE%\.android\debug.keystore`, alias `androiddebugkey`. Gradle подписывает `:app:assembleWebviewDebug` автоматически | `cf723d7fd45ff2a81eca7a0e4132f2db2aa85e6ed5a3cdb17c97ae9fe7d56780` |
| Опубликованный GitHub APK `v0.1.0.11`, `ru.fhnb.iotkiosk` | Подпись CI | `9fc226bd3d1b6431669f3dca4e639aaf8ffb9376cfeab1883fbc19ff3aae6796` |

**Доступ к локальному ключу.** В каталоге `build\local-signing\` лежат хранилище, `password.dpapi` и скрипт `run.ps1`. Пароль зашифрован Windows DPAPI для учётной записи `fhnb16` на этом ПК. Скрипт расшифровывает его в памяти и передаёт Gradle через `KEYSTORE_PASSWORD` и `KEY_PASSWORD`. Запускайте скрипт дочерним процессом PowerShell, чтобы эти переменные исчезли после сборки. Файлы каталога исключены из Git и могут исчезнуть при очистке корневого `build`. Перед очисткой сохраните их в защищённом месте вне рабочего дерева. На другом ПК потребуется исходное хранилище и пароль, переданный владельцем через защищённый канал. Создание ключа с тем же alias даст другой сертификат.

Если в изолированной среде агента `password.dpapi` существует, но `ConvertTo-SecureString` выдаёт `CryptographicException`, запросите выполнение команды подписи с доступом к Windows-профилю владельца. Такая ошибка воспроизвелась в песочнице на этом ПК. В контексте владельца тот же файл открылся, и `keytool` подтвердил alias и отпечаток из таблицы.

**1. Собрать APK.** В PowerShell из корня проекта укажите код целевой версии явно. Ниже указан код версии `0.1.0.16`. Для новой версии подставьте соответствующий `versionCode` не ниже установленного. Скрипт формирует имя версии как `0.1.0.<Code минус 10000>` и выбирает JBR Android Studio и Android SDK из стандартных каталогов.

```powershell
Set-Location 'D:\Git\IOTKiosk'
$code = 10016
powershell.exe -File .\build\local-signing\run.ps1 -Code $code -Log "build\panel-release-$code.txt"
if ($LASTEXITCODE -ne 0) { throw 'Сборка WebView Release завершилась ошибкой' }
$apk = (Resolve-Path '.\app\build\outputs\apk\webview\release\app-webview-universal-release.apk').Path
```

Для нового checkout, где отсутствует только `run.ps1`, ту же подпись можно воспроизвести следующим блоком. Запустите его в отдельном PowerShell из корня проекта с восстановленными файлами ключа и DPAPI. Значение `$code` выбирается по тому же правилу.

```powershell
$code = 10016
$env:JAVA_HOME = "$env:ProgramFiles\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:KEYSTORE_FILE = (Resolve-Path '.\build\local-signing\development-only.p12').Path
$env:KEY_ALIAS = 'local-verification'
$protected = Get-Content -LiteralPath '.\build\local-signing\password.dpapi' -ErrorAction Stop | ConvertTo-SecureString -ErrorAction Stop
try {
    $env:KEYSTORE_PASSWORD = [Net.NetworkCredential]::new('', $protected).Password
    $env:KEY_PASSWORD = $env:KEYSTORE_PASSWORD
    .\gradlew.bat :app:assembleWebviewRelease "-PversionCode=$code" "-PversionName=0.1.0.$($code - 10000)"
    if ($LASTEXITCODE -ne 0) { throw 'Сборка WebView Release завершилась ошибкой' }
} finally {
    Remove-Item Env:KEYSTORE_PASSWORD, Env:KEY_PASSWORD -ErrorAction SilentlyContinue
    $protected.Dispose()
}
```

**2. Сверить подпись с установленным APK и обновить по ADB.** Этот блок можно выполнить самостоятельно из корня проекта. Он читает публичный сертификат из обоих APK и прекращает установку при расхождении. До установки проверьте ID и версию в строке `package:`.

```powershell
$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = "$env:ProgramFiles\Android\Android Studio\jbr"
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$adb = "$sdk\platform-tools\adb.exe"
$signer = "$sdk\build-tools\36.0.0\apksigner.bat"
$serial = '192.168.1.189:5555'
$package = 'ru.fhnb.iotkiosk'
$apk = (Resolve-Path '.\app\build\outputs\apk\webview\release\app-webview-universal-release.apk').Path
$expected = '39942498032401bfe1cf69530cdb71094500e74cd030f2c8681ad8afe841d014'
function Get-PanelSigner([string]$path) {
    $lines = & $signer verify --print-certs $path
    if ($LASTEXITCODE -ne 0) { throw "Ошибка проверки APK: $path" }
    $digest = $lines | Select-String '^Signer #1 certificate SHA-256 digest: ([0-9a-fA-F]{64})$'
    if (!$digest) { throw "Сертификат APK не найден: $path" }
    $digest.Matches[0].Groups[1].Value
}
& "$sdk\build-tools\36.0.0\aapt.exe" dump badging $apk | Select-String '^package:'
& $adb connect $serial
$paths = & $adb -s $serial shell pm path $package
$base = $paths | Where-Object { $_.TrimEnd() -match '^package:.*/base\.apk$' } | Select-Object -First 1
if (!$base) { throw 'Не удалось прочитать путь установленного APK' }
$installed = Join-Path $env:TEMP ("iotkiosk-" + [guid]::NewGuid() + ".apk")
try {
    & $adb -s $serial pull ($base.Trim().Substring(8)) $installed
    if ($LASTEXITCODE -ne 0) { throw 'Не удалось считать установленный APK' }
    if ((Get-PanelSigner $installed) -ne $expected -or (Get-PanelSigner $apk) -ne $expected) {
        throw 'Сертификаты не совпали с ключом панели. Сохраните текущую установку.'
    }
} finally {
    Remove-Item -LiteralPath $installed -ErrorAction SilentlyContinue
}
& $adb -s $serial install -r $apk
if ($LASTEXITCODE -ne 0) { throw 'Android отклонил обновление. Сохраните данные приложения.' }
& $adb -s $serial shell am start -W -n "$package/.LauncherActivity"
& $adb -s $serial shell dumpsys package $package | Select-String 'versionCode=|versionName='
```

**3. Подготовить обновление через кнопку приложения.** Для каждой новой версии панели соберите WebView Release из исходников соответствующего тега тем же ключом и тем же versionCode. Упакуйте APK по инструкции в [docs/BUILD.md](docs/BUILD.md#обновления-панели-с-локальной-подписью). Владелец прикрепляет к этому релизу два файла — APK и его JSON. Клиент выбирает их по сертификату установленного пакета и движку. Первую сборку с таким выбором установите через `adb install -r` по шагу 2. Для последующих обновлений через приложение требуется строго больший versionCode.

## Аппаратная приёмка

Когда владелец вернётся к ADB-проверке, начните с `scripts/probe.ps1`. Зафиксируйте состояние соединения, версию ОС, экран, WebView и доступные возможности. Затем проверьте установку, HOME, управление жестами, вход в Яндекс.Дом, поворот, восстановление сети и работу после перезапуска. Длительные измерения PSS, CPU и экрана проводите на панели согласно разделам 21–23 SPEC.
