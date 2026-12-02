package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.example.sitedraft.ui.canvas.CanvasState
import com.example.sitedraft.ui.canvas.DrawingElement
import com.example.sitedraft.ui.canvas.ElectricalCode
import com.example.sitedraft.ui.canvas.LightSpec
import com.example.sitedraft.ui.canvas.Mep
import com.example.sitedraft.ui.canvas.inchesToPx
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Dan's Dec 1 electrical items: switch spots on Practice House, cans by count and pattern at most 6 to a switch, the
 * Light layout tool, under-cabinet lights and the TV's plug, coax and data.
 */
class ElectricalLightsTest {
    private val st: CanvasState = Json { ignoreUnknownKeys = true }
        .decodeFromString(CanvasState.serializer(), File("src/desktopTest/fixtures/practice_house.json").readText())
    private val inch = st.inchesToPx(1f)
    private fun syms(s: CanvasState) = s.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.category == Mep.ELECTRICAL }
    private fun at(s: DrawingElement.Symbol) = s.center / inch
    private val living = Offset(200f, 270f) * inch

    @Test
    fun `bedroom switches sit tight to the casing of a door into an entry nook`() {
        val sw = syms(ElectricalCode.apply(st)).filter { Mep.isSwitch(it.symbolName) }.map(::at)
        // Bedroom 2's door runs 111.5" to 141.5" down the wall at x 447; Bedroom 3's 219" to 249": 5" past the latch.
        assertTrue("bedroom 2 switch: $sw", sw.any { abs(it.x - 453.5f) < 2f && abs(it.y - 106.5f) < 2f })
        assertTrue("bedroom 3 switch: $sw", sw.any { abs(it.x - 453.5f) < 2f && abs(it.y - 254f) < 2f })
    }

    @Test
    fun `the stair's switch is where you step on, not halfway along it`() {
        val stair = st.elements.filterIsInstance<DrawingElement.Symbol>().first { it.category == "Stairs" }
        val entry = ElectricalCode.stairEntry(stair, st)
        val sw = syms(ElectricalCode.apply(st)).filter { it.symbolName == Mep.SWITCH_3 }.minBy { (it.center - entry).getDistance() }
        assertTrue("stair switch ${at(sw)} vs entry ${entry / inch}", (sw.center - entry).getDistance() < 24f * inch)
        assertTrue("not over the middle of the run", abs(at(sw).x - stair.center.x / inch) > 50f)
    }

    @Test
    fun `cans by count and pattern`() {
        val r = Rect(0f, 0f, 240f * inch, 192f * inch)
        assertEquals(8, ElectricalCode.lightSpots(r, LightSpec(), inch).size) // 20' x 16': about one per 40 sq ft
        // Dan, Dec 1: Practice House's 26'2" x 13'6 1/2" living room gets 9, in 3 rows of 3.
        val lr = ElectricalCode.lightSpots(Rect(0f, 0f, 314f * inch, 162.5f * inch), LightSpec(), inch)
        assertEquals(9, lr.size)
        assertEquals(3, lr.map { it.at.x }.distinct().size)
        assertEquals(6, ElectricalCode.lightSpots(r, LightSpec(spacingIn = 96f), inch).size) // 8' apart: 3 x 2
        assertEquals(7, ElectricalCode.lightSpots(r, LightSpec(count = 7), inch).size)
        assertEquals(6, ElectricalCode.lightSpots(r, LightSpec(rows = 2, cols = 3), inch).size)
        assertEquals(8, ElectricalCode.lightSpots(r, LightSpec(pattern = "RING", count = 8), inch).size)
        val rc = ElectricalCode.lightSpots(r, LightSpec(pattern = "RING_CENTER", count = 8), inch)
        assertTrue(rc.count { it.center } >= 1 && rc.count { !it.center } == 8)
    }

    @Test
    fun `no more than six cans on a switch, split by zone`() {
        val r = Rect(0f, 0f, 458f * inch, 162f * inch)
        val spots = ElectricalCode.lightSpots(r, LightSpec(count = 14), inch)
        val groups = ElectricalCode.switchGroups(spots, { it }, ElectricalCode.LightPattern.GRID, r, 0)
        assertEquals(14, groups.sumOf { it.size })
        assertTrue("groups ${groups.map { it.size }}", groups.all { it.size <= 6 } && groups.size == 3)
        // A zone is a stretch of the room: no two groups share a column.
        val xs = groups.map { g -> g.minOf { it.at.x }..g.maxOf { it.at.x } }
        for (i in xs.indices) for (j in i + 1 until xs.size) assertTrue(xs[i].endInclusive < xs[j].start || xs[j].endInclusive < xs[i].start)
        val rc = ElectricalCode.lightSpots(r, LightSpec(pattern = "RING_CENTER"), inch)
        val rg = ElectricalCode.switchGroups(rc, { it }, ElectricalCode.LightPattern.RING_CENTER, r, 0)
        assertTrue("the middle on its own switch", rg.any { g -> g.all { it.center } } && rg.none { g -> g.any { it.center } && g.any { !it.center } })
    }

    @Test
    fun `the light layout tool groups its lights, switches them and replaces itself`() {
        val a = ElectricalCode.apply(st)
        val (once, msg) = ElectricalCode.layOut(a, living, LightSpec(count = 8))
        val lights = syms(once).filter { (it.properties[ElectricalCode.LAYOUT] ?: 0f) >= 0.5f && it.symbolName == Mep.CAN_6 }
        assertEquals(msg, 8, lights.size)
        assertTrue("grouped", once.groups.any { it == lights.map { l -> l.id }.toSet() })
        val switched = lights.count { l -> once.switchLegs.any { it.deviceId == l.id } }
        assertEquals("all switched", 8, switched)
        assertTrue("two switches at each door (3-way): $msg", msg.contains("2 switches"))
        // The porch light keeps its own switch.
        val porch = syms(once).first { it.symbolName == Mep.EXTERIOR_LIGHT }
        val porchSw = once.switchLegs.first { it.deviceId == porch.id }.switchId
        assertTrue(once.switchLegs.filter { it.switchId == porchSw }.all { it.deviceId == porch.id })
        // Again with 4: the 8 go, and so do their switches.
        val (twice, _) = ElectricalCode.layOut(once, living, LightSpec(count = 4))
        assertEquals(4, syms(twice).count { (it.properties[ElectricalCode.LAYOUT] ?: 0f) >= 0.5f && it.symbolName == Mep.CAN_6 })
        assertTrue("no switch left running nothing", syms(twice).filter { (it.properties[ElectricalCode.LAYOUT] ?: 0f) >= 0.5f && Mep.isSwitch(it.symbolName) }
            .all { s -> twice.switchLegs.any { it.switchId == s.id } })
        // The button run afterwards keeps the tool's lights.
        val again = ElectricalCode.apply(twice)
        assertEquals(4, syms(again).count { (it.properties[ElectricalCode.LAYOUT] ?: 0f) >= 0.5f && it.symbolName == Mep.CAN_6 })
    }

    @Test
    fun `a pair of 3-ways is one switch - one leg to the lights, a traveler between the switches`() {
        val (out, _) = ElectricalCode.layOut(ElectricalCode.apply(st), living, LightSpec(count = 9))
        val lights = syms(out).filter { (it.properties[ElectricalCode.LAYOUT] ?: 0f) >= 0.5f && it.symbolName == Mep.CAN_6 }.map { it.id }.toSet()
        val byLight = out.switchLegs.filter { it.deviceId in lights }.groupBy { it.deviceId }
        assertTrue("each light on one switch", byLight.values.all { it.size == 1 })
        val runners = byLight.values.flatten().map { it.switchId }.toSet()
        assertTrue("no more than 6 on a switch", runners.all { sw -> out.switchLegs.count { it.switchId == sw } <= 6 })
        val switchIds = syms(out).filter { Mep.isSwitch(it.symbolName) }.map { it.id }.toSet()
        for (sw in runners) assertEquals("one traveler to $sw", 1, out.switchLegs.count { it.deviceId == sw && it.switchId in switchIds })
    }

    @Test
    fun `a TV gets its plug, coax and data behind it`() {
        // A 55" TV on the living room's north wall (its face at y 191"), back to the wall.
        val tv = DrawingElement.Symbol(symbolName = "TV 55\"", category = "Furniture", center = Offset(150f, 192.5f) * inch,
            size = Size(48.5f * inch, 3f * inch), color = Color.Black, rotation = 0f)
        val out = ElectricalCode.apply(st.copy(elements = st.elements + tv))
        val behind = syms(out).filter { abs(at(it).y - 195f) < 6f && abs(at(it).x - 150f) < 20f }
        assertTrue("behind the TV: ${behind.map { it.symbolName to at(it) }}", behind.map { it.symbolName }.containsAll(listOf(Mep.DUPLEX, Mep.COAX, Mep.DATA)))
        val plug = behind.first { it.symbolName == Mep.DUPLEX }
        val mid = ElectricalCode.tvMiddleIn(tv, inch)
        assertTrue("at the screen's middle", abs(Mep.mountIn(plug) + 2.25f - mid) < 0.5f)
    }

    @Test
    fun `under-cabinet lights under each upper on their own switch`() {
        // Two uppers on the kitchen's north wall.
        val uppers = listOf(-80f, -50f).map { x ->
            DrawingElement.Symbol(symbolName = "Upper 30\"", category = "Cabinets", center = Offset(x, 12.5f) * inch,
                size = Size(30f * inch, 12f * inch), color = Color.Black, rotation = 0f)
        }
        val out = ElectricalCode.apply(st.copy(elements = st.elements + uppers))
        val uc = syms(out).filter { it.symbolName == Mep.UNDER_CABINET }
        assertEquals(2, uc.size)
        val sw = uc.map { u -> out.switchLegs.first { it.deviceId == u.id }.switchId }.toSet()
        assertEquals("one switch", 1, sw.size)
        assertTrue("its own", out.switchLegs.filter { it.switchId == sw.first() }.all { l -> uc.any { it.id == l.deviceId } })
    }
}
