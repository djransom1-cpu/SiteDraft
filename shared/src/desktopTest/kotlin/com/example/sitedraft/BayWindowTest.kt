package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import com.example.sitedraft.ui.canvas.DrawingElement
import com.example.sitedraft.ui.canvas.DrawingEvent
import com.example.sitedraft.ui.canvas.DrawingManager
import com.example.sitedraft.ui.canvas.PlanSymbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bay windows (Dec 5): the shape math, and which way a bay sticks out when nobody has said. 1' = 50px. */
class BayWindowTest {

    @Test
    fun `a 6 foot bay at 45 degrees sticking out 16 inches has a 40 inch centre`() {
        val sh = PlanSymbols.bayShape(72f, 45f, 16f)
        assertEquals(16f, sh.sideRunIn, 0.01f)
        assertEquals(40f, sh.frontIn, 0.01f)
        assertEquals(16f, sh.projectionIn, 0.01f)
        assertEquals(22.627f, sh.sideIn, 0.01f)
    }

    @Test
    fun `30 degree sides run further along the wall`() {
        val sh = PlanSymbols.bayShape(96f, 30f, 16f)
        assertEquals(27.713f, sh.sideRunIn, 0.01f)
        assertEquals(96f - 2f * 27.713f, sh.frontIn, 0.02f)
    }

    @Test
    fun `too narrow an opening cuts the projection back so the centre stays 12 inches`() {
        val sh = PlanSymbols.bayShape(36f, 45f, 24f)
        assertEquals(12f, sh.frontIn, 0.01f)
        assertEquals(12f, sh.projectionIn, 0.01f)
    }

    private val thin = 4.5f / 12f

    private fun wall(vm: DrawingManager, cx: Float, cy: Float, wFt: Float, hFt: Float) {
        vm.onEvent(DrawingEvent.SelectSymbol("2x4 Wall", PlanSymbols.WALLS))
        vm.onEvent(DrawingEvent.PlaceAt(Offset(cx, cy)))
        val w = vm.state.value.elements.last() as DrawingElement.Symbol
        vm.onEvent(DrawingEvent.UpdateElementProperty(w.id, "width", wFt.toString()))
        vm.onEvent(DrawingEvent.UpdateElementProperty(w.id, "height", hFt.toString()))
    }

    private fun bayAt(vm: DrawingManager, x: Float, y: Float, horizontal: Boolean): DrawingElement.Symbol {
        val t = 4.5f * 50f / 12f
        val bay = DrawingElement.Symbol(
            symbolName = "Window Bay 6'-0\"", category = PlanSymbols.DOORS_WINDOWS, center = Offset(x, y),
            size = if (horizontal) androidx.compose.ui.geometry.Size(300f, t) else androidx.compose.ui.geometry.Size(t, 300f),
            color = androidx.compose.ui.graphics.Color.Black
        )
        return bay
    }

    @Test
    fun `unset, a bay sticks out the side with no room behind it`() {
        val vm = DrawingManager().also { it.onEvent(DrawingEvent.ToggleSnap(false)) }
        wall(vm, 500f, 0f, 20f, thin); wall(vm, 500f, 500f, 20f, thin)
        wall(vm, 0f, 250f, thin, 10f); wall(vm, 1000f, 250f, thin, 10f)
        val s = vm.state.value
        assertFalse("north wall: out to the north", PlanSymbols.bayOutPositive(bayAt(vm, 500f, 0f, true), s))
        assertTrue("south wall: out to the south", PlanSymbols.bayOutPositive(bayAt(vm, 500f, 500f, true), s))
        assertTrue("east wall: out to the east", PlanSymbols.bayOutPositive(bayAt(vm, 1000f, 250f, false), s))
        assertFalse("west wall: out to the west", PlanSymbols.bayOutPositive(bayAt(vm, 0f, 250f, false), s))
        assertTrue(PlanSymbols.isWindow("Window Bay 6'-0\"") && PlanSymbols.isBay("Window Bay 6'-0\""))
    }

    @Test
    fun `the bay settings are kept on the window`() {
        val vm = DrawingManager().also { it.onEvent(DrawingEvent.ToggleSnap(false)) }
        vm.onEvent(DrawingEvent.SelectSymbol("Window Bay 8'-0\"", PlanSymbols.DOORS_WINDOWS))
        vm.onEvent(DrawingEvent.PlaceAt(Offset(0f, 0f)))
        val id = vm.state.value.elements.last().id
        vm.onEvent(DrawingEvent.UpdateElementProperty(id, PlanSymbols.PROP_BAY_FRAMED, "1"))
        vm.onEvent(DrawingEvent.UpdateElementProperty(id, PlanSymbols.PROP_BAY_ANGLE, "30"))
        vm.onEvent(DrawingEvent.UpdateElementProperty(id, PlanSymbols.PROP_BAY_PROJ_IN, "20"))
        vm.onEvent(DrawingEvent.UpdateElementProperty(id, PlanSymbols.PROP_BAY_OUT, "1"))
        val bay = vm.state.value.elements.first { it.id == id } as DrawingElement.Symbol
        assertTrue(PlanSymbols.bayFramed(bay))
        assertEquals(30f, PlanSymbols.bayAngle(bay), 0.01f)
        assertEquals(20f, PlanSymbols.bayProjectionIn(bay), 0.01f)
        assertTrue(PlanSymbols.bayOutPositive(bay, vm.state.value))
    }
}
