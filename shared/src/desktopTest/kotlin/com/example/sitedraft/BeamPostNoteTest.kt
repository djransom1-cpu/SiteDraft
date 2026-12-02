package com.example.sitedraft

import com.example.sitedraft.ui.canvas.*
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The beam's note names its posts (Dan, Nov 28: one note on the beam, not each post). */
class BeamPostNoteTest {
    @Test fun `the beam note names the posts`() {
        val st: CanvasState = Json { ignoreUnknownKeys = true }.decodeFromString(CanvasState.serializer(), File("src/desktopTest/fixtures/practice_run1.json").readText())
        val bay = DerivedLayers.planParts(st).firstOrNull { it.symbolName == Structure.JOIST_BAY } ?: return
        val note = Structure.postNote(bay)
        println("BEAMNOTE '$note'")
        if (StructuralDesign.design(st)?.beams?.isNotEmpty() == true) assertTrue(note, note.contains("LALLY COLUMNS") || note.contains("TUBE COLUMNS"))
    }
}
