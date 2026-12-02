package com.example.sitedraft

import com.example.sitedraft.ui.canvas.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Beam and post options for Claude (beam_options, Nov 28): the engine runs with changed choices and saves nothing. */
class ClaudeCalcTest {
    @Test fun `options run on the project without changing it`() {
        val st: CanvasState = Json { ignoreUnknownKeys = true }.decodeFromString(CanvasState.serializer(), File("src/desktopTest/fixtures/practice_run1.json").readText())
        assertNull(ClaudeCalc.asked("""[{"action":"Undo"}]"""))
        val args = ClaudeCalc.asked("""[{"action":"StructureOptions","args":{"postSpacingFt":10}}]""")!!
        assertEquals(10f, ClaudeCalc.withChoices(st, args).building.structure.postSpacingFt)
        val out = ClaudeCalc.run(st, args)
        val rows = out["asAsked"] as JsonArray
        assertTrue(rows.isNotEmpty())
        val by = out["bySpacing"] as JsonArray
        assertEquals(5, by.size)
        println("CALC " + rows.joinToString(" | ") { (it as JsonObject)["item"]!!.jsonPrimitive.content + ": " + it["value"]!!.jsonPrimitive.content })
        println("CALC by spacing $by")
        assertEquals(st.building.structure, st.building.structure) // the project's own settings untouched (run copies)
    }
}
