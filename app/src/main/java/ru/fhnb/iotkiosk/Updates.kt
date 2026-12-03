package ru.fhnb.iotkiosk

import android.app.Activity
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.words

internal data class PackageAsset(
    val file: String,
    val size: Long,
    val sha: String,
    val link: String
)
internal data class Release(
    val name: String,
    val code: Long,
    val asset: PackageAsset,
    val signer: String,
    val changelog: String
)

internal object Updates {
    private const val MAX = 384L * 1024 * 1024
    private val hashPattern = Regex("[0-9a-f]{64}")
    private val filePattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,180}\\.apk")
    private val tagVersion = Regex("[0-9]+(?:\\.[0-9]+){2,3}")
    private val transferLock = Any()

    fun select(
        meta: JSONObject,
        flavor: String,
        abis: List<String>,
        links: Map<String, String>
    ): Release {
        require(meta.getInt("schema") == 1 && meta.getString("channel") == "stable")
        val version = meta.getString("versionName")
        val code = meta.getLong("versionCode")
        val signer = meta.getString("signerSha256").replace(":", "").lowercase(Locale.ROOT)
        require(
            tagVersion.matches(version) && code in 1..Int.MAX_VALUE.toLong() &&
                hashPattern.matches(signer)
        )
        val assets = meta.getJSONArray("assets")
        require(assets.length() in 1..64)
        val offered = (0 until assets.length()).map(assets::getJSONObject).filter {
            it.getString("flavor") ==
                flavor
        }
        require(
            offered.distinctBy {
                it.getString("abi")
            }.size == offered.size
        ) { "Ambiguous APK metadata" }
        val choice =
            (abis + "universal").firstNotNullOfOrNull { abi ->
                offered.find {
                    it.getString("abi") ==
                        abi
                }
            }
                ?: error("No compatible APK")
        val size = choice.getLong("size")
        val sha = choice.getString("sha256").lowercase(Locale.ROOT)
        val name = choice.getString("file")
        require(size in 1..MAX && hashPattern.matches(sha) && filePattern.matches(name))
        return Release(
            version,
            code,
            PackageAsset(name, size, sha, links.getValue(name)),
            signer,
            meta.optString("changelog", "").take(16_384)
        )
    }

    internal fun manifestName(
        primarySigner: String,
        installed: Set<String>,
        flavor: String
    ): String {
        val signer = requireNotNull(installed.singleOrNull()) { "Expected one installed signer" }
        require(hashPattern.matches(signer))
        return if (primarySigner.replace(":", "").equals(signer, ignoreCase = true)) {
            "update.json"
        } else {
            "update-$signer-$flavor.json"
        }
    }

    @Synchronized
    fun check(context: Context, schedule: Boolean = true): Release? {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val repository = BuildConfig.UPDATE_REPOSITORY
        val latest = UpdateHttp.json(
            dir,
            "latest",
            "https://api.github.com/repos/$repository/releases/latest"
        )
        require(!latest.getBoolean("draft") && !latest.getBoolean("prerelease"))
        val tag = latest.getString("tag_name")
        require(tag.startsWith("v") && tagVersion.matches(tag.removePrefix("v")))
        val list = latest.getJSONArray("assets")
        val links = (0 until list.length()).map(list::getJSONObject)
            .associate { it.getString("name") to it.getString("browser_download_url") }
        val root = "https://github.com/$repository/releases/download/$tag/"
        require(links.getValue("update.json") == root + "update.json")
        val primary = UpdateHttp.json(dir, "manifest", links.getValue("update.json"))
        require(primary.getInt("schema") == 1 && primary.getString("channel") == "stable")
        require(tag == "v${primary.getString("versionName")}")
        val code = primary.getLong("versionCode")
        require(code in 1..Int.MAX_VALUE.toLong())
        if (code <= BuildConfig.VERSION_CODE) {
            if (schedule) UpdateSchedule.discovered(context, null)
            return null
        }
        val installed = installedSigners(context)
        val name = manifestName(primary.getString("signerSha256"), installed, BuildConfig.FLAVOR)
        if (name !in links) {
            if (schedule) UpdateSchedule.discovered(context, null)
            throw IllegalStateException(
                context.words(
                    "В релизе $tag нет APK с подписью этой установки. Нужен $name.",
                    "Release $tag has no APK signed for this installation. It needs $name."
                )
            )
        }
        require(links.getValue(name) == root + name)
        val meta = if (name ==
            "update.json"
        ) {
            primary
        } else {
            UpdateHttp.json(dir, "panel", root + name)
        }
        require(meta.getInt("minSdk") <= Build.VERSION.SDK_INT) {
            context.words("Требуется более новый Android", "Requires a newer Android version")
        }
        val release = select(meta, BuildConfig.FLAVOR, Build.SUPPORTED_ABIS.toList(), links)
        require(installed == setOf(release.signer)) { signatureMessage(context) }
        require(
            release.code == primary.getLong("versionCode") &&
                release.name == primary.getString("versionName")
        )
        require(tag == "v${release.name}" && release.asset.link == root + release.asset.file)
        return release.also {
            if (schedule) UpdateSchedule.discovered(context, it)
        }
    }

    fun download(context: Context, release: Release): File = synchronized(transferLock) {
        val root = File(context.cacheDir, "updates")
        val partials = File(root, "partial").apply { mkdirs() }
        val complete = File(root, "verified").apply { mkdirs() }
        val asset = release.asset
        val part = File(partials, "${asset.sha}.part.apk")
        val ready = File(complete, "${asset.sha}.apk")
        val installed = installedSigners(context)
        require(installed == setOf(release.signer)) { signatureMessage(context) }
        partials.listFiles()?.filter { it.isFile && it != part }?.forEach { it.delete() }
        if (ready.isFile) {
            try {
                verify(context, ready, release, installed)
                return@synchronized ready
            } catch (rejected: IllegalArgumentException) {
                ready.delete()
                throw rejected
            }
        }
        try {
            if (part.length() > asset.size) require(part.delete())
            if (part.length() < asset.size) {
                val free = partials.usableSpace
                require(free == 0L || free > asset.size - part.length() + 4 * 1024 * 1024) {
                    context.words("Недостаточно места для APK", "Insufficient space for APK")
                }
                if (!receive(part, asset)) {
                    require(part.delete() || !part.exists())
                    require(receive(part, asset))
                }
            }
            verify(context, part, release, installed)
            Files.move(part.toPath(), ready.toPath(), StandardCopyOption.REPLACE_EXISTING)
            complete.listFiles()?.filter { it.isFile && it != ready }?.forEach { it.delete() }
            ready
        } catch (rejected: IllegalArgumentException) {
            part.delete()
            throw rejected
        }
    }

    private fun receive(part: File, asset: PackageAsset): Boolean {
        val offset = part.length()
        val headers = if (offset > 0) mapOf("Range" to "bytes=$offset-") else emptyMap()
        return UpdateHttp.open(asset.link, headers) { response ->
            if (response.responseCode == 416 && offset > 0) return@open false
            val start = transferOffset(
                response.responseCode,
                offset,
                asset.size,
                response.getHeaderField("Content-Range"),
                response.contentLengthLong
            )
            response.inputStream.use { input ->
                FileOutputStream(part, start > 0).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var written = start
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(count.toLong() <= asset.size - written) {
                            "APK exceeds stated size"
                        }
                        output.write(buffer, 0, count)
                        written += count
                    }
                    if (written != asset.size) throw EOFException("Incomplete APK")
                }
            }
            true
        }
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { source ->
            val block = ByteArray(64 * 1024)
            while (true) {
                val count = source.read(block)
                if (count < 0) break
                digest.update(block, 0, count)
            }
        }
        return digest.digest().hex()
    }

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int = if (Build.VERSION.SDK_INT >=
        28
    ) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        PackageManager.GET_SIGNATURES
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val certs = if (Build.VERSION.SDK_INT >=
            28
        ) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        }
        return certs.orEmpty().map {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex()
        }.toSet()
    }

    private fun installedSigners(context: Context): Set<String> =
        signers(context.packageManager.getPackageInfo(context.packageName, signingFlags()))

    private fun signatureMessage(context: Context): String = context.words(
        "Подпись APK отличается. Установка остановлена.",
        "APK signature differs. Installation stopped."
    )

    @Suppress("DEPRECATION")
    internal fun checkArchive(context: Context, file: File, installed: Set<String>): PackageInfo {
        val archive =
            requireNotNull(
                context.packageManager.getPackageArchiveInfo(file.path, signingFlags())
            ) {
                context.words("Не удалось прочитать подпись APK", "Unable to verify APK signature")
            }
        require(archive.packageName == context.packageName) {
            context.words("Другой пакет приложения", "Unexpected application ID")
        }
        require(installed.isNotEmpty() && signers(archive) == installed) {
            signatureMessage(context)
        }
        require(versionOf(archive) > BuildConfig.VERSION_CODE) {
            context.words("Требуется более новая версия", "Update must be newer")
        }
        return archive
    }

    @Suppress("DEPRECATION")
    private fun versionOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    private fun verify(context: Context, file: File, release: Release, installed: Set<String>) {
        require(file.length() == release.asset.size && hash(file) == release.asset.sha) {
            context.words("Контрольная сумма APK отличается", "APK checksum mismatch")
        }
        val archive = checkArchive(context, file, installed)
        require(versionOf(archive) == release.code && archive.versionName == release.name) {
            "APK version mismatch"
        }
    }

    fun installScheduled(context: Context, release: Release, due: () -> Boolean): Boolean =
        synchronized(transferLock) {
            if (!due()) return@synchronized false
            val apk = download(context, release)
            due() && OwnerInstall.submit(context, apk, release.asset.sha, due)
        }

    suspend fun install(activity: Activity, apk: File) {
        val interactive = withContext(Dispatchers.IO) {
            synchronized(transferLock) {
                val dir = File(activity.cacheDir, "updates/verified").canonicalFile
                require(apk.canonicalFile.parentFile == dir && apk.isFile && apk.length() in 1..MAX)
                val digest = apk.name.removeSuffix(".apk")
                require(hashPattern.matches(digest) && hash(apk) == digest) {
                    "APK checksum mismatch"
                }
                checkArchive(activity, apk, installedSigners(activity))
                !OwnerInstall.submit(activity, apk, digest)
            }
        }
        if (interactive) withContext(Dispatchers.Main) { OwnerInstall.interactive(activity, apk) }
    }
}

internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
