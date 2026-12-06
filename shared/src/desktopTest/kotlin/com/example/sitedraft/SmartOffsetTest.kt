package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import com.example.sitedraft.ui.canvas.DrawingElement
import com.example.sitedraft.ui.canvas.DrawingEvent
import com.example.sitedraft.ui.canvas.DrawingManager
import com.example.sitedraft.ui.canvas.FloorPlan
import com.example.sitedraft.ui.canvas.PlanSymbols
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Smart offset (Kal, Nov 27 demo): a wall's offset copy runs out to the walls it meets and stops
 * at their near face. A 20' x 10' box of 2x4 walls, 1' = 50px: x 0..1000, y 0..500, walls centred
 * on those lines.
 */
class SmartOffsetTest {

    private val t = 4.5f * 50f / 12f

    private fun wall(vm: DrawingManager, cx: Float, cy: Float, wFt: Float, hFt: Float): DrawingElement.Symbol {
        vm.onEvent(DrawingEvent.SelectSymbol("2x4 Wall", PlanSymbols.WALLS))
        vm.onEvent(DrawingEvent.PlaceAt(Offset(cx, cy)))
        val w = vm.state.value.elements.last() as DrawingElement.Symbol
        vm.onEvent(DrawingEvent.UpdateElementProperty(w.id, "width", wFt.toString()))
        vm.onEvent(DrawingEvent.UpdateElementProperty(w.id, "height", hFt.toString()))
        return vm.state.value.elements.last() as DrawingElement.Symbol
    }

    private val thin = 4.5f / 12f

    private fun box(vm: DrawingManager): Map<String, DrawingElement.Symbol> = mapOf(
        "north" to wall(vm, 500f, 0f, 20f, thin),
        "south" to wall(vm, 500f, 500f, 20f, thin),
        "west" to wall(vm, 0f, 250f, thin, 10f),
        "east" to wall(vm, 1000f, 250f, thin, 10f)
    )

    private fun newest(vm: DrawingManager) = vm.state.value.elements.last() as DrawingElement.Symbol

    @Test
    fun `offsetting the west wall in runs the copy from the north wall to the south wall`() {
        val vm = DrawingManager().also { it.onEvent(DrawingEvent.ToggleSnap(false)) }
        val walls = box(vm)
        vm.onEvent(DrawingEvent.OffsetElement(walls.getValue("west").id, 60f, Offset(900f, 250f)))
        val b = FloorPlan.bounds(newest(vm))
        assertEquals(250f, b.center.x, 0.01f)
        assertEquals(t / 2f, b.top, 0.01f)
        assertEquals(500f - t / 2f, b.bottom, 0.01f)
        assertEquals(t, b.width, 0.01f)
    }

    @Test
    fun `offsetting the north wall down keeps its full run across a partition`() {
        val vm = DrawingManager().also { it.onEvent(DrawingEvent.ToggleSnap(false)) }
        val walls = box(vm)
        wall(vm, 500f, 250f, thin, 10f) // a partition the copy will cross mid-run
        vm.onEvent(DrawingEvent.OffsetElement(walls.getValue("north").id, 48f, Offset(500f, 400f)))
        val b = FloorPlan.bounds(newest(vm))
        assertEquals(200f, b.center.y, 0.01f)
        assertEquals(t / 2f, b.left, 0.01f)
        assertEquals(1000f - t / 2f, b.right, 0.01f)
    }

    @Test
    fun `a short wall offset between two walls grows out to meet them`() {
        val vm = DrawingManager().also { it.onEvent(DrawingEvent.ToggleSnap(false)) }
        box(vm)
        val stub = wall(vm, 500f, 100f, 4f, thin) // a 4' wall floating in the room
        vm.onEvent(DrawingEvent.OffsetElement(stub.id, 36f, Offset(500f, 400f)))
        val b = FloorPlan.bounds(newest(vm))
        assertEquals(250f, b.center.y, 0.01f)
        assertEquals(t / 2f, b.left, 0.01f)
        assertEquals(1000f - t / 2f, b.right, 0.01f)
    }
}
