package ru.fhnb.iotkiosk

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.DisplayProfile
import ru.fhnb.iotkiosk.features.PanelDisplay
import ru.fhnb.iotkiosk.features.PanelNavigation
import ru.fhnb.iotkiosk.features.PanelSplit
import ru.fhnb.iotkiosk.web.PanelBrowser

internal data class AppLink(val label: String, val component: ComponentName)
internal data class PanelNotice(val text: String, val id: Long)
internal enum class Page { WEB, HOME, APPS, SETTINGS, RULES, DIAGNOSTICS, SAFE }

class LauncherActivity : ComponentActivity() {
    internal val prefs by lazy { getSharedPreferences("panel", MODE_PRIVATE) }
    internal val pin by lazy { Pin(prefs) }
    internal val policy by lazy { Policy(this) }
    internal val deviceControls by lazy { DeviceControls(this) }
    internal val dom by lazy { DomLibrary(prefs) }
    internal lateinit var display: PanelDisplay
    internal var options by mutableStateOf(Options())
    internal var mode by mutableStateOf("PANEL")
    internal var page by mutableStateOf(Page.WEB)
    internal var settingsSection by mutableStateOf("")
    internal var drawer by mutableStateOf(false)

    /** Set right before [drawer] closes when the next screen must not see it animate out. */
    internal var drawerSnap by mutableStateOf(false)
    internal var prompt by mutableStateOf("")
    internal var pinError by mutableStateOf("")
    internal var notice by mutableStateOf<PanelNotice?>(null)
    internal var message by mutableStateOf("")
    internal var details by mutableStateOf("")
    internal var apps by mutableStateOf(emptyList<AppLink>())
    internal var favorites by mutableStateOf(emptySet<String>())
    internal var selection by mutableStateOf<JSONObject?>(null)
    internal var domStats by mutableStateOf("")
    internal var tree by mutableStateOf<JSONObject?>(null)
    internal var bindingMode = false
    internal var release by mutableStateOf<Release?>(null)
    internal var verified by mutableStateOf<File?>(null)
    internal var busy by mutableStateOf(false)
    internal var lanInfo by mutableStateOf("")
    internal var engine: PanelBrowser? = null
    internal var browserVisible by mutableStateOf(false)
    internal var autoReload by mutableStateOf(false)
        private set
    internal var needsManualLoad by mutableStateOf(false)
        private set
    internal var browserGeneration by androidx.compose.runtime.mutableIntStateOf(0)
    private var resumeUrl: String? = null
    private var stopped = true
    private val lowMemory by lazy {
        val manager = getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        manager.isLowRamDevice || memory.totalMem < 2L * 1024 * 1024 * 1024
    }
    private var cover = false
    private var active = false
    private var afterPin: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastCorner = 0L
    private var taps = 0
    private var lastUpdateCheck = -60_000L
    internal val audio by lazy { getSystemService(AudioManager::class.java) }
    private val fileOut =
        registerForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null && mode !in setOf("KIOSK", "SAFEMODE")) {
                io {
                    val data = LanController.transferable(profile()).toString(2)
                    withContext(Dispatchers.IO) {
                        contentResolver.openOutputStream(uri, "wt")!!.use {
                            it.write(data.toByteArray())
                        }
                    }
                    say(t("Настройки сохранены", "Settings exported"))
                }
            }
        }
    private val fileIn = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && mode !in setOf("KIOSK", "SAFEMODE")) {
            io {
                val data = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(
                        uri
                    )!!.bufferedReader(Charsets.UTF_8).use { reader ->
                        val buffer = CharArray(4096)
                        val out = StringBuilder()
                        while (true) {
                            val n = reader.read(buffer)
                            if (n < 0) break
                            require(out.length + n <= 160_000)
                            out.append(buffer, 0, n)
                        }
                        JSONObject(out.toString())
                    }
                }
                applyProfile(data)
                say(t("Настройки импортированы", "Settings imported"))
            }
        }
    }
    private val netPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
            if (allowed && page == Page.SETTINGS && mode !in listOf("SAFEMODE", "KIOSK")) {
                startLan()
            } else {
                say(t("Нет доступа к локальной сети", "Local network access denied"))
            }
        }

    override fun attachBaseContext(base: Context) {
        val locale = Options.read(base.getSharedPreferences("panel", 0)).locale
        val config = Configuration(base.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(locale))
        }
        super.attachBaseContext(base.createConfigurationContext(config))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        options = Options.read(prefs)
        autoReload = prefs.getBoolean("pageRetry", false)
        needsManualLoad = !autoReload && savedInstanceState?.getBoolean("browserWasLoaded") == true
        mode = prefs.getString("mode", "PANEL") ?: "PANEL"
        favorites = prefs.getStringSet("favorites", emptySet()).orEmpty().toSet()
        page = firstPage()
        display = PanelDisplay(this) { covered ->
            cover = covered
            syncEngine()
        }
        display.tiles = dom::tiles
        display.onTile = { show(Page.WEB) }
        applyWindow()
        runCatching { deviceControls.recover() }.onFailure {
            message =
                it.localizedMessage ?: "WRITE_SETTINGS"
        }
        if (mode ==
            "KIOSK"
        ) {
            runCatching { policy.lock() }.onFailure { message = it.javaClass.simpleName }
        } else {
            runCatching { policy.rollback() }.onFailure { message = it.javaClass.simpleName }
        }
        setContent { PanelApp(this) }
        loadApps()
        if (intent.action == UpdateSchedule.OPEN) openUpdateNotice()
    }
    internal fun t(ru: String, en: String) = if (options.locale == "ru") ru else en
    internal fun say(text: String) {
        message = text
        // A cover view or another app hides the Compose snackbar, so fall back to a toast there.
        if (active && !cover && !isFinishing) {
            notice = PanelNotice(text, android.os.SystemClock.uptimeMillis())
        } else {
            Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
        }
    }
    private fun firstPage() = when (mode) {
        "LAUNCHER" -> Page.HOME
        "SAFEMODE" -> Page.SAFE
        else -> Page.WEB
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The stock eWeLink app answers every Back press with a MAIN/LAUNCHER intent for the
        // selected launcher, and it arrives before the key itself. Resetting the page for it
        // undid Back (section → start page, then Back opened the drawer), so only Home resets.
        val home = intent.hasCategory(Intent.CATEGORY_HOME)
        if (intent.action != UpdateSchedule.OPEN && !home) return
        cancelPrompt()
        drawer = false
        if (home) show(firstPage()) else openUpdateNotice()
    }
    private fun openUpdateNotice() {
        if (mode == "KIOSK" || mode == "SAFEMODE") {
            say(t("Для обновления откройте режим панели", "Switch to panel mode to update"))
            return
        }
        gate {
            settingsSection = "updates"
            show(Page.SETTINGS)
            if (UpdateSchedule.preferences(this).getLong("code", 0) > BuildConfig.VERSION_CODE &&
                release == null
            ) {
                checkUpdate()
            }
        }
    }
    internal fun changeAutoReload(enabled: Boolean) {
        prefs.edit().putBoolean("pageRetry", enabled).apply()
        autoReload = enabled
        if (enabled) needsManualLoad = false
    }

    internal fun requestPage() {
        val existing = engine
        needsManualLoad = false
        if (existing == null) browser() else existing.reload()
    }

    internal fun browser(): PanelBrowser {
        check(mode != "SAFEMODE")
        needsManualLoad = false
        engine?.let { return it }
        return PanelBrowser(this, ::webEvent).also {
            engine = it
            it.setAllowedOrigins((options.shortcuts + options.url).map(::origin).toSet())
            it.setAppearance(options.userAgent, options.zoom, options.pageScale)
            it.configureDom(dom.config)
            it.load(resumeUrl ?: options.url)
            resumeUrl = null
        }
    }
    private fun webEvent(raw: String) {
        val event = runCatching { JSONObject(raw) }.getOrNull()
        when (event?.optString("type")) {
            "selection" -> if (mode != "KIOSK" && page == Page.WEB) selection = event

            "bindings" -> {
                dom.observe(event)
                display.onReadingsChanged()
            }

            "styleRejected" -> say(
                t("Движок страницы отклонил правило CSS", "Page engine rejected a CSS rule")
            )

            "tree" -> tree = event

            "rules" -> domStats = event.optJSONArray("rules")?.let { items ->
                val stale = (0 until items.length()).count {
                    items.optJSONObject(it)?.optBoolean("stale") ==
                        true
                }
                t("Без совпадений", "Unmatched rules") + " · $stale"
            }.orEmpty()

            "rollback" -> say(
                t(
                    "Правило скрыло большую часть страницы и было отменено",
                    "Rule reverted because it obscured the page"
                )
            )

            else -> if (event == null) message = raw.take(200)
        }
    }
    internal fun command(type: String, data: JSONObject = JSONObject()) {
        if (engine?.sendDomCommand(data.put("type", type)) !=
            true
        ) {
            say(
                t(
                    "Редактор недоступен на этой странице или версии движка",
                    "Editor unavailable on this page or engine version"
                )
            )
        }
    }
    internal fun pick(bind: Boolean) {
        bindingMode = bind
        show(Page.WEB)
        browser()
        command("picker", JSONObject().put("enabled", true))
    }
    internal fun confirmSelection() {
        val item = selection ?: return
        runCatching {
            dom.add(item, requireNotNull(engine?.currentUrl), bindingMode)
            engine?.configureDom(dom.config)
            command("picker", JSONObject().put("enabled", false))
            selection = null
        }.onFailure {
            say(
                t(
                    "Выберите элемент или контейнер с однотипными карточками",
                    "Select an element or a container with repeated cards"
                )
            )
        }
    }
    internal fun show(target: Page) {
        if ((mode == "KIOSK" && target != Page.WEB) ||
            (mode == "SAFEMODE" && target != Page.SAFE)
        ) {
            return
        }
        drawer = false
        page = target
        syncEngine()
    }
    private fun syncEngine() {
        val interval = display.sensorInterval
        when {
            mode == "SAFEMODE" -> engine?.pause()

            // Paused but still visible under a translucent window: keep the page's frame.
            !active -> engine?.pause(keepFrame = !stopped && !cover && page == Page.WEB)

            interval != null && dom.hasEnabledBindings() && !needsManualLoad ->
                browser().resume(interval)

            !cover && page == Page.WEB -> engine?.resume()

            else -> engine?.pause()
        }
    }
    internal fun applyOptions(new: Options) {
        val old = options
        if (old.brightness != new.brightness) deviceControls.useWindowBrightness()
        prefs.edit().putString("config", new.json().toString()).apply()
        options = new
        // A remote locale/rotation change must not destroy the socket before its response.
        // Compose reads options immediately. Apply window recreation after the LAN session ends.
        if (!LanSessionOwner.running) {
            applyWindow()
        } else if (!cover && old.brightness != new.brightness) {
            window.attributes = window.attributes.apply { screenBrightness = new.brightness / 100f }
        }
        engine?.apply {
            if (old.shortcuts != new.shortcuts || old.url != new.url) {
                setAllowedOrigins((new.shortcuts + new.url).map(::origin).toSet())
            }
            if (new.zoom != old.zoom || new.pageScale != old.pageScale ||
                new.userAgent != old.userAgent
            ) {
                setAppearance(new.userAgent, new.zoom, new.pageScale)
            }
            // Sites pick their layout from the User-Agent when the page loads, and WebView
            // switches the viewport mode only for a new page; a scale change otherwise applies live.
            val viewportMode = (old.pageScale == 100) != (new.pageScale == 100)
            if (old.url != new.url) {
                load(new.url)
            } else if (old.userAgent != new.userAgent || viewportMode) {
                reload()
            }
        }
        if (old.locale != new.locale && !LanSessionOwner.running) recreate()
    }

    internal fun profile(): JSONObject =
        options.json().put("dom", dom.config).put("display", DisplayProfile.export(this))
            .put("pageRetry", autoReload)
    internal fun applyProfile(raw: JSONObject) {
        val selected = Options.parse(raw)
        val retry = raw.opt("pageRetry")
        require(retry == null || retry is Boolean) { "pageRetry" }
        val rules = raw.optJSONObject("dom")
        val screen = raw.optJSONObject("display")
        rules?.let(DomLibrary::validate)
        screen?.let(DisplayProfile::validate)
        if (retry is Boolean) changeAutoReload(retry)
        rules?.let {
            dom.replace(it)
            engine?.configureDom(dom.config)
        }
        screen?.let {
            DisplayProfile.apply(this, it)
            if (active) {
                display.pause()
                display.resume()
            }
        }
        applyOptions(selected)
    }
    internal fun presetList(): JSONObject = JSONObject(prefs.getString("presets", "{}") ?: "{}")
    internal fun savePreset(name: String) {
        require(name.isNotBlank() && name.length <= 48)
        val presets = presetList()
        require(presets.length() < 16 || presets.has(name))
        val updated = presets.put(
            name,
            profile().put("musicVolume", audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        ).toString()
        require(updated.length < 512_000)
        prefs.edit().putString("presets", updated).apply()
    }
    internal fun usePreset(name: String) {
        val selected = presetList().getJSONObject(name)
        applyProfile(selected)
        if (!audio.isVolumeFixed) {
            audio.setStreamVolume(
                AudioManager.STREAM_MUSIC,
                selected.optInt(
                    "musicVolume",
                    audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                ).coerceIn(0, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)),
                0
            )
        }
    }
    internal fun removePreset(name: String) {
        val presets = presetList()
        presets.remove(name)
        prefs.edit().putString("presets", presets.toString()).apply()
    }

    @Suppress("DEPRECATION")
    private fun applyWindow() {
        requestedOrientation = when (options.orientation) {
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes =
            window.attributes.apply {
                screenBrightness =
                    if (mode == "SAFEMODE" ||
                        deviceControls.followsSystemBrightness
                    ) {
                        -1f
                    } else {
                        options.brightness / 100f
                    }
            }
        window.decorView.systemUiVisibility = if (options.immersive && mode != "SAFEMODE") {
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        } else {
            0
        }
    }
    internal fun changeMode(target: String) {
        if (target == "KIOSK" &&
            !pin.configured
        ) {
            afterPin = { changeMode("KIOSK") }
            prompt = "create"
            return
        }
        if (target !=
            "KIOSK"
        ) {
            runCatching { policy.rollback() }.onFailure {
                say(it.javaClass.simpleName)
                return
            }
        }
        stopLan()
        prefs.edit().putString("mode", target).remove("crashes").apply()
        mode = target
        if (target ==
            "KIOSK"
        ) {
            runCatching { policy.lock() }.onFailure { say(it.javaClass.simpleName) }
        }
        if (target == "SAFEMODE") {
            engine?.release()
            engine = null
            display.pause()
        } else if (active) {
            display.resume()
        }
        selection = null
        page = firstPage()
        drawer = false
        applyWindow()
        syncEngine()
    }
    internal fun gate(action: () -> Unit) {
        if (!pin.configured) {
            action()
            return
        }
        afterPin = action
        prompt = "verify"
    }
    internal fun cancelPrompt() {
        prompt = ""
        pinError = ""
        afterPin = null
    }
    internal fun unlock(value: String, confirm: String) {
        if (busy) return
        val kind = prompt
        val pending = afterPin
        if (kind == "create" && value != confirm) {
            pinError = t("PIN-коды не совпадают", "PINs do not match")
            return
        }
        io {
            val ok = withContext(Dispatchers.Default) {
                if (kind == "create") {
                    pin.set(value)
                    true
                } else {
                    pin.verify(value)
                }
            }
            if (prompt != kind || pending !== afterPin) return@io
            if (ok) {
                cancelPrompt()
                pending?.invoke()
            } else {
                pinError = pinFailure()
            }
        }
    }

    private fun pinFailure(): String {
        val wait = (prefs.getLong("blockedUntil", 0) - System.currentTimeMillis()) / 1000
        if (wait > 0) {
            return t(
                "Слишком много попыток. Повторите через ${wait + 1} с",
                "Too many attempts. Try again in ${wait + 1} s"
            )
        }
        val left = (5 - prefs.getInt("pinFails", 0)).coerceAtLeast(1)
        return t("Неверный PIN. Осталось попыток · $left", "Wrong PIN. Attempts left · $left")
    }

    // User actions can fail in IO, JSON parsing, Android policy or UI integration.
    @Suppress("TooGenericExceptionCaught")
    internal fun io(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                work()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (!isFinishing) {
                    say(e.localizedMessage?.take(160) ?: e.javaClass.simpleName)
                }
            } finally {
                busy = false
            }
        }
    }
    private fun loadApps() {
        lifecycleScope.launch {
            apps = withContext(Dispatchers.IO) {
                runCatching {
                    getSystemService(
                        LauncherApps::class.java
                    ).getActivityList(null, Process.myUserHandle())
                        .filter { it.componentName.packageName != packageName }
                        .map {
                            AppLink(it.label.toString(), it.componentName)
                        }.sortedBy { it.label.lowercase() }
                }.getOrDefault(emptyList())
            }
        }
    }
    internal fun star(app: AppLink) {
        val id = app.component.flattenToString()
        favorites = if (id in favorites) favorites - id else favorites + id
        prefs.edit().putStringSet("favorites", favorites).apply()
    }
    internal fun launchApp(app: AppLink) = runCatching {
        if (mode !in listOf("KIOSK", "SAFEMODE")) {
            getSystemService(
                LauncherApps::class.java
            ).startMainActivity(app.component, Process.myUserHandle(), null, null)
            val store = getSharedPreferences("apps", 0)
            val key = "use." + app.component.flattenToString()
            store.edit().putInt(key, store.getInt(key, 0).coerceAtMost(1_000_000) + 1).apply()
        }
    }.onFailure { say(it.javaClass.simpleName) }
    internal fun system(action: String) {
        runCatching {
            startActivity(Intent(action))
        }.onFailure { say(t("Действие недоступно", "Action unavailable")) }
    }
    internal fun chooseHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            val role = getSystemService(RoleManager::class.java)
            if (role.isRoleAvailable(RoleManager.ROLE_HOME) &&
                !role.isRoleHeld(RoleManager.ROLE_HOME)
            ) {
                runCatching { startActivity(role.createRequestRoleIntent(RoleManager.ROLE_HOME)) }
                    .onFailure { system(Settings.ACTION_HOME_SETTINGS) }
                return
            }
        }
        system(Settings.ACTION_HOME_SETTINGS)
    }
    internal fun powerMenu() {
        if (!PanelNavigation.action(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)) {
            say(
                t(
                    "Включите службу IOT Kiosk в специальных возможностях",
                    "Enable IOT Kiosk in Accessibility settings"
                )
            )
        }
    }
    internal fun exportFile() = fileOut.launch("iot-kiosk.json")
    internal fun importFile() = fileIn.launch(arrayOf("application/json", "text/plain"))
    internal fun checkUpdate() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastUpdateCheck <
            60_000
        ) {
            say(t("Повторная проверка через минуту", "Check again in a minute"))
            return
        }
        lastUpdateCheck = now
        io {
            release = null
            verified = null
            release = withContext(Dispatchers.IO) { Updates.check(this@LauncherActivity) }
            if (release == null) say(t("Установлена актуальная версия", "Already up to date"))
        }
    }
    internal fun getUpdate() {
        val update = release ?: return
        io {
            verified =
                withContext(Dispatchers.IO) { Updates.download(this@LauncherActivity, update) }
        }
    }
    internal fun installUpdate() {
        verified?.let { apk -> io { Updates.install(this@LauncherActivity, apk) } }
    }
    internal fun requestLan() {
        if (Build.VERSION.SDK_INT >= 37 &&
            checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            netPermission.launch("android.permission.ACCESS_LOCAL_NETWORK")
        } else {
            startLan()
        }
    }
    private fun startLan() {
        if (busy || !lanAvailable()) return
        LanSessionOwner.start(applicationContext, prefs.getInt("lanPort", LanSession.DEFAULT_PORT))
    }

    internal fun stopLan() = LanSessionOwner.stop()

    internal fun lanAvailable(): Boolean = active && mode !in setOf("KIOSK", "SAFEMODE")

    internal suspend fun captureLanPreview(): android.graphics.Bitmap? {
        fun visible() = lanAvailable() && page == Page.WEB && !cover && !drawer && prompt.isEmpty()
        if (!visible()) return null
        val source = engine ?: return null
        val frame = source.capturePreview() ?: return null
        if (visible() && engine === source) return frame
        frame.recycle()
        return null
    }

    internal fun applyLanProfile(incoming: LanController.Profile) {
        val json = incoming.options.json()
        incoming.dom?.let { json.put("dom", it) }
        incoming.display?.let { json.put("display", it) }
        incoming.pageRetry?.let { json.put("pageRetry", it) }
        applyProfile(json)
    }

    internal fun lanVolume(): JSONObject? {
        val stream = AudioManager.STREAM_MUSIC
        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(stream) else 0
        val max = audio.getStreamMaxVolume(stream)
        if (audio.isVolumeFixed || max <= min) return null
        return JSONObject().put(
            "min",
            min
        ).put("max", max).put("level", audio.getStreamVolume(stream))
    }

    internal fun runLanAction(action: LanAction) {
        when (action) {
            LanAction.Reload -> requestPage()

            LanAction.Saver -> display.saver()

            LanAction.Black -> display.black()

            LanAction.Wake -> display.back()

            is LanAction.Volume -> {
                val range = lanVolume() ?: throw LanError("409 Conflict", "action_unavailable")
                if (action.level !in range.getInt("min")..range.getInt("max")) {
                    throw LanError("400 Bad Request", "invalid_level")
                }
                try {
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, action.level, 0)
                } catch (error: SecurityException) {
                    throw LanError("409 Conflict", "action_unavailable", error)
                }
            }
        }
    }

    internal fun onLanEnded() {
        lanInfo = ""
        if (!isFinishing && !isDestroyed) {
            if (resources.configuration.locales[0].language != options.locale) {
                recreate()
            } else {
                applyWindow()
            }
        }
    }
    internal fun diagnostics(): String {
        val mem = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(mem)
        val s = getSystemService(SensorManager::class.java)
        val home = packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            0
        )?.activityInfo?.packageName
        val metrics = resources.displayMetrics
        return listOf(
            "${Build.MANUFACTURER} · ${Build.MODEL}",
            "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}",
            Build.DISPLAY,
            "${metrics.widthPixels} × ${metrics.heightPixels} px · ${metrics.densityDpi} dpi",
            "RAM · ${mem.totalMem / 1048576} MiB", "ABI · ${Build.SUPPORTED_ABIS.joinToString()}",
            "${BuildConfig.FLAVOR} · ${engine?.engineVersion() ?: "—"}", "HOME · ${home ?: "—"}",
            "Device Owner · ${policy.owner}", "Freeform · ${PanelSplit.available(this)}",
            "Sensor · ${s.getDefaultSensor(Sensor.TYPE_LIGHT)?.name ?: "—"}",
            "IOT Kiosk · ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", message
        ).filter { it.isNotBlank() }.joinToString("\n")
    }
    private fun releaseBrowser() {
        // Never retain an authorization callback URL or token on disk.
        resumeUrl = engine?.currentUrl?.takeIf { uri ->
            runCatching {
                val parsed = java.net.URI(uri)
                parsed.query == null &&
                    parsed.fragment == null &&
                    origin(uri) in (options.shortcuts + options.url).map(::origin)
            }.getOrDefault(false)
        }
        engine?.release()
        engine = null
        browserGeneration++
    }
    override fun onResume() {
        super.onResume()
        active = true
        if (lanAvailable()) LanSessionOwner.attach(this) else LanSessionOwner.stop()
        if (!deviceControls.pending && deviceControls.hasBrightnessGrant) {
            runCatching { deviceControls.recover() }.onFailure {
                message =
                    it.localizedMessage ?: "WRITE_SETTINGS"
            }
        }
        browserVisible = true
        if (mode !=
            "SAFEMODE"
        ) {
            display.resume()
        }
        syncEngine()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("browserWasLoaded", engine != null || needsManualLoad)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        active = false
        LanSessionOwner.detach(this)
        display.pause()
        syncEngine()
        super.onPause()
    }
    override fun onStart() {
        super.onStart()
        stopped = false
    }
    override fun onStop() {
        stopped = true
        syncEngine()
        super.onStop()
    }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!active &&
            (
                level >= TRIM_MEMORY_COMPLETE ||
                    (lowMemory && autoReload && level >= TRIM_MEMORY_UI_HIDDEN)
                )
        ) {
            if (!autoReload && engine != null) needsManualLoad = true
            browserVisible = false
            releaseBrowser()
        }
    }
    override fun onUserInteraction() {
        super.onUserInteraction()
        if (::display.isInitialized) display.interaction()
    }
    override fun onDestroy() {
        LanSessionOwner.detach(this)
        deviceControls.close()
        display.release()
        engine?.release()
        engine =
            null
        super.onDestroy()
    }
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (mode == "KIOSK" && ev.actionMasked == MotionEvent.ACTION_DOWN &&
            ev.x < 52 * resources.displayMetrics.density &&
            ev.y < 52 * resources.displayMetrics.density
        ) {
            taps = if (ev.eventTime - lastCorner <= 450) taps + 1 else 1
            lastCorner = ev.eventTime
            if (taps == 5) {
                taps = 0
                gate { changeMode("PANEL") }
                return true
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}
