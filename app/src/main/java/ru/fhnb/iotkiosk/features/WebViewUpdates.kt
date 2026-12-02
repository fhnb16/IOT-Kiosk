package ru.fhnb.iotkiosk.features

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.fhnb.iotkiosk.BuildConfig
import ru.fhnb.iotkiosk.LauncherActivity

private const val PLAY = "com.android.vending"
private const val FDROID = "org.fdroid.fdroid"
private val sonoffPackages = listOf("com.eWeLinkNSPro.dev", "com.eWeLinkControlPanel")
private data class ProviderDetails(
    val pkg: String,
    val version: String,
    val installer: String?,
    val system: Boolean,
    val store: Intent?,
    val sonoffPresent: Boolean,
    val sonoff: Intent?
)

@Suppress("DEPRECATION")
private fun providerDetails(c: Context): ProviderDetails? {
    val pm = c.packageManager
    val current = WebView.getCurrentWebViewPackage() ?: return null
    val pkg = current.packageName
    val installer = runCatching {
        if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            pm.getInstallerPackageName(pkg)
        }
    }.getOrNull()
    val googleProvider = pkg == "com.android.chrome" || pkg == "com.google.android.webview" ||
        pkg.startsWith("com.google.android.webview.") ||
        pkg in setOf("com.chrome.beta", "com.chrome.dev", "com.chrome.canary")
    val market = when {
        installer == FDROID -> FDROID
        installer == PLAY || googleProvider -> PLAY
        else -> null
    }
    val details = market?.let {
        Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=" + Uri.encode(pkg))
        ).setPackage(it)
    }?.takeIf { it.resolveActivity(pm) != null }
    val oem = sonoffPackages.filter { runCatching { pm.getPackageInfo(it, 0) }.isSuccess }
    val entry = oem.firstNotNullOfOrNull(pm::getLaunchIntentForPackage)
    val system = ((current.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0
    return ProviderDetails(
        pkg,
        current.versionName.orEmpty(),
        installer,
        system,
        details,
        oem.isNotEmpty(),
        entry
    )
}

@Composable
internal fun WebViewUpdates(a: LauncherActivity) {
    val info by produceState<ProviderDetails?>(null, a) {
        value = withContext(Dispatchers.IO) { runCatching { providerDetails(a) }.getOrNull() }
    }
    fun tr(ru: String, en: String) = a.words(ru, en)
    fun open(intent: Intent) {
        if (!a.restrictedPanel) {
            runCatching { a.startActivity(intent) }
                .onFailure { a.notice("Экран недоступен", "Screen unavailable") }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            tr("Системный WebView", "System WebView"),
            style = MaterialTheme.typography.titleMedium
        )
        val provider = info
        if (provider == null) {
            Text(
                tr(
                    "Android не сообщил активного провайдера",
                    "Android did not report an active provider"
                )
            )
            return@Column
        }
        Text(provider.pkg + " · " + provider.version)
        val source =
            provider.installer ?: if (provider.system) {
                tr("Системный пакет", "System package")
            } else {
                tr("Не указан", "Not recorded")
            }
        Text(tr("Установщик", "Installer") + " · " + source)
        if (BuildConfig.FLAVOR == "gecko") {
            Text(
                tr(
                    "Киоск использует встроенный GeckoView. Его версия меняется с APK IOT Kiosk.",
                    "This kiosk uses bundled GeckoView. Its version changes with the IOT Kiosk APK."
                )
            )
        }
        val store = provider.store
        if (store != null) {
            val fdroid = store.`package` == FDROID
            Text(
                if (fdroid) {
                    tr(
                        "В меню карточки пакета выберите «Игнорировать все обновления».",
                        "In the package menu select Ignore all updates."
                    )
                } else {
                    tr(
                        "В меню карточки пакета снимите отметку «Автообновление».",
                        "Open the package menu and turn off Enable auto update."
                    )
                }
            )
            OutlinedButton(onClick = { open(store) }) {
                Text(
                    if (fdroid) {
                        tr(
                            "Открыть в F-Droid",
                            "Open in F-Droid"
                        )
                    } else {
                        tr("Открыть в Google Play", "Open in Google Play")
                    }
                )
            }
        }
        if (provider.sonoffPresent) {
            Text(
                tr(
                    "В штатной шторке SONOFF откройте Settings → About → Block Firmware Updates. " +
                        "Переключатель останавливает автопроверку и загрузку всей прошивки.",
                    "In the SONOFF panel shade, open Settings → About → Block Firmware Updates. " +
                        "This stops automatic checks and downloads for the entire firmware."
                )
            )
            provider.sonoff?.let { vendor ->
                OutlinedButton(onClick = {
                    open(vendor)
                }) { Text(tr("Открыть SONOFF", "Open SONOFF")) }
            }
        }
        if (store == null) {
            Text(
                tr(
                    "Android не предоставляет киоску отдельную блокировку обновлений этого пакета.",
                    "Android does not give the kiosk a per-package update block for this provider."
                )
            )
        }
        val settings =
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", provider.pkg, null)
            )
        OutlinedButton(onClick = {
            open(settings)
        }) { Text(tr("Сведения о пакете", "Package details")) }
    }
}
