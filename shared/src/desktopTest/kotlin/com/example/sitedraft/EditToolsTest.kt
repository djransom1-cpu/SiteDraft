package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import com.example.sitedraft.ui.canvas.DrawingElement
import com.example.sitedraft.ui.canvas.DrawingEvent
import com.example.sitedraft.ui.canvas.DrawingManager
import com.example.sitedraft.ui.canvas.DrawingTool
import com.example.sitedraft.ui.canvas.FloorPlan
import com.example.sitedraft.ui.canvas.PlanSymbols
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The AutoCAD tools (Dec 5). 1' = 50px, so 1" = 50/12 px; 2x4 wall = 18.75px thick. */
class EditToolsTest {
    private val inch = 50f / 12f
    private val t4 = 4.5f * inch
    private val thin = 4.5f / 12f

    private fun vm() = DrawingManager().also { it.onEvent(DrawingEvent.ToggleSnap(false)) }

    private fun wall(vm: DrawingManager, cx: Float, cy: Float, wFt: Float, hFt: Float, kind: String = "2x4 Wall"): DrawingElement.Symbol {
        vm.onEvent(DrawingEvent.SelectSymbol(kind, PlanSymbols.WALLS))
        vm.onEvent(DrawingEvent.PlaceAt(Offset(cx, cy)))
        val w = vm.state.value.elements.last() as DrawingElement.Symbol
        vm.onEvent(DrawingEvent.UpdateElementProperty(w.id, "width", wFt.toString()))
        vm.onEvent(DrawingEvent.UpdateElementProperty(w.id, "height", hFt.toString()))
        return vm.state.value.elements.last() as DrawingElement.Symbol
    }

    private fun byId(vm: DrawingManager, id: String) = vm.state.value.elements.first { it.id == id }
    private fun select(vm: DrawingManager, vararg ids: String) = vm.onEvent(DrawingEvent.SelectElements(ids.toSet()))

    @Test
    fun `mirroring a line across a north-south line flips it east for west`() {
        val vm = vm()
        vm.onEvent(DrawingEvent.SelectTool(DrawingTool.LINE))
        vm.onEvent(DrawingEvent.Start(Offset(100f, 0f))); vm.onEvent(DrawingEvent.Move(Offset(200f, 50f))); vm.onEvent(DrawingEvent.End)
        val line = vm.state.value.elements.last() as DrawingElement.Line
        select(vm, line.id)
        vm.onEvent(DrawingEvent.MirrorSelection(from = Offset(0f, -100f), to = Offset(0f, 100f)))
        val copy = vm.state.value.elements.last() as DrawingElement.Line
        assertNotEquals(line.id, copy.id)
        assertEquals(-100f, copy.start.x, 0.01f); assertEquals(0f, copy.start.y, 0.01f)
        assertEquals(-200f, copy.end.x, 0.01f); assertEquals(50f, copy.end.y, 0.01f)
        assertTrue(vm.state.value.elements.any { it.id == line.id }) // kept
    }

    @Test
    fun `mirroring a door left to right makes it the other hand`() {
        val vm = vm()
        vm.onEvent(DrawingEvent.SelectSymbol("Door 3'-0\"", PlanSymbols.DOORS_WINDOWS))
        vm.onEvent(DrawingEvent.PlaceAt(Offset(0f, 0f)))
        val door = vm.state.value.elements.last() as DrawingElement.Symbol
        select(vm, door.id)
        vm.onEvent(DrawingEvent.MirrorSelection("vertical", keepOriginal = false))
        val m = vm.state.value.elements.last() as DrawingElement.Symbol
        assertTrue(vm.state.value.elements.none { it.id == door.id })
        assertEquals(PlanSymbols.hingeRight(door), !PlanSymbols.hingeRight(m))
        assertEquals(door.rotation, m.rotation, 0.01f)
        assertEquals(door.center.x, m.center.x, 0.01f)
    }

    @Test
    fun `copy three times 10 feet east`() {
        val vm = vm()
        val w = wall(vm, 0f, 0f, thin, 8f)
        select(vm, w.id)
        vm.onEvent(DrawingEvent.CopySelectionBy(120f, 0f, 3))
        val xs = vm.state.value.elements.filterIsInstance<DrawingElement.Symbol>().map { it.center.x }.sorted()
        assertEquals(4, xs.size)
        listOf(0f, 500f, 1000f, 1500f).forEachIndexed { i, x -> assertEquals(x, xs[i], 0.01f) }
    }

    @Test
    fun `a 2 by 3 array makes five copies`() {
        val vm = vm()
        val w = wall(vm, 0f, 0f, 4f, thin)
        select(vm, w.id)
        vm.onEvent(DrawingEvent.ArraySelection(rows = 2, columns = 3, rowSpacingIn = 24f, columnSpacingIn = 60f))
        val walls = vm.state.value.elements.filterIsInstance<DrawingElement.Symbol>()
        assertEquals(6, walls.size)
        assertTrue(walls.any { abs(it.center.x - 2 * 60f * inch) < 0.01f && abs(it.center.y - 24f * inch) < 0.01f })
    }

    private fun abs(f: Float) = kotlin.math.abs(f)

    @Test
    fun `scaling a wall doubles its length but keeps its thickness`() {
        val vm = vm()
        val w = wall(vm, 0f, 0f, 10f, thin)
        select(vm, w.id)
        vm.onEvent(DrawingEvent.ScaleSelection(2f))
        val b = FloorPlan.bounds(byId(vm, w.id) as DrawingElement.Symbol)
        assertEquals(1000f, b.width, 0.01f)
        assertEquals(t4, b.height, 0.01f)
    }

    @Test
    fun `stretching a box east makes it 2 feet longer`() {
        val vm = vm()
        val n = wall(vm, 500f, 0f, 20f, thin); val s = wall(vm, 500f, 500f, 20f, thin)
        val wW = wall(vm, 0f, 250f, thin, 10f); val e = wall(vm, 1000f, 250f, thin, 10f)
        select(vm, n.id, s.id, wW.id, e.id)
        vm.onEvent(DrawingEvent.StretchSelection("E", 24f))
        val nb = FloorPlan.bounds(byId(vm, n.id) as DrawingElement.Symbol)
        assertEquals(1100f, nb.width, 0.01f)
        assertEquals(0f, nb.left, 0.01f)
        assertEquals(1100f, (byId(vm, e.id) as DrawingElement.Symbol).center.x, 0.01f)
        assertEquals(0f, (byId(vm, wW.id) as DrawingElement.Symbol).center.x, 0.01f)
    }

    @Test
    fun `corner closes two walls that fall short`() {
        val vm = vm()
        val a = wall(vm, 200f, 0f, 8f, thin)      // x 0..400 on y = 0
        val b = wall(vm, 600f, 250f, thin, 8f)    // y 50..450 on x = 600
        select(vm, a.id, b.id)
        vm.onEvent(DrawingEvent.CornerSelection)
        val ab = FloorPlan.bounds(byId(vm, a.id) as DrawingElement.Symbol)
        val bb = FloorPlan.bounds(byId(vm, b.id) as DrawingElement.Symbol)
        assertEquals(0f, ab.left, 0.01f)
        assertEquals(600f + t4 / 2f, ab.right, 0.01f)   // runs through to the other's outside face
        assertEquals(t4 / 2f, bb.top, 0.01f)            // butts into the first's face
        assertEquals(450f, bb.bottom, 0.01f)
    }

    @Test
    fun `match gives a wall the other wall's type`() {
        val vm = vm()
        val src = wall(vm, 0f, 0f, 8f, 6.5f / 12f, "2x6 Wall")
        val tgt = wall(vm, 0f, 300f, 8f, thin)
        vm.onEvent(DrawingEvent.MatchProperties(src.id, setOf(tgt.id)))
        val m = byId(vm, tgt.id) as DrawingElement.Symbol
        assertEquals("2x6 Wall", m.symbolName)
        assertEquals(PlanSymbols.footprintInches.getValue("2x6 Wall").second * inch, FloorPlan.bounds(m).height, 0.01f)
        assertEquals(400f, FloorPlan.bounds(m).width, 0.01f)
    }

    @Test
    fun `copy by picking points drops a copy at each tap`() {
        val vm = vm()
        vm.onEvent(DrawingEvent.ToggleGridSnap(false))
        val w = wall(vm, 0f, 0f, 4f, thin)            // x -100..100
        select(vm, w.id)
        vm.onEvent(DrawingEvent.SelectTool(DrawingTool.COPY_PRECISE))
        vm.onEvent(DrawingEvent.Start(Offset(-100f, 0f))); vm.onEvent(DrawingEvent.End)   // base: the west end
        vm.onEvent(DrawingEvent.Start(Offset(400f, 300f))); vm.onEvent(DrawingEvent.End)
        vm.onEvent(DrawingEvent.Start(Offset(400f, 600f))); vm.onEvent(DrawingEvent.End)
        val walls = vm.state.value.elements.filterIsInstance<DrawingElement.Symbol>()
        assertEquals(3, walls.size)
        assertTrue(walls.any { abs(it.center.x - 500f) < 0.5f && abs(it.center.y - 300f) < 0.5f })
        assertTrue(walls.any { abs(it.center.x - 500f) < 0.5f && abs(it.center.y - 600f) < 0.5f })
    }

    @Test
    fun `a round array of 4 puts copies around the centre`() {
        val vm = vm()
        val w = wall(vm, 0f, -200f, 2f, thin)
        select(vm, w.id)
        vm.onEvent(DrawingEvent.PolarArraySelection(4, 360f, Offset(0f, 0f)))
        val walls = vm.state.value.elements.filterIsInstance<DrawingElement.Symbol>()
        assertEquals(4, walls.size)
        assertTrue(walls.any { abs(it.center.x - 200f) < 0.5f && abs(it.center.y) < 0.5f })
        assertTrue(walls.any { abs(it.center.y - 200f) < 0.5f && abs(it.center.x) < 0.5f })
        assertTrue(walls.all { it.rotation == 0f })   // square turns stay square walls
    }
}
