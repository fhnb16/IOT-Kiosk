package ru.fhnb.iotkiosk.features

import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YandexPublicWeatherTest {
    @Test
    fun readsCurrentTemperatureAndConditionBeforeForecast() {
        val html = """
            <p class="visuallyHidden">Район, погода сейчас: Пасмурно. Сегодня без осадков.
            Температура воздуха &minus;5&deg;, ощущается как −9°.</p>
            <p>Температура воздуха +8° завтра</p>
        """.trimIndent()
        assertEquals(WeatherObservation(-5.0, "Пасмурно"), YandexPublicWeather.parse(html))
    }

    @Test
    fun ignoresChallengeAndIncompletePage() {
        assertNull(YandexPublicWeather.parse("<h1>Подтвердите, что вы не робот</h1>"))
        assertNull(YandexPublicWeather.parse("<p>В городе сегодня температура воздуха +7°.</p>"))
        assertNull(YandexPublicWeather.parse("<p>Город, погода сейчас: Ясно.</p>"))
    }

    @Test
    fun stopsReadingAtTheBoundedHtmlPrefix() {
        val html = " ".repeat(200_000) +
            "<p>Город, погода сейчас: Ясно. Температура воздуха +9°.</p>"
        assertNull(YandexPublicWeather.read(StringReader(html)))
    }
}
