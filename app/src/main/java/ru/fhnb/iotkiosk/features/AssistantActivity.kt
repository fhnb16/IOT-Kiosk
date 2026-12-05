package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.fhnb.iotkiosk.Options
import ru.fhnb.iotkiosk.PanelTheme
import ru.fhnb.iotkiosk.web.PanelBrowser

/** "App — screen" for the chosen assistant activity, so two screens of one app differ. */
internal fun assistantTargetLabel(context: Context, target: ComponentName): String = runCatching {
    val system = context.packageManager
    val info = system.getActivityInfo(target, 0)
    val app = info.applicationInfo.loadLabel(system).toString()
    val screen = info.loadLabel(system).toString()
    if (screen == app) "$app — ${target.className.substringAfterLast('.')}" else "$app — $screen"
}.getOrDefault(target.flattenToShortString())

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
    private var backdrop: Bitmap? = null
    private var sheet = false
    private var closing by mutableStateOf(false)
    private var awaitingUnlock = false
    private val close = Runnable { dismiss() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backdrop = AssistantBackdrop.take()
        if (restrictedPanel) {
            finish()
            return
        }
        val mode = panelPrefs.getString("assistMode", "modal")
        val overLock = panelPrefs.getBoolean("assistLock", true)
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        if (mode == "app") {
            openApp(unlockFirst = locked && overLock)
            return
        }
        val url = panelPrefs.getString("assistUrl", "https://alice.yandex.ru/").orEmpty()
        if (!httpsAddress(url)) {
            notice("Проверьте HTTPS-адрес ассистента", "Check the assistant HTTPS address")
            finish()
            return
        }
        sheet = mode != "full"
        if (overLock) showOverLockScreen()
        prepareWindow()
        timeoutSeconds = panelPrefs.getInt("assistTimeout", 60).coerceIn(5, 600)
        val percent = panelPrefs.getInt("assistHeight", 55)
        val engine = PanelBrowser(this) {}
        browser = engine
        engine.setAllowedOrigins(setOf(url))
        engine.load(url)
        val theme = Options.read(getSharedPreferences("panel", 0))
        setContent {
            // The sheet's window stays transparent: the caller (or the lock screen) shows through.
            PanelTheme(theme, paintWindow = !sheet) {
                if (sheet) {
                    Sheet(engine, percent)
                } else {
                    BackHandler(onBack = ::finish)
                    Surface(Modifier.fillMaxSize()) {
                        Content(engine, Modifier.windowInsetsPadding(WindowInsets.safeDrawing))
                    }
                }
            }
        }
    }

    /**
     * Starts the chosen activity of another app. Over a locked screen Android would keep it
     * behind the keyguard, so the panel asks to unlock first and starts it once that succeeds.
     */
    private fun openApp(unlockFirst: Boolean) {
        val component = panelPrefs.getString("assistApp", null)
            ?.let(ComponentName::unflattenFromString)
        if (component == null || component.packageName == packageName) {
            notice(
                "Выберите приложение ассистента в настройках панели",
                "Choose an assistant app in panel settings"
            )
            finish()
            return
        }
        val start = {
            awaitingUnlock = false
            val intent = Intent(Intent.ACTION_MAIN).setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { startActivity(intent) }.isFailure) {
                notice(
                    "Не удалось открыть выбранную активити ассистента",
                    "Could not open the selected assistant activity"
                )
            }
            finish()
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!unlockFirst || keyguard == null) {
            start()
            return
        }
        // The request only works for an activity shown over the keyguard.
        showOverLockScreen()
        awaitingUnlock = true
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = start()

                override fun onDismissCancelled() = stopWaiting()

                override fun onDismissError() = stopWaiting()
            }
        )
    }

    private fun stopWaiting() {
        awaitingUnlock = false
        finish()
    }

    @Suppress("DEPRECATION")
    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    /** The sheet slides away first; the full-screen variant has nothing to animate. */
    private fun dismiss() {
        if (sheet) closing = true else finish()
    }

    @Suppress("DEPRECATION")
    override fun finish() {
        super.finish()
        // The sheet has already animated out, so the system transition would only add a flash.
        if (sheet && Build.VERSION.SDK_INT < 34) overridePendingTransition(0, 0)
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
        if (sheet && Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        // Without a launcher snapshot (opened by the system from another app) newer Android
        // can blur the windows behind; the panel's Android 8.1 cannot, and keeps the plain scrim.
        if (sheet && backdrop == null && Build.VERSION.SDK_INT >= 31 &&
            windowManager.isCrossWindowBlurEnabled
        ) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.also {
                it.blurBehindRadius = (32 * resources.displayMetrics.density).roundToInt()
            }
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
        BackHandler(onBack = ::dismiss)
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val image = remember { backdrop?.asImageBitmap() }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val hidden = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            // How far the sheet is pushed below its resting place; `hidden` keeps it off screen.
            var position by remember { mutableFloatStateOf(hidden) }
            var motion by remember { mutableStateOf<Job?>(null) }
            val shown = (1f - position / hidden).coerceIn(0f, 1f)
            val settle: (Float, Float, () -> Unit) -> Unit = { target, velocity, after ->
                motion?.cancel()
                motion = scope.launch {
                    val spec = if (target == 0f) {
                        spring(dampingRatio = .88f, stiffness = 380f)
                    } else {
                        tween<Float>(200, easing = FastOutLinearInEasing)
                    }
                    animate(position, target, velocity, spec) { value, _ -> position = value }
                    after()
                }
            }
            LaunchedEffect(Unit) { settle(0f, 0f) {} }
            LaunchedEffect(closing) {
                if (closing) settle(hidden, 0f) { if (!isFinishing) finish() }
            }
            val closeLabel = words("Закрыть", "Close")
            val quiet = remember { MutableInteractionSource() }
            if (image != null) {
                Image(
                    image,
                    null,
                    Modifier.fillMaxSize().graphicsLayer { alpha = shown },
                    contentScale = ContentScale.FillBounds,
                    filterQuality = FilterQuality.Low
                )
            }
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { alpha = shown }
                    .background(ComposeColor.Black.copy(alpha = if (image != null) .18f else .32f))
                    .clickable(quiet, null, onClickLabel = closeLabel, onClick = ::dismiss)
            )
            BoxWithConstraints(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
            ) {
                val grab = with(density) { GRAB.toPx() }
                val room = (constraints.maxHeight - grab).roundToInt()
                val bounds = assistantBoundsPx(0, room, percent)
                val fling = with(density) { 900.dp.toPx() }
                val drag = Modifier.draggable(
                    rememberDraggableState { delta ->
                        position = (position + delta).coerceIn(0f, hidden)
                    },
                    Orientation.Vertical,
                    onDragStarted = { motion?.cancel() },
                    onDragStopped = { velocity ->
                        if (position > bounds.height * .28f || velocity > fling) {
                            dismiss()
                        } else {
                            settle(0f, velocity) {}
                        }
                    }
                )
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .offset { IntOffset(0, position.roundToInt()) }
                ) {
                    // Invisible band above the sheet. With the thin visible strip it keeps the
                    // drag target at 48 dp without spending page height on a header.
                    Box(
                        Modifier.fillMaxWidth().height(GRAB).then(drag)
                            .clickable(quiet, null, onClickLabel = closeLabel, onClick = ::dismiss)
                    )
                    Surface(
                        Modifier.fillMaxWidth()
                            .height(with(density) { bounds.height.toDp() })
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f),
                                SHEET_SHAPE
                            ),
                        shape = SHEET_SHAPE,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .86f)
                    ) {
                        Content(engine, Modifier.fillMaxSize(), dragHandle = drag)
                    }
                }
            }
        }
    }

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
                    dismiss()
                    true
                }
                Box(
                    dragHandle.fillMaxWidth().height(HANDLE).clearAndSetSemantics {
                        contentDescription = closeLabel
                        dismiss(label = closeLabel, action = closeAction)
                        onClick(label = closeLabel, action = closeAction)
                    },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape)
                            .background(
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f)
                            )
                    )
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

    override fun onStop() {
        super.onStop()
        // A sheet pushed behind another screen (Home, another app, the stock Back handler) is
        // not coming back; keeping its page alive in the background only costs memory.
        // The unlock prompt may cover this activity while it waits for the result.
        if (!isChangingConfigurations && !isFinishing && !awaitingUnlock) finish()
    }

    override fun onDestroy() {
        timeout.removeCallbacksAndMessages(null)
        browser?.release()
        browser = null
        super.onDestroy()
    }

    companion object {
        private const val BAR_FLAGS = "panel.barFlags"
        private val HANDLE = 18.dp
        private val GRAB = 30.dp
        private val SHEET_SHAPE = RoundedCornerShape(24.dp)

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
