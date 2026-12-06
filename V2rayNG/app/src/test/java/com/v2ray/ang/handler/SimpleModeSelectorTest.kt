package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SimpleModeSelectorTest {

    @Test
    fun `russian servers are detected`() {
        assertTrue(SimpleModeSelector.isRussian("Moscow VLESS", "example.com"))
        assertTrue(SimpleModeSelector.isRussian("Москва 1", ""))
        assertTrue(SimpleModeSelector.isRussian("Server \uD83C\uDDF7\uD83C\uDDFA", ""))
        assertTrue(SimpleModeSelector.isRussian("node", "srv.example.ru"))
    }

    @Test
    fun `frankfurt is not russian`() {
        assertEquals(
            SimpleModeSelector.REGION_DE,
            SimpleModeSelector.detectRegion("Frankfurt 12", "de.example.com")
        )
    }

    @Test
    fun `auto excludes russia and prefers baltics`() {
        val servers = listOf(
            SimpleServerSnapshot("ru", "Moscow 1", "", 120L),
            SimpleServerSnapshot("de", "Frankfurt 1", "", 100L),
            SimpleServerSnapshot("lv", "Riga 1", "", 200L)
        )
        val best = SimpleModeSelector.pickBest(servers, "AUTO")
        assertEquals("lv", best?.guid)
    }

    @Test
    fun `manual region keeps only that region`() {
        val servers = listOf(
            SimpleServerSnapshot("de1", "Frankfurt 1", "", 100L),
            SimpleServerSnapshot("lv1", "Riga 1", "", 50L)
        )
        assertEquals("de1", SimpleModeSelector.pickBest(servers, "DE")?.guid)
        assertNull(SimpleModeSelector.pickBest(servers, "RU"))
    }

    @Test
    fun `no usable ping returns null`() {
        val servers = listOf(
            SimpleServerSnapshot("a", "Riga 1", "", 0L),
            SimpleServerSnapshot("b", "Riga 2", "", -1L)
        )
        assertNull(SimpleModeSelector.pickBest(servers, "AUTO"))
    }

    @Test
    fun `topN returns priority ordered best first`() {
        val servers = listOf(
            SimpleServerSnapshot("de", "Frankfurt 1", "", 100L),
            SimpleServerSnapshot("ru", "Moscow 1", "", 50L),
            SimpleServerSnapshot("lv", "Riga 1", "", 200L),
            SimpleServerSnapshot("dead", "Riga 2", "", -1L),
            SimpleServerSnapshot("zero", "Riga 3", "", 0L)
        )
        val top = SimpleModeSelector.topN(servers, "AUTO", 2)
        assertEquals(listOf("lv", "de"), top.map { it.guid })
    }

    @Test
    fun `topN manual region ignores priority`() {
        val servers = listOf(
            SimpleServerSnapshot("lv", "Riga 1", "", 50L),
            SimpleServerSnapshot("de1", "Frankfurt 1", "", 300L),
            SimpleServerSnapshot("de2", "Berlin 2", "", 100L)
        )
        val top = SimpleModeSelector.topN(servers, "DE", 5)
        assertEquals(listOf("de2", "de1"), top.map { it.guid })
    }

    @Test
    fun `quality thresholds`() {
        assertEquals(SimpleModeSelector.Quality.EXCELLENT, SimpleModeSelector.qualityFor(120, true))
        assertEquals(SimpleModeSelector.Quality.GOOD, SimpleModeSelector.qualityFor(500, true))
        assertEquals(SimpleModeSelector.Quality.MEDIUM, SimpleModeSelector.qualityFor(1000, true))
        assertEquals(SimpleModeSelector.Quality.POOR, SimpleModeSelector.qualityFor(3000, true))
        assertEquals(SimpleModeSelector.Quality.NONE, SimpleModeSelector.qualityFor(200, false))
    }
}
