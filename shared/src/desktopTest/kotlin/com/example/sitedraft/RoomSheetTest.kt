package com.example.sitedraft

import com.example.sitedraft.ui.canvas.*
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A sheet for one room (Nov 28, area sheets): its plan cropped to the room and its elevations, titled by its name. */
class RoomSheetTest {
    @Test fun `kitchen sheet`() {
        val st: CanvasState = Json { ignoreUnknownKeys = true }.decodeFromString(CanvasState.serializer(), File("src/desktopTest/fixtures/practice_run1.json").readText())
        val kitchen = ElectricalCode.rooms(st).first()   // the fixture predates room names: any room, called Kitchen here
        val elev = st.elements.filterIsInstance<DrawingElement.ElevationView>().filter { it.spec.roomName == "Kitchen" }
        val sheets = SheetLayoutRules.roomSheet("Kitchen", kitchen.rect, elev, st)
        val sh = sheets.first { it.title == "Kitchen" }
        val plan = sh.views.first { it.kind == SheetViewKind.PLAN }
        assertTrue(plan.crop != null && plan.scale == PrintScale.HALF)
        println("ROOMSHEET ${sh.number} ${sh.title}: ${sh.views.size} views, ${elev.size} elevations; sheets ${sheets.size} (was ${st.sheets.size})")
        // Again: replaces the first one, keeps its number.
        val again = SheetLayoutRules.roomSheet("Kitchen", kitchen.rect, elev, st.copy(sheets = sheets))
        assertEquals(sheets.count { it.title == "Kitchen" }, again.count { it.title == "Kitchen" })
    }
}
