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
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import kotlin.math.roundToInt
import ru.fhnb.iotkiosk.Options
import ru.fhnb.iotkiosk.PanelTheme
import ru.fhnb.iotkiosk.web.PanelBrowser

internal fun assistantHeightPx(available: Int, percent: Int): Int =
    (available.coerceAtLeast(0) * (percent.coerceIn(30, 90) / 100f)).roundToInt()

internal data class SheetBounds(val top: Int, val bottom: Int) {
    val height: Int get() = bottom - top
}

internal fun assistantBoundsPx(safeTop: Int, safeBottom: Int, percent: Int): SheetBounds {
    val bottom = safeBottom.coerceAtLeast(safeTop)
    return SheetBounds(bottom - assistantHeightPx(bottom - safeTop, percent), bottom)
}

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
        prepareWindow()
        timeoutSeconds = panelPrefs.getInt("assistTimeout", 60).coerceIn(5, 600)
        val percent = panelPrefs.getInt("assistHeight", 55)
        val engine = PanelBrowser(this) {}
        browser = engine
        engine.setAllowedOrigins(setOf(url))
        engine.load(url)
        val theme = Options.read(getSharedPreferences("panel", 0))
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

    @Suppress("DEPRECATION")
    private fun prepareWindow() {
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.clearFlags(
            WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION or
                WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
        )
        window.setDimAmount(0f)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 28) window.navigationBarDividerColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val decor = window.decorView
        if (intent.hasExtra(BAR_FLAGS)) {
            val source = intent.getIntExtra(BAR_FLAGS, 0) and BAR_MASK
            decor.systemUiVisibility = (decor.systemUiVisibility and BAR_MASK.inv()) or source
        }
    }

    @Composable
    private fun Sheet(engine: PanelBrowser, percent: Int) {
        BackHandler(onBack = ::finish)
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).clipToBounds()
        ) {
            val bounds = assistantBoundsPx(0, constraints.maxHeight, percent)
            val density = LocalDensity.current
            var drag by remember(bounds) { mutableFloatStateOf(0f) }
            val threshold = with(density) { 40.dp.toPx() }.coerceAtMost(bounds.height * .35f)
            val dismissHandle = Modifier.pointerInput(bounds, threshold) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, delta ->
                        change.consume()
                        drag = (drag + delta).coerceIn(0f, bounds.height.toFloat())
                    },
                    onDragEnd = { if (drag >= threshold && drag > 0) finish() else drag = 0f },
                    onDragCancel = { drag = 0f }
                )
            }
            // Limit dimming and outside hit testing to the exposed app content above the sheet.
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .height(with(density) { (bounds.top + drag.roundToInt()).toDp() })
                    .background(ComposeColor.Black.copy(alpha = .30f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = words("Закрыть", "Close"),
                        onClick = ::finish
                    )
            )
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .height(with(density) { bounds.height.toDp() })
                    .offset { IntOffset(0, drag.roundToInt()) },
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Content(engine, Modifier.fillMaxSize(), dragHandle = dismissHandle)
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Content(engine: PanelBrowser, modifier: Modifier, dragHandle: Modifier? = null) {
        Column(
            modifier.pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onUserInteraction()
                }
            }
        ) {
            if (dragHandle != null) {
                val closeLabel = words("Закрыть ассистента", "Close assistant")
                val closeAction = {
                    finish()
                    true
                }
                Box(
                    dragHandle.fillMaxWidth().height(48.dp).clearAndSetSemantics {
                        contentDescription = closeLabel
                        dismiss(label = closeLabel, action = closeAction)
                        onClick(label = closeLabel, action = closeAction)
                    },
                    contentAlignment = Alignment.Center
                ) {
                    BottomSheetDefaults.DragHandle()
                }
            } else {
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
        private const val BAR_FLAGS = "panel.barFlags"

        @Suppress("DEPRECATION")
        private const val BAR_MASK = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        @Suppress("DEPRECATION")
        internal fun intentFrom(activity: Activity): Intent =
            Intent(activity, AssistantActivity::class.java)
                .putExtra(BAR_FLAGS, activity.window.decorView.systemUiVisibility and BAR_MASK)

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
