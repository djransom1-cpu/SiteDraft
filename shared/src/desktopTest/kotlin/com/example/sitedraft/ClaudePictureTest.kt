package com.example.sitedraft

import com.example.sitedraft.ui.canvas.*
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Pictures for Claude (view_picture, Nov 28): the plan and a sheet come out as PNGs; only a lone Picture action asks for one. */
class ClaudePictureTest {
    private fun load(): CanvasState = Json { ignoreUnknownKeys = true }.decodeFromString(CanvasState.serializer(), File("src/desktopTest/fixtures/practice_run1.json").readText())

    @Test fun `a lone Picture action asks for a picture`() {
        assertEquals("A-1" to 1600, ClaudePicture.asked("""[{"action":"Picture","args":{"what":"A-1"}}]"""))
        assertEquals("" to 900, ClaudePicture.asked("""[{"action":"Picture","args":{"maxPx":900}}]"""))
        assertNull(ClaudePicture.asked("""[{"action":"ZoomToFit","args":{}}]"""))
        assertNull(ClaudePicture.asked("""[{"action":"Picture"},{"action":"Undo"}]"""))
    }

    @Test fun `the plan and a sheet draw`() {
        val st = load()
        val plan = ClaudePicture.render(st, "plan", 1200)
        assertTrue(plan.png.size > 1000 && maxOf(plan.width, plan.height) == 1200)
        File("build/claude-picture-plan.png").writeBytes(plan.png)
        val first = Sheets.renumbered(st.sheets, st).firstOrNull { it.views.isNotEmpty() }
        if (first != null) {
            val sh = ClaudePicture.render(st, first.number, 1200)
            assertTrue(sh.png.size > 1000)
            File("build/claude-picture-sheet.png").writeBytes(sh.png)
            println("PICTURE sheet ${sh.what} ${sh.width}x${sh.height} ${sh.png.size} bytes; plan ${plan.width}x${plan.height} ${plan.png.size} bytes")
        }
    }
}
