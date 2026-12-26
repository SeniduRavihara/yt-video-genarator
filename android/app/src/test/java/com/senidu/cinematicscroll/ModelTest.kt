package com.senidu.cinematicscroll

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {
    @Test fun `story starts below the frame and ends above it`() {
        val frames = frameCount(1000f, 1280f, 100f)
        assertEquals(684, frames) // 22.8 seconds
        assertEquals(-1280f, scrollTop(0, 1280, 100f), 0f)
        assertEquals(1000f, scrollTop(frames, 1280, 100f), 0.01f)
    }

    @Test fun `both qualities last equally long`() {
        val (small, large) = Quality.entries.map { frameCount(1000f * it.scale, it.height.toFloat(), 90f * it.scale) }
        assertTrue(kotlin.math.abs(small - large) <= 1)
    }

    @Test fun `frame times are exact and always increase`() {
        assertEquals(1_000_000_000L, frameTimeNanos(30))
        assertEquals(3_600_000_000_000L, frameTimeNanos(108_000))
    }

    @Test fun `only visible tiles are drawn`() {
        assertTrue(visibleTiles(-1280f, 1280, 1024, 3000).isEmpty())
        assertEquals(0..0, visibleTiles(-1279f, 1280, 1024, 3000))
        assertEquals(0..1, visibleTiles(0f, 1280, 1024, 3000))
        assertEquals(0..2, visibleTiles(1023.5f, 1280, 1024, 3000))
        assertEquals(1..2, visibleTiles(1024f, 1280, 1024, 3000))
        assertEquals(2..2, visibleTiles(2999f, 1280, 1024, 3000))
        assertTrue(visibleTiles(3000f, 1280, 1024, 3000).isEmpty())
    }

    @Test fun `high sample rates are reduced and extra channels dropped`() {
        assertEquals(listOf(1, 1, 2, 2, 4), listOf(44_100, 48_000, 88_200, 96_000, 192_000).map(::rateDivider))
        assertArrayEquals(shortArrayOf(20, 200), reduceSamples(shortArrayOf(10, 100, 7, 30, 300, 7), 3, 2, 2))
        val same = shortArrayOf(1, 2)
        assertTrue(reduceSamples(same, 2, 2, 1) === same)
    }

    @Test fun `times are readable`() {
        assertEquals("0:05", formatTime(5))
        assertEquals("12:30", formatTime(750))
    }
}
