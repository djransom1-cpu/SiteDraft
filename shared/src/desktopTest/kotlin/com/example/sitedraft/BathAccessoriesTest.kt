package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.example.sitedraft.ui.canvas.BathAccessories
import com.example.sitedraft.ui.canvas.DrawingElement
import com.example.sitedraft.ui.canvas.Elevation
import com.example.sitedraft.ui.canvas.PlanSymbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bath accessories (Dan, Dec 1): in the library, on the wall at their height, not standing on the floor. */
class BathAccessoriesTest {
    private fun sym(name: String, h: Float? = null) = DrawingElement.Symbol(symbolName = name, category = PlanSymbols.FURNITURE,
        center = Offset.Zero, size = Size(26f, 3f), color = Color.Black, properties = if (h != null) mapOf(BathAccessories.PROP_HEIGHT_IN to h) else emptyMap())

    @Test
    fun `in the library with real sizes`() {
        for (n in BathAccessories.names) {
            assertTrue(n, n in PlanSymbols.furniture)
            assertTrue(n, PlanSymbols.footprintInches[n] != null)
        }
        assertEquals(26f, PlanSymbols.footprintInches[BathAccessories.TOWEL_BAR_24]!!.first)
    }

    @Test
    fun `hung at their heights, set per piece`() {
        assertEquals(48f, BathAccessories.heightIn(sym(BathAccessories.TOWEL_BAR_30)))
        assertEquals(70f, BathAccessories.heightIn(sym(BathAccessories.ROBE_HOOK)))
        assertEquals(26f, BathAccessories.heightIn(sym(BathAccessories.PAPER_HOLDER)))
        val (b, t) = BathAccessories.span(sym(BathAccessories.TOWEL_BAR_24, 40f))
        assertTrue(b < 40f && t > 40f)
        assertFalse("on the wall, not the floor", Elevation.standsOnFloor(sym(BathAccessories.TOWEL_RING)))
    }

    @Test
    fun `tapped onto a wall elevation, it goes on that wall in the plan at the tapped height`() {
        val inch = 50f / 12f
        val wall = DrawingElement.Symbol(id = "w", symbolName = com.example.sitedraft.ui.canvas.FloorPlan.EXTERIOR_WALL, category = PlanSymbols.WALLS,
            color = Color.White, center = Offset(60f * inch, 3f * inch), size = Size(120f * inch, 6f * inch))
        val view = DrawingElement.ElevationView(spec = com.example.sitedraft.ui.canvas.ElevationSpec(wallId = "w", side = com.example.sitedraft.ui.canvas.ViewerSide.BELOW),
            origin = Offset(0f, 2000f), size = Size(120f * inch, 96f * inch), color = Color.White)
        val st = com.example.sitedraft.ui.canvas.CanvasState(elements = listOf(wall, view))
        val (c, rot, h) = BathAccessories.onElevation(BathAccessories.TOWEL_BAR_24, Offset(30f * inch, 2000f - 48f * inch), st)!!
        assertEquals(30f, c.x / inch, 0.1f)
        assertEquals(6f + 1.5f, c.y / inch, 0.1f) // against the wall's south face, 3" deep
        assertEquals(0f, rot)
        assertEquals(48f, h, 0.1f)
        assertEquals(null, BathAccessories.onElevation(BathAccessories.TOWEL_BAR_24, Offset(30f * inch, 3000f), st))
    }
}
