package com.example.sitedraft

import com.example.sitedraft.ui.canvas.*
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Footings call out their rebar on the foundation plan (Nov 28): from Job specs, through the generated footings. */
class FootingCalloutTest {
    @Test fun `rebar text`() {
        val f = DrawingElement.Symbol(symbolName = Structure.FOOTING, category = Structure.FOUNDATION, center = androidx.compose.ui.geometry.Offset.Zero,
            size = androidx.compose.ui.geometry.Size(100f, 10f), color = androidx.compose.ui.graphics.Color.Black,
            properties = mapOf(Structure.REBAR to 4f, Structure.BARS_TOP to 2f, Structure.BARS_BOT to 2f))
        assertEquals("2-#4 TOP, 2-#4 BOT. CONT.", Structure.rebarText(f))
        assertEquals("2-#5 TOP CONT.", Structure.rebarText(f.copy(properties = mapOf(Structure.REBAR to 5f, Structure.BARS_TOP to 2f))))
        assertEquals("", Structure.rebarText(f.copy(properties = emptyMap())))
    }

    @Test fun `generated footings carry the job's rebar`() {
        val st: CanvasState = Json { ignoreUnknownKeys = true }.decodeFromString(CanvasState.serializer(), File("src/desktopTest/fixtures/practice_run1.json").readText())
        val ftg = DerivedLayers.planParts(st).filter { it.symbolName == Structure.FOOTING }
        assertTrue(ftg.isNotEmpty())
        val b = st.building
        for (f in ftg.filter { it.id.contains("ftg:") }) assertEquals(b.rebarSize.toFloat(), f.properties[Structure.REBAR])
        println("FTGCALL " + Structure.rebarText(ftg.first { it.id.contains("ftg:") }))
    }
}
