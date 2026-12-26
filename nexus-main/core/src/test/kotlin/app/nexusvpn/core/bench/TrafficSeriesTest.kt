package app.nexusvpn.core.bench

import app.nexusvpn.core.config.CountryGuess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrafficSeriesTest {
    @Test
    fun bucketsKeepOnlyTheWindow() {
        val records = listOf(HourUsage(76, 5, 5), HourUsage(77, 1, 2), HourUsage(100, 10, 0))
        val out = TrafficSeries.buckets(records, nowHour = 100, hours = 24, points = 4)
        assertEquals(listOf(3L, 0L, 0L, 10L), out)
    }

    @Test
    fun countryFromServerName() {
        assertEquals("DE", CountryGuess.of("Germany 1"))
        assertEquals("GB", CountryGuess.of("UK | fast"))
        assertEquals("NL", CountryGuess.of("\uD83C\uDDF3\uD83C\uDDF1 server"))
        assertNull(CountryGuess.of("AZAD 2 - K50192"))
        assertNull(CountryGuess.of("make it fast"))
    }
}
