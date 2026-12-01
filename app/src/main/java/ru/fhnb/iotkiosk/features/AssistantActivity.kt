package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import ru.fhnb.iotkiosk.web.PanelBrowser

class AssistantActivity : Activity() {
    private val timeout = Handler(Looper.getMainLooper())
    private var browser: PanelBrowser? = null
    private var timeoutSeconds = 60
    private val close = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        val mode = panelPrefs.getString("assistMode", "modal")
        val modal = mode == "modal"
        setTheme(
            if (modal) {
                android.R.style.Theme_Material_Dialog_NoActionBar
            } else {
                android.R.style.Theme_Material_NoActionBar
            }
        )
        super.onCreate(savedInstanceState)
        if (restrictedPanel) {
            finish()
            return
        }
        if (mode == "app") {
            val component = panelPrefs.getString(
                "assistApp",
                null
            )?.let(ComponentName::unflattenFromString)
            if (component == null || component.packageName == packageName ||
                runCatching {
                    startActivity(Intent.makeMainActivity(component))
                    true
                }.getOrDefault(false) ==
                false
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
        timeoutSeconds = panelPrefs.getInt("assistTimeout", 60).coerceIn(5, 600)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xff212523.toInt())
                cornerRadius = if (modal) dp(20).toFloat() else 0f
            }
            clipToOutline = true
        }
        val bar = FrameLayout(this)
        val handle = View(this).apply {
            background =
                GradientDrawable().apply {
                    setColor(0xffb7bfbb.toInt())
                    cornerRadius =
                        dp(2).toFloat()
                }
        }
        bar.addView(handle, FrameLayout.LayoutParams(dp(56), dp(4), Gravity.CENTER))
        val closeButton = TextView(this).apply {
            text = "×"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = words("Закрыть", "Close")
            setOnClickListener { finish() }
        }
        bar.addView(closeButton, FrameLayout.LayoutParams(dp(48), -1, Gravity.END))
        var y = 0f
        var x = 0f
        bar.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x = e.rawX
                    y = e.rawY
                }

                MotionEvent.ACTION_UP -> if (e.rawY - y > dp(28) &&
                    e.rawY - y > abs(e.rawX - x)
                ) {
                    finish()
                }
            }
            true
        }
        wrap.addView(bar, LinearLayout.LayoutParams(-1, dp(48)))
        val engine = PanelBrowser(this) {}
        browser = engine
        engine.setAllowedOrigins(setOf(url))
        wrap.addView(engine.view, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(wrap)
        if (modal) {
            val fraction = panelPrefs.getInt("assistHeight", 55).coerceIn(30, 90) / 100f
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setGravity(Gravity.BOTTOM)
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(.55f)
            @Suppress("DEPRECATION")
            val height = if (Build.VERSION.SDK_INT >=
                30
            ) {
                windowManager.currentWindowMetrics.bounds.height()
            } else {
                resources.displayMetrics.heightPixels
            }
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, (height * fraction).toInt())
            setFinishOnTouchOutside(true)
        }
        engine.load(url)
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
        browser =
            null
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
