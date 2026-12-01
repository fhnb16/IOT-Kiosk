# IOT Kiosk — Техническое задание (SPEC.md)

**Продукт:** IOT Kiosk
**applicationId:** `ru.fhnb.iotkiosk`
**Сайт/зеркало обновлений:** `iotkiosk.fhnb.ru` (опционально), основной канал — GitHub Releases
**Версия документа:** 2.0 (объединяет исходное ТЗ + все дополнения)
**Основное целевое устройство:** SONOFF NSPanel Pro 120 (настенная панель), плюс Android-планшеты/телефоны
**Язык реализации:** Kotlin (100%), JS/TS только для инжектируемого бандла внутри страницы

---

## 0. Мета-правила для агента

1. **Не выдумывать привилегированные команды и API.** Всё проверять: `cmd -l`, `cmd <service> help`, `settings list global|secure|system`, `getprop`, `dumpsys`. Результат — в `docs/PRIVILEGE_MATRIX.md` и `docs/DEVICE_MATRIX.md` с указанием версии Android, OEM, прошивки.
2. Каждая привилегированная операция обязана иметь: (а) probe доступности, (б) fallback без привилегий, (в) сохранённое исходное состояние и rollback, (г) внятный текст в UI «почему недоступно и что сделать».
3. **Запрещено:** убивать/отключать `com.android.systemui`; требовать root «по умолчанию»; делать полноэкранный тач-перехватывающий оверлей; хранить PIN/куки в открытом виде; инжектить JS на origin вне allowlist; бесконечные polling-циклы и записи на диск каждый кадр.
4. **Никаких «TODO» в критическом пути** (киоск, жесты, автозапуск, восстановление после краша, self-update). Деградация с явным логом лучше тихого отказа.
5. Работа чекпоинтами M0…M7 (§22). После каждого — собираемые подписанные APK **обоих** flavor + отчёт «что реально проверено на устройстве».
6. Все фичи — за фичефлагами. Приложение обязано быть полезным на **Tier 0 без единой привилегии**.
7. **Приоритет — слабое железо:** мало RAM, старый CPU, старый WebView. Любая новая фича проходит проверку по бюджетам §21, иначе — выключена по умолчанию на low-RAM.
8. Все спорные утверждения о железе/прошивке/командах помечены ❓**VERIFY** и подлежат проверке в M0, а не принятию на веру.

---

## 1. Продукт и режимы

Одно APK, четыре роли:
- **Launcher** (`CATEGORY_HOME`, рабочий стол по умолчанию);
- **Web-kiosk** — постоянно открытая панель умного дома (дефолт `https://yandex.ru/iot`);
- **Системный слой навигации** — свои жесты вместо системных 3 кнопок + плавающая «капля»;
- **Инструментальный слой** — скрытие элементов страницы, извлечение данных из DOM, ассистент-оверлей, split-режим, скринсейвер.

| Режим | Поведение |
|---|---|
| `KIOSK` | Только веб-панель (+опц. split), выход по PIN/секретному жесту, lock task при Device Owner, приложения недоступны |
| `PANEL` (дефолт) | Киоск как «дом», правая шторка (приложения/настройки/управление), back/home/recents работают |
| `LAUNCHER` | Обычный домашний экран: сетка приложений, веб-панель как тайл/таб |
| `SPLIT` | Киоск X% + стороннее приложение/активити Y% (§13) |
| `SAFEMODE` | Аварийный: простой UI настроек, все оверлеи/правила/привилегии отключены (§16) |

---

## 2. Целевое устройство и обязательный probe (M0)

### 2.1 Что известно и что надо проверить

| Параметр | Ожидание | Статус |
|---|---|---|
| NSPanel Pro (86, предшественник) | Android 8.1 AOSP, 3.95″ 480×480, quad Cortex-A35, ~2 ГБ RAM / 8 ГБ eMMC, без GMS | ❓VERIFY |
| **NSPanel Pro 120** | Android 8.1 или новее; квадратный экран 480×480 / 720×720; корпус под US-бокс 120 | ❓VERIFY **обязательно** |
| Root «из коробки» | Community-проекты (blakadder, AlexxIT и др.) описывают ADB/root для NSPanel Pro. Наличие `su`/Magisk на конкретной ревизии и прошивке — **не гарантировано** | ❓VERIFY скриптом §2.2 |
| ADB по сети | Часто доступен/включается в скрытом меню | ❓VERIFY |
| Датчик освещения | Может отсутствовать; от него зависит wake-by-light (§14) | ❓VERIFY `dumpsys sensorservice` |
| Физическая кнопка питания | Может отсутствовать (только reset). От неё зависит триггер ассистента (§12) | ❓VERIFY `getevent -pl` |
|Speaker / mic | Есть (домофон/интерком) → громкость управляема | ❓VERIFY `dumpsys audio` |
| Управление подсветкой | Может быть через `Settings.System` **или** sysfs/сервис Sonoff | ❓VERIFY `/sys/class/backlight`, `/sys/class/leds` |
| Штатный лаунчер Sonoff | Свой launcher/сервис, может «отвоевывать» HOME и перезапускаться | ❓VERIFY `pm list packages`, `dumpsys activity` |
| WebView | AOSP WebView может быть очень старым → Яндекс может не открыться | ❓VERIFY версия + реальный вход |
| Freeform/split | На 8.1 обычно нет `FEATURE_FREEFORM_WINDOW_MANAGEMENT` | ❓VERIFY (§13) |

### 2.2 Probe-скрипт (агент обязан выполнить и приложить вывод в `docs/DEVICE_MATRIX.md`)

```bash
adb connect <panel-ip>:5555        # или USB
adb shell getprop ro.build.version.release; adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.model; adb shell getprop ro.product.device; adb shell getprop ro.product.manufacturer
adb shell getprop ro.build.display.id; adb shell getprop ro.build.type
adb shell getprop ro.debuggable; adb shell getprop ro.secure; adb shell getprop ro.boot.verifiedbootstate
adb shell getprop ro.config.low_ram; adb shell head -3 /proc/meminfo; adb shell cat /proc/cpuinfo | tail -20
adb shell wm size; adb shell wm density
# root / менеджеры
adb shell which su; adb shell ls -l /system/xbin/su /system/bin/su /sbin/su /debug_ramdisk/su 2>/dev/null
adb shell pm list packages | grep -Ei 'magisk|supersu|superuser|kingroot|kernelsu|apatch|shizuku|sui|dhizuku|lsposed|xposed'
adb shell ls /data/adb 2>/dev/null; adb shell ls /data/adb/modules 2>/dev/null
# сенсоры / кнопки / подсветка / звук
adb shell dumpsys sensorservice | head -80
adb shell getevent -pl
adb shell ls /sys/class/backlight /sys/class/leds
adb shell dumpsys audio | grep -iA3 'stream'
# навигация / окна / привилегии
adb shell settings get global policy_control; adb shell settings get global enable_freeform_support
adb shell settings get secure power_button_long_press; adb shell settings get secure assistant
adb shell cmd -l; adb shell cmd package help | head -40; adb shell cmd statusbar help
# WebView
adb shell dumpsys package com.android.webview | grep versionName
adb shell dumpsys package com.google.android.webview | grep versionName
adb shell dumpsys webviewupdate
# лаунчеры / штатный софт
adb shell pm list packages -e | grep -Ei 'sonoff|coolkit|launcher|home'
adb shell dumpsys activity activities | grep -E 'mResumedActivity|mFocusedApp'
```

**Артефакт M0:** `capabilities.json` (Tier, доступные команды, стратегия скрытия навбара, версия WebView, наличие датчиков/кнопок, freeform, объём RAM) + решение, какой flavor является **основным для панели**.

---

## 3. Жёсткие ограничения

- `minSdk 26` (Android 8.0), `targetSdk`/`compileSdk` — актуальные стабильные. Понижение target — только документируемый эксперимент.
- Kotlin, Coroutines/Flow (structured concurrency, **никакого `GlobalScope`**), Hilt, Room + DataStore, WorkManager, Coil (или ручной BitmapFactory-декодер для low-RAM).
- UI настроек/лаунчера/шторки — Jetpack Compose. **Оверлеи, полоска, капля, жесты — только классические View** (ноль аллокаций в touch-пути).
- **Два flavor, собираются параллельно в одном релизе:**
  - `webview` — System WebView + `androidx.webkit` (лёгкий, дефолт для сильных устройств);
  - `gecko` — GeckoView (актуальный движок на старом Android; +40–60 МБ, +RAM).
  applicationId одинаковый → flavor’ы заменяют друг друга обычным обновлением, данные сохраняются. Self-update обязан выбирать ассет **своего** flavor (§17).
- ABI: `arm64-v8a`, `armeabi-v7a`, `x86_64` + `universal`. Базовый `webview` APK ≤ 25 МБ.
- Дистрибуция: sideload + GitHub Releases. Никаких обязательных облаков, аккаунтов, телеметрии, MQTT/HA (**исключено по требованию**).
- Локализация: RU + EN, светлая/тёмная темы (§19).
- Полностью офлайн-конфигурируемо; сеть нужна только самому веб-приложению, погоде (opt-in) и проверке обновлений.

---

## 4. Архитектура (Gradle-модули)

```
:app                  — сборка, DI, режимы, навигация, flavor-агностик
:core:web             — абстракция WebEngine + реализации WebView/GeckoView, сессия, watchdog, bridge
:core:rules           — правила скрытия + DOM-биндинги, Room, генератор селекторов, экспорт/импорт
:core:picker          — TS-бандл (esbuild → assets), протокол моста, подсветка, DOM-дерево
:gestures             — GestureEngine + два бэкенда (Accessibility / Shizuku), окна-оверлеи, капля
:privilege            — PrivilegeBridge + адаптеры всех способов получения прав (§5)
:launcher             — app drawer, избранное, обои, ярлыки, пресеты
:drawer               — правая шторка: слайдеры, кнопки, быстрые URL, действия
:assist               — ассистент/модалка/лонгпресс-роутер (§12)
:split                — split-хост и стратегии размещения сторонних активити (§13)
:power                — расписание экрана, wake-источники, anti burn-in (§14)
:screensaver          — движок скринсейвера, редактор раскладки, слайд-шоу, погода, DOM-тайлы (§15)
:remote               — LAN HTTP/WS + WebUI (§20)
:updater              — GitHub Releases клиент, верификация, установка (§17)
:theme                — темы, палитры, i18n, шрифты, скругления (§19)
:diag                 — probe, логи, отчёты, soak-метрики, LeakCanary(debug)
```

Ключевые абстракции:

```kotlin
interface PrivilegeBridge {
    val tier: Tier
    val source: PrivilegeSource                 // см. §5
    fun capabilities(): Set<Capability>
    suspend fun exec(cmd: String): ShellResult
    suspend fun rollbackAll()
}

interface WebEngine {                            // WebView | GeckoView
    suspend fun load(url: String)
    fun evaluateJs(script: String): String?
    fun addDocumentStartScript(js: String, origins: Set<String>)
    fun setBridge(listener: (msg: String, origin: String) -> Unit)
    fun capturePreview(maxPx: Int): Bitmap?
    fun release()                                // обязательный полный teardown
}

interface GestureBackend {                       // Accessibility | Shizuku
    fun isAvailable(): Boolean
    fun back(); fun home(); fun recents(); fun notifications(); fun quickSettings(); fun powerDialog()
    fun foregroundPackage(): StateFlow<String?>
}
```

---

## 5. FR-PRIV: все способы получения прав

Реализовать **все** адаптеры, автоопределение и ранжирование. Пользователь видит экран «Права»: что найдено, что доступно, что даст каждый способ, кнопка «Проверить заново», «Откатить всё».

| Source | Как получить | Что открывает | Примечания |
|---|---|---|---|
| `NONE` (T0) | — | лаунчер, immersive в своём окне, оверлеи по SAW, back/home/recents/notifications/**power dialog** через Accessibility | всё базовое работает |
| `SHIZUKU_ADB` | Shizuku, запущенный через ADB | `settings`, `cmd overlay`, `cmd package set-home-activity`, `appops`, `wm size/density`, `svc wifi`, `am force-stop`, `input`, `pm install -r` | умирает после ребута без root |
| `SHIZUKU_ROOT` | Shizuku через root | то же + переживает ребут | |
| `SUI` | Magisk-модуль **Sui** (Shizuku API поверх root) | то же, что SHIZUKU_ROOT, **без ADB и без приложения Shizuku** | предпочтительно при наличии Magisk/KernelSU |
| `DHIZUKU` | приложение **Dhizuku** (шеринг Device Owner) | DO-возможности без собственного `dpm set-device-owner` | ❓VERIFY API/совместимость |
| `ADB_GRANT` | одноразово с ПК: `pm grant … WRITE_SECURE_SETTINGS` (+`DUMP`, `PACKAGE_USAGE_STATS`), `appops set … SYSTEM_ALERT_WINDOW allow`, `WRITE_SETTINGS allow` | запись settings/оверлеи **без живого Shizuku**, переживает ребут | «лёгкий» путь для панели |
| `SELF_ADB` | встроенный ADB-клиент (`dadb`/libadb-android) → `localhost:5555` (legacy) или wireless pairing (API 30+) | self-bootstrap: поднять Shizuku/выдать гранты **без ПК** | ❓VERIFY наличие «ADB по сети» на 8.1/OEM; после bootstrap порт закрыть, токен не хранить открыто |
| `DEVICE_OWNER` (T2) | `dpm set-device-owner --user 0 ru.fhnb.iotkiosk/.AdminReceiver` (можно через Shizuku/Dhizuku) | настоящий киоск: `setLockTaskPackages/Features`, `setStatusBarDisabled`, `setKeyguardDisabled`, `addPersistentPreferredActivity(HOME)`, `setPermissionGrantState`, user restrictions, **тихая установка APK** | требует удаления аккаунтов; снятие — кнопкой в приложении |
| `ROOT_MAGISK` | `su -c` (Magisk), `/data/adb/magisk`, `magisk -v`, `resetprop` | всё: гарантированное удаление навбара, backlight sysfs, `pm install`, `reboot -p`, `getevent`-watcher | учитывать DenyList/Zygisk: приложение должно корректно детектить «root есть, но нам отказано» |
| `ROOT_KERNELSU` | KernelSU (`ksud`, su-совместимый) | то же | профиль грантов в KSU manager |
| `ROOT_APATCH` | APatch (su-совместимый) | то же | |
| `ROOT_SUPERSU` | SuperSU (`eu.chainfire.supersu`), `su --context` | то же, legacy-синтаксис | актуально для Android 8 |
| `ROOT_PHH` | phh SuperUser / AOSP su (`su 0`) | то же | часто на кастомных AOSP-сборках |
| `ROOT_LEGACY` | KingRoot / KingoRoot / iRoot / `/system/xbin/su` | то же, парсить варианты вывода | ❓VERIFY, только как best-effort |
| `ADB_ROOT` | инженерная сборка `ro.debuggable=1`, `adb root` | shell = root | часто на дев-панелях |
| `SYSTEM_APP` | Magisk-модуль кладёт APK в `/system/priv-app` + `privapp-permissions` allowlist | signature\|privileged права (`INSTALL_PACKAGES`, `MANAGE_ACTIVITY_TASKS`, `DEVICE_POWER`) → тихие обновления, true split/embedding | отдельный артефакт-модуль в релизе |
| `LSPOSED` | Xposed/LSPosed-модуль | хук SystemUI: своя gesture-панель внутри SystemUI, гарантированное удаление навбара, перехват long-press power | отдельный APK-аддон в релизе |

Требования:
- PRIV-1: автоопределение порядка: `DEVICE_OWNER/DHIZUKU → SUI/SHIZUKU_ROOT → ROOT_* → SHIZUKU_ADB → ADB_GRANT → SELF_ADB(мастер) → NONE`. Пользователь может зафиксировать источник вручную.
- PRIV-2: единый `exec` с таймаутом (5 с), очередью (не более 2 параллельно), кэшем результатов probe (TTL 60 с) — **без опроса в цикле**.
- PRIV-3: все изменения settings/overlay/appops сохраняются в Room («журнал изменений системы») + `rollbackAll()` одной кнопкой + автооткат по таймеру (N-4, §9).
- PRIV-4: мастер первичной настройки: пошаговые инструкции, копирование команд, QR со ссылкой на документацию, кнопка «Проверить результат».
- PRIV-5: root-специфика: не считать наличие `su` достаточным — проверять реальным `su -c id`; при отказе (DenyList) показать инструкцию, не падать.

---

## 6. FR-W: веб-киоск

| ID | Требование |
|---|---|
| W-1 | Стартовый URL настраивается, дефолт `https://yandex.ru/iot`. ❓VERIFY фактический редирект (`yandex.ru/quasar`, `iot.yandex.ru`), зафиксировать канонический URL |
| W-2 | Allowlist origin: `*.yandex.ru`, `*.yandex.net`, `*.ya.ru`, `passport.yandex.ru`, `yastatic.net` + пользовательские. Вне allowlist — во внешний браузер/Custom Tab |
| W-3 | Персистентная сессия: cookies flush на pause + таймер ≥30 с (не чаще); после ребута сессия жива. Детект страницы логина → уведомление (§21 X-3) |
| W-4 | UA-пресеты: Android Chrome / Desktop Chrome / кастом. Версия движка — в диагностике. Если Яндекс не работает на старом WebView → предложение переключиться на `gecko` flavor |
| W-5 | `mediaPlaybackRequiresUserGesture=false`, DOM storage, MSE/HLS, WebRTC (камеры/домофоны), `onPermissionRequest` только для allowlist, fullscreen-видео |
| W-6 | **Watchdog:** `onRenderProcessGone` → пересоздать движок, восстановить URL/scroll ≤3 с; ошибки/HTTP≥500/таймаут → backoff 1→2→5→15→60 с (**с потолком**, без бесконечных ретраев), офлайн-заглушка с часами и кнопкой «Обновить» |
| W-7 | Сеть — только по callback `ConnectivityManager` + опциональный редкий HEAD (≥60 с, только когда страница в ошибке). Опционально `svc wifi disable/enable` (T1) |
| W-8 | Back = `goBack()` при наличии истории, иначе системный back. Табы (несколько URL) с горизонтальным свайпом, per-tab правила |
| W-9 | Масштаб UI: `textZoom`, CSS `zoom`, опционально `wm size/density` (T1) — критично для 480×480 |
| W-10 | Keep-screen-on в активном режиме, яркость по расписанию/датчику, ночная тема (CSS-инъекция при отсутствии API) |
| W-11 | Авто-сценарии: ждать селектор → клик/скролл (открыть нужную комнату), авто-закрытие модалок, keep-alive против таймаута сессии |
| W-12 | **Единый WebEngine-интерфейс**: весь код приложения flavor-агностик; различия WebView/Gecko — только внутри `:core:web` |
| W-13 | Приоритет памяти: **ровно один живой WebEngine** (кроме SPLIT с двумя URL — тогда лимит и явное предупреждение). В фоне >N минут — пауза таймеров/JS, при нехватке RAM — release с сохранением состояния |

**Приёмка W:** после `adb reboot` панель сама приходит в рабочее состояние с живой сессией ≤45 с; убийство renderer восстанавливается ≤3 с без потери URL; на NSPanel Pro 120 страница Яндекс.Дом реально отображается и управляется (зафиксировать flavor).

---

## 7. FR-L: лаунчер

- L-1: `MAIN` + `CATEGORY_HOME` + `CATEGORY_DEFAULT`; `launchMode="singleTask"`, `stateNotNeeded="true"`.
- L-2: Установка «домом по умолчанию»: системный диалог → `RoleManager.ROLE_HOME` (29+) → `cmd package set-home-activity` (T1) → `addPersistentPreferredActivity` (T2). ❓VERIFY имя команды на 8/10/13.
- L-3: App drawer: `LauncherApps` + `<queries>` на `CATEGORY_LAUNCHER` (без `QUERY_ALL_PACKAGES`), поиск, папки, скрытие, сортировка по частоте, adaptive icons, long-press → инфо/скрыть/закрепить/добавить в split.
- L-4: Домашний экран: часы, погода (opt-in), избранные приложения и веб-ярлыки, DOM-тайлы (§15), обои/слайд-шоу, портрет/ландшафт.
- L-5: Обработка `HOME` из любого приложения → возврат в киоск (в `KIOSK` — сразу панель).
- L-6: **Штатный лаунчер Sonoff:** детект «нас вытеснили» (foreground сменился на штатный launcher без действия пользователя) → вернуть себя; опционально `pm disable-user --user 0 <pkg>` (T1) **с обязательным rollback и предупреждением**. ❓VERIFY пакеты и последствия для работы панели.
- L-7 (опц.): системные виджеты через `AppWidgetHost` + `cmd appwidget grantbind` ❓VERIFY.

---

## 8. FR-G: жестовая навигация (два бэкенда) + капля

### 8.1 Жесты (дефолты, всё настраивается)

| Жест | Действие |
|---|---|
| Свайп от **левого** края | Назад (в киоске — web-history back) |
| Свайп от **правого** края | **Правая шторка** (§11) |
| **Быстрый** свайп снизу вверх | Home / возврат в киоск |
| **Медленный** свайп снизу вверх или вверх-с-паузой (hold ≥300 мс) | Системная многозадачность (Recents) |
| Горизонтальный свайп по полоске | Быстрое переключение последних приложений |
| **Свайп сверху вниз** | **Шторка уведомлений**; два пальца / свайп сверху по полоске — Quick Settings |
| Свайп сверху вниз **при открытой ассистент-модалке** | **Закрыть модалку** (приоритет над уведомлениями, §12) |
| Двойной тап по полоске | Выключить экран (§14) |
| Long-press полоски | Меню жестов / **ассистент** (§12) / выход из киоска по PIN |
| Тап по **капле** | Правая шторка (без свайпа) |
| Long-press капли | Ассистент (настраиваемо) |

### 8.2 Бэкенды (реализовать оба, выбираются автоматически + вручную)

**`ACCESSIBILITY` (дефолт):**
- `AccessibilityService`, окна `TYPE_ACCESSIBILITY_OVERLAY` (не требует SAW), `performGlobalAction`: `BACK`, `HOME`, `RECENTS`, `NOTIFICATIONS`, `QUICK_SETTINGS`, **`POWER_DIALOG`**.
- Определение foreground через `TYPE_WINDOW_STATE_CHANGED` → per-app профили (отключить правый край для приложений со своей шторкой, «двойной свайп для back», исключения).
- Геометрия клавиатуры через `getWindows()` (`TYPE_INPUT_METHOD`) → поднять/скрыть полоску.
- Опционально `canRequestFilterKeyEvents` для hotkeys ❓VERIFY доступность POWER.

**`SHIZUKU` (без служб доступности):**
- Оверлеи `TYPE_APPLICATION_OVERLAY`, SAW выдан через `appops set … SYSTEM_ALERT_WINDOW allow` (T1) или пользователем.
- Действия инъекцией: `input keyevent 4` (back), `3` (home), `187` (recents), `cmd statusbar expand-notifications` / `expand-settings`, `input keyevent --longpress 26` (power menu) ❓VERIFY на 8.1.
- Foreground: `dumpsys activity activities` по событию окна оверлея (**не polling**, кэш 1–2 с) или `UsageStats` при выданном appops.
- Root-режим (опция): watcher `getevent` для аппаратных кнопок (long-press POWER → ассистент) с фильтром и минимальным CPU.

- G-1: **Полоска (pill):** 3–4 dp высота, 100–140 dp ширина, скругление, отступ снизу ~6 dp, авто-контраст, авто-скрытие в fullscreen-видео и в приложениях из списка.
- G-2: **Плавающая «капля» (по требованию):** полупрозрачная, **без иконки**, форма капли/круга, размер 24–56 dp, opacity 0.15–0.6, перетаскиваемая с прилипанием к краю, сохранение позиции, авто-затухание до 0.08 в покое, авто-скрытие в fullscreen, **anti burn-in дрейф** позиции. Может полностью заменять правый свайп.
- G-3: Оверлеи — **узкие полосы**, не полноэкранные: низ 24–32 dp, боковые края 16–24 dp (чувствительность настраивается). Вне зон тачи проходят в приложение (`FLAG_NOT_TOUCH_MODAL`, `FLAG_NOT_FOCUSABLE`, точный `touchableRegion`).
- G-4: ⚠️ Android 12+: сквозные тачи через оверлей с суммарной opacity >0.8 блокируются → декоративные элементы либо часть тач-потребляющей полосы, либо `alpha ≤ 0.8` + `FLAG_NOT_TOUCHABLE`. ❓VERIFY на 12/14/16.
- G-5: Распознавание: `VelocityTracker`, пороги в dp и px/s, отсев диагоналей, palm-rejection, различение quick/slow по времени до порога + удержанию. Все пороги в настройках с live-превью и тестовой зоной.
- G-6: Поворот, split-screen, клавиатура, мультиокно → пересчёт геометрии, ноль «мёртвых зон».
- G-7: Латентность «палец оторвался → действие» ≤80 мс, 60 fps, **ноль аллокаций в `onTouchEvent`**.
- G-8: Если системная навигация видна и активна (T0) — режим сосуществования: наша полоска над навбаром, системные кнопки не блокируются, в UI честно показано ограничение.
- G-9: Конфликт-резолвер приоритетов: модалка ассистента > системная клавиатура > наши края > системные жесты.

**Приёмка G:** 200 свайпов (adb `input swipe` + ручные) → ≥98% корректной классификации; 0 ложных срабатываний при скролле у края; 0 блокировок тачей вне зон; работает и с a11y, и с Shizuku-бэкендом (проверить оба, отключив второй).

---

## 9. FR-N: скрытие системной навигации

Набор стратегий + probe + деградация (одной универсальной команды нет).

| # | Стратегия | Требования | Эффект |
|---|---|---|---|
| N-S1 | Immersive sticky в своём окне | T0 | навбар скрыт внутри нашего приложения |
| N-S2 | `settings put global policy_control immersive.navigation=*` | T1 | глобально; ✅8–11, ⚠️12+ часто игнор ❓VERIFY |
| N-S3 | Принудительно 3-кнопочный режим: `cmd overlay enable com.android.internal.systemui.navbar.threebutton` + disable gestural | T1, 29+ | снимает конфликт с системной gesture-зоной низа |
| N-S4 | Lock task + `setLockTaskFeatures(NONE)` + `setStatusBarDisabled` | T2 | кнопки обесценены, статус-бар не выезжает |
| N-S5 | Маскировка навбара непрозрачным оверлеем + перехват тачей | T0/T1 | кнопки не видны/не работают, место не освобождается ❓VERIFY слой выше навбара |
| N-S6 | OEM-переключатели (в т.ч.可能的 Sonoff-сервис панели) | T1 | ❓VERIFY, таблица по брендам |
| N-S7 | Root: `resetprop qemu.hw.mainkeys 1` / LSPosed-хук SystemUI / `/system` build.prop | T3 | гарантированно, часто нужен ребут |

- N-1: экран «Навигация»: текущая стратегия, результат probe, «Применить», **«Тест 10 секунд» с автооткатом**, «Вернуть как было».
- N-2: все изменения — с сохранением исходных значений и полным rollback.
- N-3: при недоступности — не падать, работать в N-S1(+N-S5) + баннер «нужен ADB/Shizuku/DO».
- N-4: **Safe-mode по тачам:** если после применения 30 с нет валидных输入 событий — автоматический откат.

---

## 10. FR-D: скрытие элементов страницы + извлечение данных из DOM

### 10.1 Модель правила скрытия

```json
{
  "schema": 1,
  "id": "uuid",
  "scope": { "urlPattern": "https://yandex.ru/quasar*", "match": "glob" },
  "selector": "#root > div.layout > header.promo",
  "selectorAlternatives": ["[data-testid=\"promo-banner\"]", "header.promo"],
  "action": "hide",            // hide | remove | collapse | dim | blur | noClick
  "mode": "css",               // css | jsText | jsPredicate
  "text": null,
  "includeChildren": true,
  "enabled": true,
  "stats": { "lastMatchCount": 1, "lastSeen": 1730000000, "stale": false }
}
```

- D-1: применение — один инжектируемый `<style>` (`display:none !important`), не поэлементный обход. Для `remove/jsText` — `MutationObserver` + rAF-дебаунс.
- D-2: инъекция **до первого рендера**: `WebViewCompat.addDocumentStartJavaScript` (feature `DOCUMENT_START_SCRIPT`); fallback `onPageStarted` / `shouldInterceptRequest`-rewrite; для Gecko — `WebExtension` content script. ❓VERIFY на старом WebView.
- D-3: SPA: хуки `pushState/replaceState/popstate/hashchange` → переприменение; `matchCount==0` → флаг `stale` в UI.
- D-4: мост — `WebViewCompat.addWebMessageListener` (проверенный `sourceOrigin`), fallback `@JavascriptInterface` + одноразовый токен. Никогда не открывать мост вне allowlist.

### 10.2 Интерактивный picker

- D-5: режим «Выбрать элемент»: перехват `pointerdown/click` в capture-фазе с `preventDefault`, подсветка элемента под пальцем (fixed outline + label тег/классы/размер).
- D-6: bottom-sheet: превью (текст/размер), **хлебные крошки предков** (тап → выбрать родителя), кнопки `↑ родитель`, `↓ потомки`, `Скрыть`, `Скрыть с потомками`, `Предпросмотр`, `Отмена`, `Другие селекторы`.
- D-7: генератор селекторов со скорингом: `id` → стабильные `data-*`/`aria-label`/`role` → стабильные классы → структурный путь от ближайшего якоря. Отбраковка сгенерированных классов (`css-xxxx`, `sc-xxxx`, хэши) — настраиваемые regex. Для каждого кандидата — число совпадений и подсветка всех.
- D-8: **DOM-дерево**: нативный RecyclerView, ленивая подгрузка детей, лимит глубины/узлов, поиск по тексту/селектору, счётчик совпадений, computed `display/position/size`, тап → подсветка + «скрыть ветку».
- D-9: выделение рамкой области, правило «по тексту», «скрыть все похожие», ручной редактор селектора/CSS с валидацией.
- D-10: безопасность: запрет скрывать `html/body/#root`; если видимая площадь <20% → автооткат + тост; undo-стек ≥20; «показать скрытое» пунктиром; «паника: отключить все правила».
- D-11: хранение per-host/path в Room, экспорт/импорт JSON, пресеты (в т.ч. «Yandex IoT clean» — ❓VERIFY реальные селекторы на живом сайте).
- D-12: кастомные user-CSS/JS (продвинутое, с предупреждением): крупные тач-таргеты, скрытие скроллбаров, force-dark, фиксированная сетка комнат.

### 10.3 FR-DB: DOM-биндинги (данные для скринсейвера/тайлов)

- DB-1: режим «Привязать данные»: пользователь выбирает **контейнер**, приложение эвристически находит повторяющиеся дочерние карточки и предлагает пары `label`/`value` (например, «Кухня» + «23.5°»). Пользователь подтверждает/правит выбор дочерних элементов.
- DB-2: модель биндинга:

```json
{
  "id": "uuid",
  "name": "Температуры комнат",
  "urlPattern": "https://yandex.ru/quasar*",
  "container": "div.rooms-list",
  "item": ":scope > div.room-card",
  "label": ".room-card__title",
  "value": ".room-card__temp",
  "unitRegex": "(-?\\d+[.,]?\\d*)",
  "refreshSec": 60,
  "maxItems": 12,
  "tapAction": { "type": "clickSelector", "selector": ".room-card__title" },
  "lastValues": [{ "label": "Кухня", "value": "23.5", "unit": "°C", "ts": 1730000000 }]
}
```

- DB-3: обновление **только когда страница видима**, интервал ≥10 с (дефолт 60), batching, запись в Room не чаще 1/мин и только при изменении значений. Кэш последних значений — для скринсейвера при офлайне (с меткой «устарело N мин»).
- DB-4: потребление: тайлы скринсейвера (§15), тайлы домашнего экрана, секция в правой шторке. Тап по тайлу → переход/клик по элементу в киоске (DB-2 `tapAction`).
- DB-5: 3 неудачных обновления подряд → `stale`, уведомление в шторку, без спама ретраями.

**Приёмка D/DB:** произвольный блок скрывается ≤3 тапа и выживает перезагрузку/SPA-переход/ребут; температуры из `yandex.ru/iot` корректно вытянуты и показаны на скринсейвере; после обновления вёрстки правило помечено stale, страница не сломана.

---

## 11. FR-R: правая шторка (свайп справа или тап по капле)

Секции (порядок и видимость настраиваются, всё доступно и из LAN-WebUI):

1. **Быстрое управление (крупные плитки):**
   - R-1: **Слайдер яркости** + пресеты 10/40/70/100%, тумблер авто-яркости (если датчик есть). Реализация: `Settings.System.SCREEN_BRIGHTNESS` (нужен `WRITE_SETTINGS`: пользовательский грант или `appops … WRITE_SETTINGS allow` T1) → fallback `WindowManager.LayoutParams.screenBrightness` для своего окна (T0) → fallback sysfs backlight (root, ❓VERIFY путь на панели). Мгновенный отклик, дебаунс записи в settings ≥300 мс.
   - R-2: **Слайдеры громкости** по доступным стримам (`AudioManager`: music/ring/notification/alarm; на панели обычно music). Показывать только реально существующие стримы (❓VERIFY `dumpsys audio`), кнопки mute, пресеты. Для ringer — запрос DND-доступа, иначе честно «недоступно».
   - R-3: **Кнопка «Обновить страницу»** (текущий таб; long-press → hard reload без кэша; ещё long-press → перезапуск движка).
   - R-4: **Кнопка питания** → **нативное системное меню** (перезагрузка/выключение/и т.д.): `performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)` (T0 ✅), fallback `input keyevent --longpress 26` (T1). Опционально (root/DO) отдельные кнопки «Перезагрузка»/«Выключение» с подтверждением — **по умолчанию выключены**.
   - R-5: Плитки: Wi-Fi (открыть `Settings.ACTION_WIFI_SETTINGS`; переключать через `svc wifi` T1), Bluetooth-настройки, «Не беспокоить», поворот экрана, «Выключить экран», скринсейвер сейчас, скриншот, «Все настройки».
2. R-6: **Быстрые адреса:** пользовательский список URL (имя, иконка, открывать в киоске / новом табе / модалке / fullscreen). Кнопки в один тап.
3. R-7: **Пресеты:** именованные наборы `{URL, набор правил, тема, яркость, громкость, split-конфиг, расписание}` + быстрый переключатель, экспорт/импорт.
4. R-8: **Кастомные кнопки-действия** (создаются пользователем, выносятся в шторку/меню полоски/домашний экран):
   - `openURL` (киоск/таб/модалка),
   - `clickSelector` (клик по id/class/селектору на открытой странице, с wait-for-selector, ретраями ≤3 и опциональным подтверждением),
   - `runJs` (ограниченный sandbox, только allowlist),
   - `launchApp` / `launchActivity`,
   - `shell` (T1+, только из allowlist команд, с подтверждением),
   - `keyevent`, `setPreset`, `toggleScreen`.
5. R-9: DOM-тайлы (DB-4), статус сессии/сети/движка, кнопка «Редактор правил» и «Выбрать элемент».
6. R-10: Список приложений (в `PANEL`/`LAUNCHER`), поиск, «запустить в split».
7. R-11: Уведомления приложения (потеря сессии, stale-правила, доступно обновление) + системные уведомления (опционально, только свои — не дублировать системную шторку).
8. R-12: Шторка: ширина/сторона/прозрачность/скругления/анимация настраиваются; blur **выключен по умолчанию на low-RAM**; закрытие свайпом вправо, тапом вне, кнопкой назад.

---

## 12. FR-A: ассистент по умолчанию и лонгпресс-триггер

### 12.1 Регистрация ассистентом

| Способ | Требования | Примечание |
|---|---|---|
| A-S1 | `RoleManager.ROLE_ASSISTANT` (API 29+) | штатный запрос роли |
| A-S2 | Activity на `android.intent.action.ASSIST` (+ `ACTION_VOICE_COMMAND`), `CATEGORY_DEFAULT` | работает и на 8 |
| A-S3 | `VoiceInteractionService` + `Settings.Secure.VOICE_INTERACTION_SERVICE` | legacy long-press HOME на Android 8 ❓VERIFY |
| A-S4 | `settings put secure assistant ru.fhnb.iotkiosk/.assist.AssistActivity` | T1 ❓VERIFY |
| A-S5 | Long-press **POWER** → ассистент: `settings put secure power_button_long_press <n>` (Android 12+) | ❓VERIFY значения (читать текущее, тестировать с автооткатом 10 с). **На Android 8 long-press POWER = системное меню**, переназначение обычно невозможно без root |
| A-S6 | Root/LSPosed: перехват long-press POWER в `PhoneWindowManager`/SystemUI | T3, гарантированно |
| A-S7 | **Собственные триггеры (работают всегда, дефолт для NSPanel):** long-press полоски, long-press капли, двойной тап в угол, свайп-вниз-двумя-пальцами, аппаратная кнопка через root `getevent`-watcher | обязательно, т.к. на панели может не быть кнопки питания ❓VERIFY |

- A-1: отдельный раздел настроек **«Ассистент»** с **собственным URL** (не тем, что в киоске).
- A-2: режимы запуска по триггеру (выбор один):
  1. `URL_FULLSCREEN` — отдельный fullscreen-хост;
  2. `URL_MODAL` — **половина экрана** (высота настраивается 30–90%), **закруглённые верхние углы**, затемнение фона, drag-handle, **закрытие свайпом сверху вниз** (приоритет над шторкой уведомлений), тапом по фону и кнопкой назад;
  3. `APP` — запуск выбранного приложения;
  4. `ACTIVITY` — запуск конкретной активити любого установленного приложения (пикер экспортированных активити через `PackageManager`; для неэкспортированных — `am start -n` при T1, с предупреждением).
- A-3: модалка = отдельное окно/активити с `WebEngine`; **по умолчанию переиспользует основной движок, если URL совпадает**, иначе второй экземпляр с жёстким лимитом памяти и авто-release при закрытии (на low-RAM — только один экземпляр, основной киоск приостанавливается).
- A-4: таймаут автозакрытия модалки (дефолт 60 с, настраивается), «не закрывать при взаимодействии».
- A-5: если триггер недоступен на устройстве — UI прямо объясняет и предлагает собственный триггер (A-S7).

---

## 13. FR-SP: split «киоск + стороннее приложение» с процентом

- SP-1: режим `SPLIT`: киоск X% / приложение Y% (слайдер 20–80%, шаг 5). **Горизонтальная ориентация → процент ширины; вертикальная → процент высоты.** Разделитель перетаскивается, положение сохраняется per-orientation и per-пресет.
- SP-2: стратегии размещения (probe + ранжирование, ❓VERIFY каждая на 8.1/10/13/14):

| # | Стратегия | Требования | Комментарий |
|---|---|---|---|
| SP-S1 | `ActivityOptions.setLaunchBounds(Rect)` + freeform; включение `settings put global enable_freeform_support 1`, `force_resizable_activities 1` | T1 + поддержка freeform | точный процент; декор окна freeform может остаться |
| SP-S2 | Shell-размещение: `am start --windowingMode 5`, `am stack resize/move-task` (8/9), `am task …` (10+) | T1 | имена команд строго VERIFY по версии |
| SP-S3 | Нативный split (`--windowingMode 3/4`, launch-adjacent) + подгонка divider | T1 | процент近似, зависит от OEM |
| SP-S4 | **True embedding:** `ActivityView`/`TaskEmbedder` | signature\|privileged (`SYSTEM_APP`) или LSPosed | идеально (наш хост + чужая активити внутри), только T3 |
| SP-S5 | **Fallback «web-split»:** второй панелью показываем веб-версию сервиса или второй наш WebView-таб | T0 | честно labelled, работает везде |
| SP-S6 | PiP выбранного приложения (если поддерживает) + наш киоск на остальном | T0 | приблизительный процент, только для приложений с PiP |

- SP-3: **на NSPanel Pro 120 (480×480, слабый CPU) split по умолчанию выключен**; включается только вручную с предупреждением. Автоблокировка при `ActivityManager.isLowRamDevice` или RAM <2 ГБ (порог настраиваемый).
- SP-4: устойчивость: если LMK убил стороннее приложение — не перезапускать в цикле (≤3 попытки/мин, затем плитка «Приложение закрыто, вернуть»).Our kiosk всегда приоритетнее.
- SP-5: фокус/тачи: чёткая граница, наши краевые жесты внутри split отключены по стороне разделителя; выход из split — из шторки/по PIN.
- SP-6: `androidx.window.embedding` **не применять** для чужих активити (он только для своих) — не тратить время.

---

## 14. FR-P: экран, расписание, пробуждение, anti burn-in

- P-1: **Два способа «выключить экран»:**
  - `REAL_SLEEP`: `input keyevent 26` (T1) / `PowerManager.goToSleep` (privileged) / `lockNow` (T2). Пробуждение: `input keyevent 224`, расписание, датчик, кнопка.
  - `BLACK_SCREEN` (дефолт для панели): яркость 0 + чёрное окно поверх всего + пауза JS/таймеров WebView. **Позволяет wake по касанию и по датчику без привилегий**, панель на постоянном питании — допустимо. CPU-нагрузка в этом режиме ≤2%.
- P-2: **Расписание выключения** (недельная сетка, напр. 02:00–07:00), плюс «выключать через N минут бездействия».
- P-3: **Источники пробуждения** (мультивыбор): касание экрана, датчик освещения (порог «стало светло»/«потемнело», гистерезис, ❓VERIFY наличие сенсора), датчик приближения (если есть), расписание, кнопка, LAN-команда, уведомление/звонок домофона (опц.).
- P-4: **Длительность пробуждения** — по умолчанию **30 с** (настраивается 5–600 с), продлевается касанием; по истечении — возврат в выключенное состояние.
- P-5: **Anti burn-in:** пиксель-шифт контента на 1–3 px по таймеру (30–120 с), дрейф полоски/капли/элементов скринсейвера, периодическая инверсия «белого» текста, авто-дим ночью, ограничение максимальной яркости в статике, принудительный уход в скринсейвер при отсутствии交互 N минут.
- P-6: яркость: расписание (день/вечер/ночь), авто по датчику (если есть), «ночной минимум» ниже системного (оверлей-затемнение + тёплый фильтр).
- P-7: все таймеры — `AlarmManager` (inexact/allowWhileIdle) и `Handler` без циклов; **не более 4 точных пробуждений/час** в выключенном состоянии; сенсоры — с batching и `maxReportLatency`.
- P-8: на устройстве без датчика освещения соответствующая опция скрыта с объяснением (не «сломанный тумблер»).

---

## 15. FR-SS: скринсейвер

- SS-1: контент-блоки: **время** (форматы 12/24, шрифт, размер), **дата** (формат, локаль), **погода** (Open-Meteo — без API-ключа; координаты вручную или по IP с явного согласия; интервал ≥30 мин, кэш), **DOM-тайлы** (§10.3), пользовательский текст, фото/слайд-шоу, статус сети/сессии, температура сенсора панели (если доступен ❓VERIFY), часы-«секундная стрелка» опционально.
- SS-2: **редактор раскладки:** drag&drop по сетке (для 480×480 — крупные снап-зоны), выравнивание, размер/масштаб, цвет/прозрачность каждого блока, видимость, слои, предпросмотр в реальном времени, пресеты раскладок («минимал», «часы+погода», «комнаты»).
- SS-3: **обои:** одно изображение (SAF),纯色/градиент, **слайд-шоу из папки/нескольких фото** (интервал, shuffle, fade; Ken Burns **выключен** на low-RAM). Декодировать под размер экрана (`inSampleSize`, RGB_565 на low-RAM), LruCache ≤8 МБ, ≤20 фото в ротации, не держать полноразмерные битмапы.
- SS-4: активация: по бездействию N минут, по расписанию, кнопкой в шторке, при зарядке/постоянном питании; выход — касание/движение (камера **не используется** по умолчанию).
- SS-5: скринсейвер обязан отпускать ресурсы при выходе (битмапы, таймеры, сенсоры) и не мешать киоску; поверх скринсейвера доступны жесты и капля.
- SS-6: DOM-тайлы показывают «устарело N мин» при офлайне; тап по тайлу → пробуждение + переход/клик в киоске.

---

## 16. FR-K: киоск-безопасность и аварийные режимы

- K-1: PIN (или графический ключ) на: выход из киоска, настройки, смену лаунчера по умолчанию, отключение правил, split, обновления. Хэш (PBKDF2/Argon2) в EncryptedSharedPreferences.
- K-2: секретный жест выхода (например, 5 тапов в угол + PIN) — на случай скрытой/сломанной полоски.
- K-3: T2: lock task, disable status bar/keyguard/safe boot, авто-грант runtime-разрешений, `setScreenCaptureDisabled` опционально.
- K-4: в `KIOSK` — блокировка запуска приложений (детект foreground → возврат), опционально `am force-stop`/`pm disable-user` для списка запрещённых (T1, с rollback).
- K-5: **аварийный выход всегда доступен:** системное меню питания (кнопка в шторке + `POWER_DIALOG`), 3 быстрых нажатия аппаратной кнопки (если есть) → SAFEMODE, счётчик крашей (3 за 2 мин) → SAFEMODE.
- K-6: SAFEMODE: простой UI, все оверлеи/правила/привилегированные изменения отключены, кнопка «Откатить все системные изменения», доступ к LAN-WebUI и логам.

---

## 17. FR-U: self-update через GitHub Releases

- U-1: источник — `GET /repos/{owner}/{repo}/releases/latest` + список релизов для канала. Каналы: `stable` (теги `vX.Y.Z`), `beta` (авто-теги с main). Тумблер «включая prerelease».
- U-2: **сетевая дисциплина:** проверка не чаще, чем раз в 6 ч (настраиваемо 1/6/12/24 ч), джиттер ±15 мин, `ETag/If-None-Match` (304 не считается ошибкой), exponential backoff при ошибках с потолком 24 ч, **никаких polling-циклов**. Ручная кнопка «Проверить сейчас» с rate-limit 1/мин.
- U-3: в релизе лежит `update.json` (см. §25.3). Выбор ассета: **свой flavor** (`webview`/`gecko`) + свой ABI (или universal), сравнение `versionCode`.
- U-4: загрузка с resume (`Range`), лимит размера, **проверка SHA-256** из `update.json` + **сверка сертификата подписи** APK с сертификатом установленного приложения (`PackageManager` signing certs) — несовпадение = отказ установки и алерт.
- U-5: установка по Tier:
  - T0: `PackageInstaller` session / `ACTION_INSTALL_PACKAGE` + `REQUEST_INSTALL_PACKAGES` (пользователь подтверждает);
  - T1 (Shizuku/root): `pm install -r -d <path>` — тихо;
  - T2 (DO): `PackageInstaller` без подтверждения;
  - T3 (`SYSTEM_APP` с `INSTALL_PACKAGES`): тихо.
- U-6: после установки — `ACTION_MY_PACKAGE_REPLACED` → автозапуск киоска, восстановление URL/правил/режима; проверка «обновление успешно» через 10 мин работы, до этого хранится предыдущий APK для откат (≤1 копия, авто-очистка).
- U-7: расписание установки («ночью», «только вручную», «сразу»), уведомление в шторке + LAN-событие, changelog в UI.
- U-8: опциональное зеркало `https://iotkiosk.fhnb.ru/update.json` при недоступности GitHub; никаких сторонних трекеров.
- U-9: **защита от кирпича:** если после обновления 3 краша за 2 мин → SAFEMODE + предложение откатиться на сохранённый APK.

---

## 18. FR-CI: GitHub Actions, подпись, авто-теги, локальная сборка

- CI-1: **на каждый push** (любая ветка) — полная сборка **обоих flavor**, юнит-тесты, ktlint/detekt, Android Lint. PR — сборка без публикации.
- CI-2: **на push в `main`** — дополнительно: авто-версия, авто-тег, публикация GitHub Release с **всеми APK** (`webview` и `gecko`, ABI-сплиты + universal), `update.json`, `checksums.txt`, `mapping.txt`, changelog из коммитов.
- CI-3: схема версий: `VERSION_NAME_BASE` в `gradle.properties` (напр. `1.0.0`);
  - push в main → `versionName = 1.0.0-b<RUN_NUMBER>`, `versionCode = 10000 + RUN_NUMBER`, тег `v1.0.0-b<RUN_NUMBER>`;
  - ручной тег `vX.Y.Z` → `versionName = X.Y.Z`, `versionCode = 10000 + RUN_NUMBER`, стабильный релиз.
  Тег создаётся ботом через `GITHUB_TOKEN` (`permissions: contents: write`), релиз не draft, prerelease — только для `-b`.
- CI-4: **подпись секретами репозитория:** `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` → decode в `$RUNNER_TEMP/keystore.jks`, `signingConfigs.release` из env. Для форков/PR без секретов — debug-подпись и явная пометка артефакта. Ключ **никогда** не попадает в артефакты/логи.
- CI-5: инструментальные тесты (опциональный job, nightly + по метке): `reactivecircus/android-emulator-runner`, API 26 и API 34, прогон gesture-классификатора, генератора селекторов, Room-миграций, верификатора обновлений.
- CI-6: кэш Gradle/AVD, concurrency-отмена устаревших запусков, таймауты job ≤30 мин, `actions/upload-artifact` для APK на каждой ветке.
- CI-7: **локальная сборка и отладка на реальном устройстве** (документировать в `README.md`):

```bash
./gradlew :app:assembleWebviewDebug          # лёгкий flavor
./gradlew :app:assembleGeckoDebug            # тяжёлый flavor
adb connect 192.168.1.50:5555                # NSPanel Pro по сети
adb install -r -d app/build/outputs/apk/webview/debug/app-webview-universal-debug.apk
adb shell am start -n ru.fhnb.iotkiosk/.LauncherActivity
adb logcat -v time | grep -E 'IOTKiosk|GestureEngine|PrivilegeBridge|WebEngine'
./gradlew testDebugUnitTest detekt ktlintCheck lintWebviewDebug
```

- CI-8: `debug`-build: `applicationIdSuffix ".debug"` (можно ставить рядом с release), StrictMode + LeakCanary включены, `WebView.setWebContentsDebuggingEnabled(true)` **только в debug**.

---

## 19. FR-T: темы, UI-кастомизация, языки

- T-1: Material 3. Темы: **светлая / тёмная / системная / по расписанию / по датчику света**, плюс **AMOLED-black**.
- T-2: акцентные палитры (пресеты + произвольный цвет), динамические цвета из обоев (опционально, отключено на low-RAM).
- T-3: кастомизация: скругления (0–24 dp), плотность/масштаб UI (font scale 0.8–1.6), ширина и сторона шторки, прозрачность/blur (blur off на low-RAM), вид и размер полоски и капли, анимации (полные/сокращённые/**выключены**), тени (off на low-RAM).
- T-4: **языки RU/EN**, без хардкода строк, `LocaleManager` (33+) / собственный wrapper ниже, форматы даты/времени/чисел по локали, переключение без перезапуска приложения.
- T-5: темы применяются ко всему: лаунчер, шторка, настройки, скринсейвер, модалка ассистента, LAN-WebUI (синхронизируется с темой приложения).
- T-6: доступность: минимальный тач-таргет 48 dp, контраст ≥4.5:1, режим «крупные элементы» для настенной панели.
- T-7: пресеты оформления сохраняются/экспортируются и входят в пресеты R-7.

---

## 20. FR-LAN: LAN-панель управления с WebUI

- LAN-1: HTTP-сервер (Ktor CIO или NanoHTTPD) только в локальной сети, порт настраиваемый (дефолт 8080), **выключен по умолчанию**, включается с явным предупреждением.
- LAN-2: авторизация: bearer-токен (генерируется, показывается QR), опционально PIN-логин, rate-limit, бан по 5 неудачам, опциональный self-signed HTTPS, привязка к интерфейсу/AP-only, mDNS `_iotkiosk._tcp`.
- LAN-3: **WebUI покрывает 100% настроек и функций** (тот же конфиг-репозиторий, что и нативные настройки): киоск/URL/табы, allowlist, правила скрытия и DOM-биндинги (с живым DOM-деревом и превью), жесты/пороги/капля, шторка/кнопки/пресеты, ассистент, split, экран/расписание/wake, скринсейвер-раскладка и обои, темы/язык, права и стратегии навбара, обновления, логи.
- LAN-4: удалённые действия: reload/hard-reload, смена URL/пресета, яркость/громкость, экран on/off, скринсейвер, power dialog, запуск приложения/активити, split-ratio, «выбрать элемент» (интерактивный picker прямо в WebUI поверх скриншота/превью), экспорт/импорт конфига, проверка/установка обновления, SAFEMODE, rollback системных изменений.
- LAN-5: превью страницы: `WebEngine.capturePreview` (downscale ≤720 px, не чаще 1/2 с, только по запросу), для системного экрана — a11y `takeScreenshot` (30+) при доступности.
- LAN-6: live-события через WebSocket (ограниченный буфер, backpressure, без спама), REST для CRUD, единая JSON-схема конфига (§25.4) — она же формат экспорта/импорта и пресетов.
- LAN-7: WebUI — статические ассеты в APK (без CDN), адаптив под телефон/десктоп, RU/EN, светлая/тёмная.

---

## 21. FR-X: автозапуск, устойчивость, диагностика + бюджеты памяти

### 21.1 Автозапуск и живучесть
- X-1: `BOOT_COMPLETED` (+ `MY_PACKAGE_REPLACED`, OEM `QUICKBOOT`) → старт киоска ≤45 с после ребута, восстановление режима/URL/правил/split.
- X-2: foreground service (`specialUse`) с постоянным уведомлением (скрываемое при T1), запрос игнорирования оптимизаций батареи / `cmd deviceidle whitelist +pkg` (T1). Watchdog — `AlarmManager` heartbeat раз в 5 мин (не цикл), проверка «жив ли киоск/оверлеи».
- X-3: **авто-детект потери сессии:** редирект на passport / появление формы логина / исчезновение контрольного селектора → уведомление в шторке + LAN-событие + бейдж на скринсейвере; один авто-reload, дальше без спама. Креденшелы не хранятся.
- X-4: crash-loop → SAFEMODE (K-5), лог причины, предложение откатить обновление/правила/системные изменения.

### 21.2 NFR-P: бюджеты (обязательны, проверяются автотестами и soak)

| Метрика | Бюджет |
|---|---|
| PSS приложения (`webview`, киоск активен, 2 ГБ устройство) | ≤180 МБ |
| PSS сервиса жестов/оверлеев | ≤30 МБ |
| PSS скринсейвера со слайд-шоу | ≤60 МБ |
| `gecko` flavor | разрешён при RAM ≥2 ГБ; на <2 ГБ — предупреждение и по умолчанию `webview` |
| CPU idle (киоск статичен) | <2% |
| CPU в `BLACK_SCREEN` | <2%, ноль wakelock-циклов |
| Латентность жеста | ≤80 мс |
| Холодный старт до интерактива | ≤2.5 с (офлайн-заглушка ≤1 с) |
| Дрейф RAM за 72 ч soak | <10%, без роста числа объектов WebView/Activity/Bitmap |
| Записи на диск | DataStore — дебаунс ≥2 с и коалесинг; Room — батчи, не чаще 1/мин для статистики; логи — ring-buffer в RAM 512 КБ, flush ≤1/мин и только ошибки, суммарно ≤5 МБ; cookie flush ≥30 с; **никаких записей на кадр/скролл/тач** |
| Сеть в фоне | только подписки/события; обновления ≥6 ч с ETag; погода ≥30 мин; DOM-биндинги ≥10 с и только при видимой странице |
| Живые WebEngine | 1 (2 только в SPLIT/модалке с явным лимитом и авто-release) |

- X-5: `onTrimMemory` → сброс кэшей битмапов, пауза невидимых движков, при `TRIM_MEMORY_COMPLETE` — release фонового движка с сохранением состояния.
- X-6: LeakCanary + StrictMode в debug; structured concurrency, lifecycle-aware collectors, обязательный `WebEngine.release()`; никаких статических ссылок на Context/View/Bitmap.
- X-7: изображения — только downscale под экран, RGB_565 на low-RAM, ограниченные LruCache; анимации/blur/тени автоматически упрощаются при `isLowRamDevice`.
- X-8: `docs/PERF_REPORT.md` с замерами (`dumpsys meminfo`, `gfxinfo`, `batterystats`) до/после каждого майлстоуна.

---

## 22. Тест-план и Definition of Done

**Матрица устройств:** NSPanel Pro 120 (основное, реальное), NSPanel Pro 86 (если доступно), Android 8.0/8.1 emulator, API 30 и API 34 emulator, планшет Android 13/14 (split, большой экран), устройство с 1 ГБ RAM (low-RAM деградация).

**Сценарии (обязательные):** ребут → автономный выход в киоск; kill renderer; kill приложения; crash-loop → SAFEMODE; Wi-Fi off 10 мин; потеря сессии Яндекса; обновление вёрстки сайта (мок); Shizuku умер на ходу; root отказал (DenyList); DO снят; смена лаунчера сторонним приложением; штатный Sonoff-лаунчер вытесняет нас; клавиатура открыта; поворот во время жеста; split + LMK; входящий звонок/будильник поверх киоска; fullscreen-видео камеры; self-update с несовпадающей подписью (должен отказаться); обновление webview→gecko и обратно; экран off/on по расписанию и по касанию на 30 с; скринсейвер 12 ч (burn-in drift, RAM).

**DoD модуля:** код + юнит-тесты (классификатор жестов, генератор селекторов, верификатор обновлений, DOM-эвристики — обязательны, это чистые функции) + инструментальные тесты критического пути + записи в `PRIVILEGE_MATRIX.md`/`DEVICE_MATRIX.md`/`PERF_REPORT.md` + APK обоих flavor, прошедшие ручной чек-лист на Android 8 и на NSPanel Pro 120.

---

## 23. Этапы

| M | Содержание | Критерий завершения |
|---|---|---|
| **M0** (2–4 дня) | Probe панели (§2.2), проверка входа в Яндекс на WebView/Gecko, проверка оверлея над навбаром, freeform, датчиков, кнопок, root-менеджеров | `capabilities.json` + `DEVICE_MATRIX.md`, выбран основной flavor и стратегия N/SP для панели |
| **M1** | Каркас: 2 flavor, WebEngine, киоск, сессия, watchdog, launcher, установка «домом», автозапуск, CI+подпись+авто-тег+релиз обоих APK | Панель работает, переживает ребут; релиз на GitHub собирается автоматически |
| **M2** | Жесты (оба бэкенда), полоска, **капля**, правая шторка со слайдерами яркости/громкости, refresh, power dialog, свайп сверху, стратегии N + откат | Системная навигация заменена (или честная деградация), все кнопки шторки работают на панели |
| **M3** | DOM-фильтр: правила, documentStart-инъекция, picker, DOM-дерево, undo, экспорт + **DOM-биндинги** | Скрытие ≤3 тапа; температуры комнат извлекаются |
| **M4** | Экран: расписание, wake по касанию/свету на 30 с, anti burn-in; **скринсейвер** с редактором раскладки, обоями/слайд-шоу, погодой, DOM-тайлами | Настенная панель живёт неделю без вмешательства, RAM-дрейф <10% |
| **M5** | **Ассистент** (все способы + модалка с закруглениями и закрытием свайпом сверху), **split** с процентом, пресеты, кастомные кнопки, быстрые URL | Все режимы запуска проверены на панели и планшете |
| **M6** | **Self-update** (GitHub Releases, каналы, верификация, тихая установка по Tier), **LAN WebUI** со всеми настройками, темы/языки полностью | Обновление «по воздуху» из релиза работает; всё настраивается с ноутбука |
| **M7** | Права: все адаптеры (§5) + мастера + rollback; LSPosed/SYSTEM_APP аддоны (опц.); soak 72 ч, полировка, документация | Релиз 1.0: оба APK + модули, `PRIVILEGE_MATRIX.md`, инструкция установки/откат |

---

## 24. Риски (по убыванию)

1. **Старый AOSP WebView на 8.1** — Яндекс может не открыться. Митигция: `gecko` flavor как основной для панели, UA-пресеты, вход пароль+TOTP (WebAuthn/passkey в WebView недоступен).
2. **Мало RAM (2 ГБ или меньше) + Gecko + split + скринсейвер** — LMK-убийства. Митигция: бюджеты §21, один движок, split off по умолчанию, упрощение графики.
3. **Скрытие навбара на 12+** без root может быть невозможно. Митигция: N-S1/S4/S5/S6, честный UI, LSPosed-аддон.
4. **Штатный софт Sonoff** воюет за HOME/экран/яркость. Митигция: детект вытеснения, опциональный `disable-user` с rollback, документирование.
5. **Нет датчика освещения / нет кнопки питания** на панели. Митигция: `BLACK_SCREEN` + wake по касанию, собственные триггеры ассистента.
6. **Freeform недоступен на 8.1** → истинный split только через privileged/LSPosed. Митигция: SP-S5/S6 fallback с честной маркировкой.
7. **Конфликт системной gesture-зоны низа** (10+). Митигция: N-S3 перед включением наших жестов.
8. **Android 12+ untrusted-touch blocking** для оверлеев. Митигция: узкие тач-потребляющие полосы, alpha ≤0.8 для декора.
9. **GitHub rate limit / потеря ключа подписи.** Митигция: ETag, редкие проверки, зеркало `update.json`, backup keystore офлайн, проверка сертификата при обновлении.
10. **Хрупкость селекторов Яндекса.** Митигция: скоринг стабильности, alternatives, stale-детект, правка через LAN-WebUI.
11. **Device Owner необратим для обычного пользователя.** Митигция: явное согласие, кнопка снятия, инструкция.
12. Правовой аспект локальной модификации отображения стороннего сайта — только для себя, без редистрибуции контента.

---

## 25. Приложения

### 25.1 Манифест (фрагменты)

```xml
<activity android:name=".LauncherActivity" android:launchMode="singleTask"
          android:stateNotNeeded="true" android:exported="true"
          android:resizeableActivity="true">
  <intent-filter>
    <action android:name="android.intent.action.MAIN"/>
    <category android:name="android.intent.category.HOME"/>
    <category android:name="android.intent.category.DEFAULT"/>
    <category android:name="android.intent.category.LAUNCHER"/>
  </intent-filter>
</activity>

<activity android:name=".assist.AssistActivity" android:exported="true"
          android:theme="@style/Theme.IOTKiosk.Assist" android:excludeFromRecents="true">
  <intent-filter>
    <action android:name="android.intent.action.ASSIST"/>
    <action android:name="android.intent.action.VOICE_COMMAND"/>
    <category android:name="android.intent.category.DEFAULT"/>
  </intent-filter>
</activity>

<service android:name=".gestures.GestureAccessibilityService"
         android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE" android:exported="true">
  <intent-filter><action android:name="android.accessibilityservice.AccessibilityService"/></intent-filter>
  <meta-data android:name="android.accessibilityservice" android:resource="@xml/a11y_config"/>
</service>

<service android:name=".assist.AssistVoiceService"
         android:permission="android.permission.BIND_VOICE_INTERACTION" android:exported="true">
  <intent-filter><action android:name="android.service.voice.VoiceInteractionService"/></intent-filter>
  <meta-data android:name="android.service.voice" android:resource="@xml/voice_service"/>
</service>

<receiver android:name=".BootReceiver" android:exported="true">
  <intent-filter>
    <action android:name="android.intent.action.BOOT_COMPLETED"/>
    <action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>
  </intent-filter>
</receiver>

<receiver android:name=".AdminReceiver" android:permission="android.permission.BIND_DEVICE_ADMIN" android:exported="true">
  <meta-data android:name="android.app.device_admin" android:resource="@xml/device_admin"/>
  <intent-filter><action android:name="android.app.action.DEVICE_ADMIN_ENABLED"/></intent-filter>
</receiver>

<provider android:name="rikka.shizuku.ShizukuProvider" android:authorities="${applicationId}.shizuku"
          android:multiprocess="false" android:enabled="true" android:exported="true"
          android:permission="android.permission.INTERACT_ACROSS_USERS_FULL"/>
```

Разрешения: `INTERNET, ACCESS_NETWORK_STATE, ACCESS_WIFI_STATE, SYSTEM_ALERT_WINDOW, RECEIVE_BOOT_COMPLETED, WAKE_LOCK, FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, POST_NOTIFICATIONS, REQUEST_INSTALL_PACKAGES, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, VIBRATE, MODIFY_AUDIO_SETTINGS, WRITE_SETTINGS(appops), PACKAGE_USAGE_STATS(appops), DUMP(grant), WRITE_SECURE_SETTINGS(grant)`; `<queries>` на `CATEGORY_LAUNCHER`. Опционально `CAMERA` — **не запрашивать по умолчанию**.

### 25.2 Команды, подлежащие проверке (не доверять слепо)

```
cmd package set-home-activity ru.fhnb.iotkiosk/.LauncherActivity
settings put global policy_control immersive.navigation=*
settings get  global policy_control
cmd overlay enable  com.android.internal.systemui.navbar.threebutton
cmd overlay disable com.android.internal.systemui.navbar.gestural
cmd appops set ru.fhnb.iotkiosk SYSTEM_ALERT_WINDOW allow
cmd appops set ru.fhnb.iotkiosk WRITE_SETTINGS allow
pm grant ru.fhnb.iotkiosk android.permission.WRITE_SECURE_SETTINGS
dpm set-device-owner --user 0 ru.fhnb.iotkiosk/.AdminReceiver
dpm remove-active-admin ru.fhnb.iotkiosk/.AdminReceiver
settings put global enable_freeform_support 1
settings put global force_resizable_activities 1
am start --windowingMode 5 -n <pkg>/<cls>       # freeform
am stack resize <stackId> l,t,r,b               # 8/9
cmd statusbar expand-notifications | expand-settings | collapse
input keyevent 4 | 3 | 187 | 26 | 224
input keyevent --longpress 26                   # native power menu
settings get/put secure power_button_long_press # 12+, значения VERIFY
settings put secure assistant ru.fhnb.iotkiosk/.assist.AssistActivity
svc wifi enable | disable ; wm size ; wm density
pm install -r -d /data/local/tmp/iotkiosk.apk
cmd deviceidle whitelist +ru.fhnb.iotkiosk
resetprop qemu.hw.mainkeys 1                    # root, VERIFY
```

### 25.3 `update.json` (ассет каждого релиза)

```json
{
  "schema": 1,
  "channel": "beta",
  "versionName": "1.0.0-b123",
  "versionCode": 10123,
  "minSdk": 26,
  "publishedAt": "2026-12-01T12:00:00Z",
  "signerSha256": "AA:BB:...",
  "changelog": "…",
  "assets": [
    { "flavor": "webview", "abi": "universal",   "file": "IOTKiosk-webview-universal-1.0.0-b123.apk", "sha256": "…", "size": 12345678 },
    { "flavor": "webview", "abi": "armeabi-v7a", "file": "…", "sha256": "…", "size": 9876543 },
    { "flavor": "gecko",   "abi": "universal",   "file": "…", "sha256": "…", "size": 68000000 }
  ]
}
```

### 25.4 Единая схема конфига (экспорт/импорт/LAN/пресеты)

```json
{
  "schema": 1,
  "mode": "PANEL",
  "kiosk": { "url": "https://yandex.ru/iot", "tabs": [], "allowlist": [], "ua": "android", "textZoom": 100 },
  "assistant": { "trigger": "PILL_LONGPRESS", "mode": "URL_MODAL", "url": "https://…", "modalHeightPct": 55, "cornerDp": 20, "autoCloseSec": 60, "target": null },
  "split": { "enabled": false, "ratioPct": 40, "orientation": "auto", "target": { "type": "app", "value": "com.example/.Main" }, "strategy": "auto" },
  "gestures": { "backend": "auto", "pill": {}, "droplet": { "enabled": true, "sizeDp": 40, "alpha": 0.25, "pos": [0.98, 0.6] }, "thresholds": {}, "perApp": [] },
  "drawer": { "side": "right", "widthPct": 42, "sections": [], "quickUrls": [], "actions": [], "presets": [] },
  "rules": [], "domBindings": [],
  "screen": { "offSchedule": [], "wakeSources": ["touch","light"], "wakeDurationSec": 30, "brightnessSchedule": [], "offMode": "BLACK_SCREEN", "antiBurnIn": { "shiftPx": 2, "intervalSec": 60 } },
  "screensaver": { "idleMin": 5, "layout": [], "wallpaper": { "type": "slideshow", "uris": [], "intervalSec": 30 }, "weather": { "enabled": false, "lat": null, "lon": null } },
  "theme": { "mode": "dark", "accent": "#4F8DF7", "cornerDp": 16, "fontScale": 1.1, "animations": "reduced", "locale": "ru" },
  "privilege": { "preferredSource": "auto", "navStrategy": "auto", "systemChangeLog": [] },
  "updater": { "repo": "<owner>/IOTKiosk", "channel": "beta", "checkHours": 6, "installWindow": "night", "mirror": "https://iotkiosk.fhnb.ru/update.json" },
  "lan": { "enabled": false, "port": 8080, "tokenHash": "…" }
}
```

### 25.5 GitHub Actions (скелет, агент доводит до рабочего)

```yaml
name: build
on:
  push:
    branches: ['**']
    tags: ['v*']
  pull_request:
permissions: { contents: write }
concurrency: { group: build-${{ github.ref }}, cancel-in-progress: true }

jobs:
  checks:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with: { fetch-depth: 0 }
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: '17' }
      - uses: gradle/actions/setup-gradle@v4
      - run: ./gradlew ktlintCheck detekt testDebugUnitTest lintWebviewDebug --stacktrace

  build:
    needs: checks
    runs-on: ubuntu-latest
    strategy:
      matrix: { flavor: [webview, gecko] }
    steps:
      - uses: actions/checkout@v4
        with: { fetch-depth: 0 }
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: '17' }
      - uses: gradle/actions/setup-gradle@v4
      - name: version
        run: |
          BASE=$(grep VERSION_NAME_BASE gradle.properties | cut -d= -f2)
          if [[ "$GITHUB_REF" == refs/tags/v* ]]; then VN="${GITHUB_REF#refs/tags/v}"; else VN="$BASE-b$GITHUB_RUN_NUMBER"; fi
          echo "VN=$VN" >> $GITHUB_ENV
          echo "VC=$((10000 + GITHUB_RUN_NUMBER))" >> $GITHUB_ENV
      - name: keystore
        if: ${{ env.KEYSTORE_BASE64 != '' }}
        env: { KEYSTORE_BASE64: '${{ secrets.KEYSTORE_BASE64 }}' }
        run: echo "$KEYSTORE_BASE64" | base64 -d > "$RUNNER_TEMP/ks.jks"
      - name: assemble
        env:
          KEYSTORE_FILE: ${{ runner.temp }}/ks.jks
          KEYSTORE_PASSWORD: ${{ secrets.KEYSTORE_PASSWORD }}
          KEY_ALIAS: ${{ secrets.KEY_ALIAS }}
          KEY_PASSWORD: ${{ secrets.KEY_PASSWORD }}
        run: ./gradlew :app:assemble${{ matrix.flavor }}Release -PversionName=$VN -PversionCode=$VC
      - uses: actions/upload-artifact@v4
        with: { name: apk-${{ matrix.flavor }}, path: app/build/outputs/apk/**/release/*.apk }

  release:
    if: github.ref == 'refs/heads/main' || startsWith(github.ref, 'refs/tags/v')
    needs: build
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with: { fetch-depth: 0 }
      - uses: actions/download-artifact@v4
        with: { path: dist, merge-multiple: true }
      - name: meta + checksums + update.json
        run: ./scripts/make_release_meta.sh dist   # версия, sha256, signerSha256, update.json
      - name: tag
        if: github.ref == 'refs/heads/main'
        run: |
          TAG="v$(cat dist/VERSION)"
          git tag "$TAG" && git push origin "$TAG"
      - uses: softprops/action-gh-release@v2
        with:
          tag_name: ${{ github.ref == 'refs/heads/main' && format('v{0}', '') || github.ref_name }}
          name: IOT Kiosk ${{ github.ref_name }}
          prerelease: ${{ contains(github.ref, '-b') }}
          files: |
            dist/*.apk
            dist/update.json
            dist/checksums.txt
            dist/**/mapping.txt
```

> Агент обязан привести job `release` к рабочему виду (единый расчёт тега/версии в одном месте, без пустых `format()`), проверить на реальном прогоне и приложить ссылку на релиз с двумя flavor.

---

## 26. Открытые вопросы (нужны до/во время M0)

1. Точный `owner/repo` для обновлений (`fhnb16/IOTKiosk`) только stable master ветка.
2. Разрешено отключать штатный лаунчер/сервисы Sonoff (`pm disable-user`) при конфликте
3. Погода: желательно openweathermap, ключ задавать в настройках. как альтернатива - яндекс погода, но api без запроса ключа. найди способ. с выбором и сохранением города, как в первом сервисе так и во втором.
4. Нужны ли прямые кнопки «Перезагрузка/Выключение» (root/DO) вдобавок к нативному меню питания? - да, как альтернатива в настройках.
5. Ориентация панели по умолчанию (квадрат 480×480 — портрет/ландшафт формально) и целевой масштаб UI. вообще, у nspanel pro 120 - экран 750×1334. а для квадратных позволь менять ориентацию в настройках. для не квадратных тоже. масштаб тоже.
6. Есть ли доступ к ПК для одноразового ADB, или сразу делаем self-bootstrap через локальный ADB? adb доступен, девайс 192.168.1.189:5555, но селф-бутстрап точно надо предусмотреть. к тому же, я выяснил что мой девайс уже имеет su в termux.
7. Планируется ли несколько панелей (тогда QR-синк конфигов поднимаем в приоритете). нет.
````

Пара мест, где ТЗ сознательно не обещает невозможного (агент должен проверить в M0, а не «реализовать»):

- **Лонгпресс питания → ассистент на Android 8.1** штатно не переназначается (это системное меню); на NSPanel кнопки питания может вообще не быть — поэтому обязательны свои триггеры (полоска/капля/угол) и root-перехват. - это не для nspanel, а для смартфонов где лонгпресс - вызов ассистента.
- **Настоящий split с чужой активити в процентах** на 8.1 без freeform/privileged-прав недостижим — отсюда таблица стратегий SP-S1…S6 и fallback. тогда на неподходящих платформах скрывай эти режимы и настройки. пусть будет такая настройка где есть возможность на уровне ОС.
- **Flavor `gecko` может оказаться основным именно для панели**, если AOSP WebView слишком старый для Яндекса — это решается замером в M0, а не выбором «на вкус». я проверил, дефолтный вебвью тянет яндекс iot.

не используй эмуляторов. отладка только по adb. для сборки можешь юзать бинарники android studio. `C:\Users\fhnb16\AppData\Local\Android\Sdk\build-tools`.
git пуши делаю я вручную. можешь использовать GitHub desktop если срочно надо, но пушу я сам.

так же, распределяй задачи между суб-агентами для параллельности и качества/скорости/экономии токенов. к примеру часть задач отдавай sol и luna