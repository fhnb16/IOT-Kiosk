package ru.fhnb.iotkiosk

import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateGuardDeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun fileProviderExposesOnlyCompletedAssets() {
        val authority = "${context.packageName}.updates"
        val verified = File(context.cacheDir, "updates/verified/test.apk")
        val partial = File(context.cacheDir, "updates/partial/test.part.apk")
        assertNotNull(FileProvider.getUriForFile(context, authority, verified))
        assertThrows(IllegalArgumentException::class.java) {
            FileProvider.getUriForFile(context, authority, partial)
        }
    }

    @Test
    fun platformParsedApkCannotPassWithWrongCertificate() {
        val installedApk = File(context.applicationInfo.sourceDir)
        val error = assertThrows(IllegalArgumentException::class.java) {
            Updates.checkArchive(context, installedApk, setOf("00".repeat(32)))
        }
        org.junit.Assert.assertTrue(
            error.message.orEmpty().let {
                it.contains("signature", true) ||
                    it.contains("Подпись")
            }
        )
    }
}
