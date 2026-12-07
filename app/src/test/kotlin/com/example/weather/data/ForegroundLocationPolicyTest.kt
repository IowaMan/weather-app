package com.example.weather.data

import org.junit.Assert.*
import org.junit.Test

class ForegroundLocationPolicyTest {
    @Test fun acceptsApproximateButValidRecentFix() {
        assertTrue(ForegroundLocationPolicy.isReasonable(41.6, -93.6, 8000f, 120000L))
    }
    @Test fun rejectsInvalidCoordinatesAccuracyAndAge() {
        assertFalse(ForegroundLocationPolicy.isReasonable(Double.NaN, 0.0, 10f, 0))
        assertFalse(ForegroundLocationPolicy.isReasonable(91.0, 0.0, 10f, 0))
        assertFalse(ForegroundLocationPolicy.isReasonable(0.0, 181.0, 10f, 0))
        assertFalse(ForegroundLocationPolicy.isReasonable(0.0, 0.0, Float.POSITIVE_INFINITY, 0))
        assertFalse(ForegroundLocationPolicy.isReasonable(0.0, 0.0, 0f, 0))
        assertFalse(ForegroundLocationPolicy.isReasonable(0.0, 0.0, 50001f, 0))
        assertFalse(ForegroundLocationPolicy.isReasonable(0.0, 0.0, 10f, -1))
        assertFalse(ForegroundLocationPolicy.isReasonable(0.0, 0.0, 10f, 120001))
    }
    @Test fun rejectsStaleOrBackgroundRequestResults() {
        assertTrue(ForegroundLocationPolicy.canApplyResult(2, 2, true))
        assertFalse(ForegroundLocationPolicy.canApplyResult(1, 2, true))
        assertFalse(ForegroundLocationPolicy.canApplyResult(2, 2, false))
    }
}
