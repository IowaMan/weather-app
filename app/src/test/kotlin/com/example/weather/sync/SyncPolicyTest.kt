package com.example.weather.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPolicyTest {
    @Test fun enabledSchedulesPeriodicNetworkWorkForSupportedIntervals() {
        for (minutes in SyncPolicy.SUPPORTED_INTERVALS_MINUTES) {
            val result = SyncPolicy.decide(SyncPolicy.SyncSettings(true, minutes))
            assertEquals(SyncPolicy.Action.SCHEDULE, result.action)
            assertEquals(minutes, result.normalizedIntervalMinutes)
            assertTrue(result.requiresNetwork)
            assertTrue(result.isPeriodic)
        }
    }
    @Test fun disabledCancelsAndDoesNotRequireNetwork() {
        val result = SyncPolicy.decide(SyncPolicy.SyncSettings(false, 60))
        assertEquals(SyncPolicy.Action.CANCEL, result.action)
        assertFalse(result.requiresNetwork)
        assertFalse(result.isPeriodic)
    }
    @Test fun unsupportedIntervalsNormalizeDeterministicallyAndPersist() {
        assertEquals(15, SyncPolicy.normalizeInterval(20))
        assertEquals(30, SyncPolicy.normalizeInterval(25))
        assertEquals(180, SyncPolicy.normalizeInterval(1000))
        assertEquals(SyncPolicy.SyncSettings(true, 30), SyncPolicy.persistedSettings(SyncPolicy.SyncSettings(true, 44)))
    }
}
