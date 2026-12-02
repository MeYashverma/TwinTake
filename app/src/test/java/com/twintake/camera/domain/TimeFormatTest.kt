package com.twintake.camera.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeFormatTest {

    @Test
    fun timerUnderAnHour() {
        assertEquals("0:00", TimeFormat.timer(0))
        assertEquals("0:09", TimeFormat.timer(9))
        assertEquals("1:05", TimeFormat.timer(65))
        assertEquals("59:59", TimeFormat.timer(3599))
    }

    @Test
    fun timerOverAnHour() {
        assertEquals("1:00:00", TimeFormat.timer(3600))
        assertEquals("2:03:04", TimeFormat.timer(7384))
    }

    @Test
    fun negativeClamped() {
        assertEquals("0:00", TimeFormat.timer(-5))
    }

    @Test
    fun storageDuration() {
        assertEquals("5h 54 min", TimeFormat.storageDuration(5 * 3600 + 54 * 60))
        assertEquals("48 min", TimeFormat.storageDuration(48 * 60))
        assertEquals("<1 min", TimeFormat.storageDuration(30))
        assertEquals("<1 min", TimeFormat.storageDuration(0))
        assertEquals("1h 0 min", TimeFormat.storageDuration(3600))
    }

    @Test
    fun scrubTenths() {
        assertEquals("0:00.0", TimeFormat.scrub(0))
        assertEquals("0:01.5", TimeFormat.scrub(1_500_000))
        assertEquals("1:02.3", TimeFormat.scrub(62_300_000))
    }
}
