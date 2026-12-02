package ru.fhnb.iotkiosk.features

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class WeatherSource(val title: String) {
    NONE("—"),
    OPEN_METEO("Open-Meteo"),
    OPEN_WEATHER("OpenWeather"),
    YANDEX("Яндекс Погода")
}
internal data class Place(val name: String, val lat: Double, val lon: Double)
internal data class WeatherReading(
    val celsius: Int,
    val measured: Long,
    val source: WeatherSource,
    val place: Place,
    val condition: String? = null
)

internal object Weather {
    const val INTERVAL = 30 * 60_000L
    private const val ALIAS = "iot-kiosk-weather-v1"
    fun source(ctx: Context): WeatherSource = runCatching {
        WeatherSource.valueOf(ctx.panelPrefs.getString("source", "NONE") ?: "NONE")
    }.getOrDefault(WeatherSource.NONE)

    fun place(ctx: Context): Place? {
        val p = ctx.panelPrefs
        val name = p.getString("city", null) ?: return null
        return Place(
            name,
            Double.fromBits(p.getLong("lat", 0)),
            Double.fromBits(p.getLong("lon", 0))
        )
    }

    private fun secret(create: Boolean): SecretKey {
        val vault = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = vault.getKey(ALIAS, null) as? SecretKey
        if (existing != null) return existing
        check(create)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(
                    KeyProperties.BLOCK_MODE_GCM
                ).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
        )
        return generator.generateKey()
    }

    private fun keySlot(source: WeatherSource) = "weather_secret_" + source.name
    fun hasKey(ctx: Context, source: WeatherSource) = ctx.panelPrefs.contains(keySlot(source))
    fun saveKey(ctx: Context, source: WeatherSource, key: String) {
        if (key.isBlank()) return
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret(true))
        val encrypted = Base64.encodeToString(
            cipher.iv + cipher.doFinal(key.trim().toByteArray()),
            Base64.NO_WRAP
        )
        check(ctx.panelPrefs.edit().putString(keySlot(source), encrypted).commit())
    }

    private fun readKey(ctx: Context, source: WeatherSource): String {
        val bytes = Base64.decode(
            requireNotNull(ctx.panelPrefs.getString(keySlot(source), null)),
            Base64.NO_WRAP
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret(false), GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    private fun endpoint(base: String, vararg params: Pair<String, String>): URL {
        val address = Uri.parse(base).buildUpon()
        for ((key, value) in params) address.appendQueryParameter(key, value)
        return URL(address.toString())
    }

    private fun request(url: URL): String {
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 6500
            connection.readTimeout = 6500
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}" }
            return connection.inputStream.bufferedReader().use { reader ->
                val data = CharArray(2048)
                val result = StringBuilder()
                while (true) {
                    val count = reader.read(data)
                    if (count < 0) break
                    check(result.length + count <= 96_000)
                    result.append(data, 0, count)
                }
                result.toString()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun yandex(lat: String, lon: String): WeatherObservation {
        val url = endpoint("https://yandex.ru/pogoda/ru", "lat" to lat, "lon" to lon)
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 6500
            connection.readTimeout = 6500
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "text/html")
            val status = connection.responseCode
            if (status !in 200..299 || !connection.contentType.orEmpty().startsWith("text/html")) {
                throw IOException("Yandex Weather returned HTTP $status")
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use {
                YandexPublicWeather.read(it) ?: throw IOException("Yandex Weather summary missing")
            }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun cities(
        ctx: Context,
        query: String,
        source: WeatherSource,
        enteredKey: String
    ): List<Place> = withContext(Dispatchers.IO) {
        require(query.trim().length in 2..80 && source != WeatherSource.NONE)
        val lang = ctx.panelLanguage()
        val data = if (source == WeatherSource.OPEN_WEATHER) {
            JSONArray(
                request(
                    endpoint(
                        "https://api.openweathermap.org/geo/1.0/direct",
                        "q" to query,
                        "limit" to "5",
                        "appid" to enteredKey.ifBlank { readKey(ctx, source) }
                    )
                )
            )
        } else {
            JSONObject(
                request(
                    endpoint(
                        "https://geocoding-api.open-meteo.com/v1/search",
                        "name" to query,
                        "count" to "5",
                        "language" to lang
                    )
                )
            ).optJSONArray("results") ?: JSONArray()
        }
        (0 until minOf(data.length(), 5)).map { index ->
            val item = data.getJSONObject(index)
            val city =
                item.optJSONObject("local_names")?.optString(lang)?.takeIf { it.isNotBlank() }
                    ?: item.getString("name")
            val name = listOf(
                city,
                item.optString("admin1", item.optString("state")),
                item.optString("country")
            )
                .filter(String::isNotBlank).distinct().joinToString(", ").take(160)
            Place(
                name,
                item.optDouble("latitude", item.optDouble("lat")),
                item.optDouble("longitude", item.optDouble("lon"))
            )
        }.filter { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
    }

    private fun identity(source: WeatherSource, place: Place) =
        "${source.name}/${place.lat}/${place.lon}"
    fun cached(ctx: Context): WeatherReading? {
        val source = source(ctx)
        val place = place(ctx) ?: return null
        val p = ctx.panelPrefs
        if (source == WeatherSource.NONE ||
            p.getString("readingId", "") != identity(source, place)
        ) {
            return null
        }
        return WeatherReading(
            p.getInt("temperature", 0),
            p.getLong("weatherTime", 0),
            source,
            place,
            p.getString("weatherCondition", null)
        )
    }

    suspend fun fetch(ctx: Context): WeatherReading = withContext(Dispatchers.IO) {
        val provider = source(ctx)
        val location = requireNotNull(place(ctx))
        val lat = location.lat.toString()
        val lon = location.lon.toString()
        val key = identity(provider, location)
        val now = System.currentTimeMillis()
        val p = ctx.panelPrefs
        // Persist attempt time too, so reconnecting or restarting a saver cannot consume the quota.
        if (p.getString("attemptId", null) == key &&
            now - p.getLong("attemptTime", 0) in 0 until INTERVAL
        ) {
            return@withContext requireNotNull(cached(ctx))
        }
        p.edit().putString("attemptId", key).putLong("attemptTime", now).apply()
        val observation = when (provider) {
            WeatherSource.NONE -> error("Weather disabled")

            WeatherSource.OPEN_METEO -> {
                val url = endpoint(
                    "https://api.open-meteo.com/v1/forecast",
                    "latitude" to lat,
                    "longitude" to lon,
                    "current" to "temperature_2m"
                )
                val current = JSONObject(request(url)).getJSONObject("current")
                WeatherObservation(current.getDouble("temperature_2m"))
            }

            WeatherSource.OPEN_WEATHER -> {
                val url = endpoint(
                    "https://api.openweathermap.org/data/2.5/weather",
                    "lat" to lat,
                    "lon" to lon,
                    "units" to "metric",
                    "lang" to ctx.panelLanguage(),
                    "appid" to readKey(ctx, provider)
                )
                val data = JSONObject(request(url))
                WeatherObservation(
                    data.getJSONObject("main").getDouble("temp"),
                    data.optJSONArray("weather")?.optJSONObject(0)?.optString("description")
                        ?.takeIf(String::isNotBlank)?.take(80)
                )
            }

            WeatherSource.YANDEX -> try {
                yandex(lat, lon)
            } catch (error: IOException) {
                val previous = cached(ctx)?.takeIf { it.source == provider && it.place == location }
                return@withContext previous ?: throw error
            }
        }
        val celsius = observation.temperature.roundToInt()
        val result = WeatherReading(celsius, now, provider, location, observation.condition)
        if (provider == source(ctx) && location == place(ctx)) {
            p.edit().putString(
                "readingId",
                key
            ).putInt("temperature", celsius).putLong("weatherTime", now)
                .putString("weatherCondition", observation.condition).apply()
        }
        result
    }
}
