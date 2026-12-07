package com.example.weather.ui.main

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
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
}
