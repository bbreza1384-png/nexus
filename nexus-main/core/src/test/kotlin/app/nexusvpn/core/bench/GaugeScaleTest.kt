package app.nexusvpn.core.bench

import kotlin.test.Test
import kotlin.test.assertEquals

class GaugeScaleTest {
    @Test fun endsAreClamped() {
        assertEquals(0f, GaugeScale.fraction(-3.0))
        assertEquals(1f, GaugeScale.fraction(9999.0))
    }

    @Test fun marksAreEvenlySpaced() {
        assertEquals(0.125f, GaugeScale.fraction(1.0))
        assertEquals(0.75f, GaugeScale.fraction(100.0))
    }

    @Test fun interpolatesBetweenMarks() = assertEquals(0.1875f, GaugeScale.fraction(3.0))
}
