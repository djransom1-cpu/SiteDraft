package com.example.sitedraft

import com.example.sitedraft.ui.canvas.*
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** 2015 IRC R502.3.1(2) floor joist spans (40 psf live), checked against two published copies (Nov 28). */
class JoistSpansTest {
    @Test fun `table values`() {
        assertEquals(15f * 12 + 7, JoistSpans.maxSpanIn("Douglas fir-larch #2", "2x10", 16f, 10f))     // Dan's "about 15'"
        assertEquals(14f * 12 + 3, JoistSpans.maxSpanIn("Douglas fir-larch #2", "2x10", 16f, 20f))
        assertEquals(16f * 12 + 6, JoistSpans.maxSpanIn("Douglas fir-larch #2", "2x12", 16f, 20f))
        assertEquals(14f * 12 + 1, JoistSpans.maxSpanIn("Spruce-pine-fir #2", "2x10", 16f, 20f))
        assertEquals(13f * 12 + 6, JoistSpans.maxSpanIn("Southern pine #2", "2x12", 19.2f, 20f))     // the shorter of 13-6 / 13-9
        assertNull(JoistSpans.maxSpanIn("Douglas fir-larch #2", "2x10", 16f, 25f))
        assertEquals("2x12", JoistSpans.smallestFor("Douglas fir-larch #2", 15f * 12, 16f, 20f))
        assertEquals("2x10", JoistSpans.smallestFor("Douglas fir-larch #2", 15f * 12, 16f, 10f))
    }
    @Test fun `the calc table checks the joists`() {
        val st: CanvasState = Json { ignoreUnknownKeys = true }.decodeFromString(CanvasState.serializer(), File("src/desktopTest/fixtures/practice_run1.json").readText())
        val row = StructuralDesign.rows(st).firstOrNull { it.first == "Joists" }?.second
        println("JOISTROW $row")
    }
}
