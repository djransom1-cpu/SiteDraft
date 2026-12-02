package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.example.sitedraft.ui.canvas.CanvasState
import com.example.sitedraft.ui.canvas.DrawingElement
import com.example.sitedraft.ui.canvas.ElectricalCode
import com.example.sitedraft.ui.canvas.FloorPlan
import com.example.sitedraft.ui.canvas.LightSpec
import com.example.sitedraft.ui.canvas.Mep
import com.example.sitedraft.ui.canvas.PlanSymbols
import com.example.sitedraft.ui.canvas.RoomElectrical
import com.example.sitedraft.ui.canvas.SwitchLeg
import com.example.sitedraft.ui.canvas.inchesToPx
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Electrical in rooms that aren't plain rectangles (Dan's Crewsync task, Dec 2): an L-shaped room is one room, its
 * lights laid out in the L and not in the box around it; a room divider splits an open L into two rooms.
 */
class ElectricalShapesTest {
    private val base = CanvasState(projectName = "Shapes")
    private val inch = base.inchesToPx(1f)

    private fun wall(id: String, l: Float, t: Float, r: Float, b: Float) = DrawingElement.Symbol(
        id = id, symbolName = FloorPlan.INTERIOR_WALL, category = PlanSymbols.WALLS, color = Color.White,
        center = Offset((l + r) / 2f * inch, (t + b) / 2f * inch), size = Size((r - l) * inch, (b - t) * inch)
    )
    private fun label(text: String, x: Float, y: Float) =
        DrawingElement.Text(text = text, topLeft = Offset(x * inch, y * inch), fontSize = 14f, color = Color.White)
    private fun rectIn(l: Float, t: Float, r: Float, b: Float) = Rect(l * inch, t * inch, r * inch, b * inch)

    /**
     * An L-shaped family room, 4 1/2" walls: a 20' x 10' arm across the top (x 4.5..244.5, y 4.5..124.5) and a 10' x 10'
     * arm down the west side (x 4.5..124.5, y 124.5..244.5). The box around it is 20' x 20'; its south-east quarter is
     * outside the room.
     */
    private val lWalls = listOf(
        wall("n", 0f, 0f, 249f, 4.5f), wall("w", 0f, 0f, 4.5f, 249f), wall("e", 244.5f, 0f, 249f, 129f),
        wall("sA", 124.5f, 124.5f, 249f, 129f), wall("eB", 124.5f, 124.5f, 129f, 249f), wall("sB", 0f, 244.5f, 129f, 249f)
    )
    private val top = rectIn(4.5f, 4.5f, 244.5f, 124.5f)
    private val leg = rectIn(4.5f, 124.5f, 124.5f, 244.5f)
    private val outsideQuarter = rectIn(129f, 129f, 249f, 249f)

    private fun lRoom(extra: List<DrawingElement> = emptyList()) = base.copy(elements = lWalls + label("FAMILY ROOM", 140f, 40f) + extra)
    private fun syms(s: CanvasState) = s.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.category == Mep.ELECTRICAL }

    @Test
    fun `an L-shaped room is one room with both arms`() {
        val rooms = ElectricalCode.rooms(lRoom())
        assertEquals("one room: ${rooms.map { it.shape }}", 1, rooms.size)
        val r = rooms.single()
        assertEquals("FAMILY ROOM", r.name)
        assertEquals(ElectricalCode.RoomType.FAMILY, r.type)
        val sqft = r.shape.sumOf { (it.width / inch * it.height / inch).toDouble() } / 144.0
        assertEquals("the L's floor, 200 + 100 sq ft", 300.0, sqft, 1.0)
        // A tap in either arm finds it; a tap outside the L doesn't.
        assertEquals("FAMILY ROOM", ElectricalCode.roomAt(leg.center, lRoom())?.name)
        assertEquals("FAMILY ROOM", ElectricalCode.roomAt(top.center, lRoom())?.name)
        assertTrue(ElectricalCode.roomAt(outsideQuarter.center, lRoom())?.name != "FAMILY ROOM")
    }

    @Test
    fun `Whole floor lays its cans in the L, some in each arm, none outside it`() {
        val out = ElectricalCode.apply(lRoom())
        val cans = syms(out).filter { it.symbolName == Mep.CAN_6 }
        // About one can per 40 sq ft: 300 sq ft, 7 or 8.
        assertTrue("cans: ${cans.size}", cans.size in 7..8)
        assertTrue("none outside the L: ${cans.map { it.center / inch }}", cans.none { outsideQuarter.contains(it.center) })
        assertTrue("some in the top arm", cans.any { top.contains(it.center) })
        assertTrue("some in the leg", cans.count { leg.contains(it.center) } >= 2)
        // At most 6 on a switch: on 2 switches, each can run by exactly one.
        val legs = out.switchLegs.filter { l -> cans.any { it.id == l.deviceId } }
        assertEquals("each can on one switch", cans.size, legs.map { it.deviceId }.distinct().size)
        assertTrue("no switch runs more than 6", legs.groupBy { it.switchId }.values.all { it.size <= 6 })
        // Plugs along the leg's walls too (the 6' rule).
        val plugs = syms(out).filter { it.symbolName == Mep.DUPLEX }
        assertTrue("plugs in the leg: ${plugs.map { it.center / inch }}", plugs.any { leg.inflate(8f * inch).contains(it.center) && it.center.y > 140f * inch })
    }

    @Test
    fun `the Light layout tool fills the L too`() {
        val (out, msg) = ElectricalCode.layOut(lRoom(), leg.center, LightSpec(count = 6))
        val cans = syms(out).filter { it.symbolName == Mep.CAN_6 }
        assertEquals(msg, 6, cans.size)
        assertTrue("none outside the L", cans.none { outsideQuarter.contains(it.center) })
        // 6 shared by floor area: 4 in the 200 sq ft arm, 2 in the 100 sq ft leg.
        assertEquals(4, cans.count { top.contains(it.center) })
        assertEquals(2, cans.count { leg.contains(it.center) })
    }

    @Test
    fun `a room divider splits the open L into two rectangular rooms`() {
        val divider = DrawingElement.Line(start = Offset(4.5f * inch, 124.5f * inch), end = Offset(124.5f * inch, 124.5f * inch),
            color = Color.White, strokeWidth = 2f, divider = true)
        val st = lRoom(listOf(divider, label("DINING", 40f, 180f)))
        val rooms = ElectricalCode.rooms(st)
        assertEquals("two rooms: ${rooms.map { it.name to it.shape }}", 2, rooms.size)
        assertTrue("both plain rectangles", rooms.all { it.parts.isEmpty() })
        val dining = rooms.single { it.name == "DINING" }
        assertEquals(leg.left, dining.rect.left, 1f); assertEquals(leg.top, dining.rect.top, 1f)
        // Each room's lights stay on its own side of the divider.
        val out = ElectricalCode.apply(st)
        val family = rooms.single { it.name == "FAMILY ROOM" }
        val lights = syms(out).filter { Mep.isSwitched(it.symbolName) && it.symbolName != Mep.EXTERIOR_LIGHT }
        assertTrue(lights.any { family.contains(it.center) } && lights.any { dining.contains(it.center) })
        assertTrue("nothing outside", lights.none { outsideQuarter.contains(it.center) })
    }

    @Test
    fun `the Practice House plan still finds its rooms`() {
        val st: CanvasState = Json { ignoreUnknownKeys = true }.decodeFromString(CanvasState.serializer(), File("src/desktopTest/fixtures/practice_house.json").readText())
        val rooms = ElectricalCode.rooms(st)
        assertTrue("rooms: ${rooms.size}", rooms.size >= 8)
        // No two rooms share floor.
        val all = rooms.flatMap { r -> r.shape.map { r.name to it } }
        for ((i, a) in all.withIndex()) for (b in all.drop(i + 1)) if (a.first != b.first || a.second != b.second)
            assertTrue("${a.first} and ${b.first} overlap", !a.second.deflate(1f).overlaps(b.second.deflate(1f)) || a.first == b.first)
    }

    @Test
    fun `counts are shared out by area, each part getting one while there are enough`() {
        assertEquals(listOf(4, 2), ElectricalCode.shareOut(6, listOf(200f, 100f)))
        assertEquals(listOf(2, 1), ElectricalCode.shareOut(3, listOf(280f, 20f)))
        assertEquals(listOf(1, 0), ElectricalCode.shareOut(1, listOf(280f, 20f)))
    }

    // ---------------------------------------------------------------- the switch card

    private fun can(id: String, x: Float, y: Float) = DrawingElement.Symbol(id = id, symbolName = Mep.CAN_6, category = Mep.ELECTRICAL,
        color = Color.White, center = Offset(x * inch, y * inch), size = Size(6f * inch, 6f * inch))
    private fun switch(id: String, name: String, x: Float, y: Float) = DrawingElement.Symbol(id = id, symbolName = name, category = Mep.ELECTRICAL,
        color = Color.White, center = Offset(x * inch, y * inch), size = Size(4f * inch, 4f * inch))

    @Test
    fun `a switch's card lists its lights in wiring order, and a light it takes comes off the other switch`() {
        val a = switch("a", Mep.SWITCH, 10f, 60f)
        val b = switch("b", Mep.SWITCH, 10f, 66f)
        val c1 = can("c1", 100f, 60f); val c2 = can("c2", 40f, 60f); val c3 = can("c3", 160f, 60f)
        var st = lRoom(listOf(a, b, c1, c2, c3)).copy(switchLegs = listOf(SwitchLeg("a", "c1"), SwitchLeg("a", "c3"), SwitchLeg("a", "c2"), SwitchLeg("b", "c1")))
        // Nearest first, then light to light.
        assertEquals(listOf("c2", "c1", "c3"), ElectricalCode.legsOf(a, st).lights.map { it.id })
        // b takes c3: a lets it go.
        st = ElectricalCode.toggleLeg(st, "b", "c3")
        assertEquals(listOf("c2", "c1"), ElectricalCode.legsOf(a, st).lights.map { it.id })
        assertEquals(setOf("c1", "c3"), ElectricalCode.legsOf(b, st).lights.map { it.id }.toSet())
        // Tapping a light it runs lets it go.
        st = ElectricalCode.toggleLeg(st, "b", "c3")
        assertTrue(ElectricalCode.legsOf(b, st).lights.none { it.id == "c3" })
        // All in this room, then none.
        st = ElectricalCode.setLegs(st, "a", ElectricalCode.lightsNear(a, st).map { it.id })
        assertEquals(3, ElectricalCode.legsOf(a, st).lights.size)
        assertTrue("b lost them", ElectricalCode.legsOf(b, st).lights.isEmpty())
        st = ElectricalCode.setLegs(st, "a", emptyList())
        assertTrue(ElectricalCode.legsOf(a, st).lights.isEmpty())
    }

    @Test
    fun `a 3-way pair is one switch group with one traveler`() {
        val a = switch("a", Mep.SWITCH_3, 10f, 60f)
        val b = switch("b", Mep.SWITCH_3, 200f, 10f)
        var st = lRoom(listOf(a, b, can("c1", 100f, 60f), can("c2", 40f, 60f))).copy(switchLegs = listOf(SwitchLeg("a", "c1"), SwitchLeg("a", "c2")))
        // Pairing b with a: b gets one traveler to a and shows a's lights.
        st = ElectricalCode.toggleLeg(st, "b", "a")
        assertEquals(listOf(SwitchLeg("b", "a")), st.switchLegs.filter { it.switchId == "b" })
        val lb = ElectricalCode.legsOf(b, st)
        assertEquals("a", lb.driver.id)
        assertEquals(2, lb.lights.size)
        assertEquals(listOf("b"), ElectricalCode.legsOf(a, st).partners.map { it.id })
        // A light tapped on b's card goes on the pair (a's leg), not a second leg from b.
        st = ElectricalCode.toggleLeg(st, "b", "c1")
        assertEquals(listOf("c2"), ElectricalCode.legsOf(a, st).lights.map { it.id })
        st = ElectricalCode.toggleLeg(st, "b", "c1")
        assertEquals(2, ElectricalCode.legsOf(a, st).lights.size)
        // Unpair.
        st = ElectricalCode.toggleLeg(st, "a", "b")
        assertTrue(st.switchLegs.none { it.switchId == "b" })
    }

    @Test
    fun `an L-shaped room's card choices are found from either arm`() {
        val opts = RoomElectrical(x = leg.center.x, y = leg.center.y, cans = 4)
        val st = lRoom().copy(roomElectrical = listOf(opts))
        assertEquals(4, ElectricalCode.roomAt(top.center, st)?.opts?.cans)
    }
}
