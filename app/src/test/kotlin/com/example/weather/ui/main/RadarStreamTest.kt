package com.example.weather.ui.main

import com.example.weather.data.NwsRadarImage
import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class RadarStreamTest {
    @Test fun acceptsDataAtLimit() {
        val data = ByteArray(10000) { (it % 256).toByte() }
        assertArrayEquals(data, readBounded(ByteArrayInputStream(data), data.size))
    }

    @Test fun rejectsDataAboveLimit() {
        assertThrows(IllegalStateException::class.java) {
            readBounded(ByteArrayInputStream(ByteArray(10001)), 10000)
        }
    }

    @Test fun radarSliderMapsOldestToLeftAndLatestToRight() {
        assertEquals(9, radarSliderPosFromFrame(0))
        assertEquals(0, radarSliderPosFromFrame(9))
        assertEquals(0, radarFrameFromSliderPos(9))
        assertEquals(9, radarFrameFromSliderPos(0))
        for (frame in 0..9) {
            assertEquals(frame, radarFrameFromSliderPos(radarSliderPosFromFrame(frame)))
        }
        // Clamping out-of-range inputs safely
        assertEquals(9, radarSliderPosFromFrame(-3))
        assertEquals(0, radarSliderPosFromFrame(42))
        assertEquals(0, radarFrameFromSliderPos(42))
        assertEquals(9, radarFrameFromSliderPos(-2))
    }

    @Test fun radarFrameBadgeLabelsFormatCleanly() {
        assertEquals("Latest", radarFrameBadgeLabel(0))
        assertEquals("9/10", radarFrameBadgeLabel(1))
        assertEquals("1/10", radarFrameBadgeLabel(9))
    }

    @Test fun radarControllerCachesFramesAndEvictsOnRetry() {
        val controller = RadarUiController()
        val imgLatest = NwsRadarImage(byteArrayOf(1, 2, 3), 1000L, "KDMX", "UPPERMISSVLY")
        val imgOlder = NwsRadarImage(byteArrayOf(4, 5, 6), 2000L, "KDMX", "UPPERMISSVLY")

        controller.cacheAndShow(0, imgLatest)
        assertSame(imgLatest, controller.data)
        assertSame(imgLatest, controller.cachedFrame(0))

        controller.selectFrame(4)
        assertEquals(4, controller.frame)
        controller.cacheAndShow(4, imgOlder)
        assertSame(imgOlder, controller.data)

        // Switching back to cached frame 0 immediately restores cached image
        controller.selectFrame(0)
        assertEquals(0, controller.frame)
        assertSame(imgLatest, controller.data)

        // Previewing cached frame 4 updates displayed image without mutating committed frame
        controller.previewCachedFrame(4)
        assertEquals(0, controller.frame)
        assertSame(imgOlder, controller.data)

        // Retry evicts current frame cache and increments retryCounter
        controller.retry()
        assertNull(controller.cachedFrame(0))
        assertEquals(1, controller.retryCounter)
        assertSame(imgOlder, controller.cachedFrame(4))
    }
}
