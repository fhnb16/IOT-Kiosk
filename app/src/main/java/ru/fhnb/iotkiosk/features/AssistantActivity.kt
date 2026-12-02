package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import ru.fhnb.iotkiosk.Options
import ru.fhnb.iotkiosk.PanelTheme
import ru.fhnb.iotkiosk.web.PanelBrowser

internal fun assistantHeightPx(available: Int, percent: Int): Int =
    (available.coerceAtLeast(0) * (percent.coerceIn(30, 90) / 100f)).roundToInt()

class AssistantActivity : ComponentActivity() {
    private val timeout = Handler(Looper.getMainLooper())
    private var browser: PanelBrowser? = null
    private var timeoutSeconds = 60
    private val close = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (restrictedPanel) {
            finish()
            return
        }
        val mode = panelPrefs.getString("assistMode", "modal")
        if (mode == "app") {
            val component = panelPrefs.getString(
                "assistApp",
                null
            )?.let(ComponentName::unflattenFromString)
            if (component == null || component.packageName == packageName ||
                runCatching { startActivity(Intent.makeMainActivity(component)) }.isFailure
            ) {
                notice(
                    "Выберите приложение ассистента в настройках панели",
                    "Choose an assistant app in panel settings"
                )
            }
            finish()
            return
        }
        val url = panelPrefs.getString("assistUrl", "https://alice.yandex.ru/").orEmpty()
        if (!httpsAddress(url)) {
            notice("Проверьте HTTPS-адрес ассистента", "Check the assistant HTTPS address")
            finish()
            return
        }
        // The Activity itself must remain see-through, including while the sheet animates out.
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        timeoutSeconds = panelPrefs.getInt("assistTimeout", 60).coerceIn(5, 600)
        val percent = panelPrefs.getInt("assistHeight", 55)
        val engine = PanelBrowser(this) {}
        browser = engine
        engine.setAllowedOrigins(setOf(url))
        engine.load(url)
        val theme = Options.read(getSharedPreferences("panel", 0)).theme
        setContent {
            PanelTheme(theme) {
                if (mode == "full") {
                    BackHandler(onBack = ::finish)
                    Surface(Modifier.fillMaxSize()) {
                        Content(engine, Modifier.windowInsetsPadding(WindowInsets.safeDrawing))
                    }
                } else {
                    Sheet(engine, percent)
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Sheet(engine: PanelBrowser, percent: Int) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val pixels = assistantHeightPx(constraints.maxHeight, percent)
            val height = with(LocalDensity.current) { pixels.toDp() }
            ModalBottomSheet(
                onDismissRequest = ::finish,
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                modifier = Modifier.fillMaxWidth().height(height),
                sheetMaxWidth = Dp.Unspecified,
                dragHandle = null,
                containerColor = MaterialTheme.colorScheme.surface,
                contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
            ) {
                Content(engine, Modifier.fillMaxSize(), handle = true)
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Content(engine: PanelBrowser, modifier: Modifier, handle: Boolean = false) {
        Column(
            modifier.pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onUserInteraction()
                }
            }
        ) {
            if (handle) {
                BottomSheetDefaults.DragHandle(
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
            Row(
                Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    words("Ассистент", "Assistant"),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(onClick = ::finish) { Text(words("Закрыть", "Close")) }
            }
            AndroidView(factory = { engine.view }, modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        timeout.removeCallbacks(close)
        timeout.postDelayed(close, timeoutSeconds * 1000L)
    }

    override fun onResume() {
        super.onResume()
        if (restrictedPanel) {
            finish()
            return
        }
        browser?.resume()
        onUserInteraction()
    }

    override fun onPause() {
        timeout.removeCallbacks(close)
        browser?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        timeout.removeCallbacksAndMessages(null)
        browser?.release()
        browser = null
        super.onDestroy()
    }

    companion object {
        internal fun role(activity: Activity) {
            val request = if (Build.VERSION.SDK_INT >= 29) {
                val roles = activity.getSystemService(RoleManager::class.java)
                if (roles?.isRoleAvailable(RoleManager.ROLE_ASSISTANT) == true &&
                    !roles.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                ) {
                    roles.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
                } else {
                    Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                }
            } else {
                Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            }
            runCatching { activity.startActivityForResult(request, 813) }.onFailure {
                activity.notice(
                    "Системный выбор ассистента недоступен. Удерживайте каплю панели.",
                    "The system assistant picker is unavailable. Hold the panel droplet."
                )
            }
        }
    }
}
