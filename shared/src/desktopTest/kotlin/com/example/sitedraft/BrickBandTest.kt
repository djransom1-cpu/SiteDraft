package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.example.sitedraft.ui.canvas.Building
import com.example.sitedraft.ui.canvas.BuildingSettings
import com.example.sitedraft.ui.canvas.CanvasState
import com.example.sitedraft.ui.canvas.DerivedLayers
import com.example.sitedraft.ui.canvas.DrawingElement
import com.example.sitedraft.ui.canvas.ExteriorFinish
import com.example.sitedraft.ui.canvas.PlanSymbols
import com.example.sitedraft.ui.canvas.Structure
import com.example.sitedraft.ui.canvas.WallFinish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The brick band round a house with a jog (Dan, Dec 5, Practice Brick Ledge): 30' x 30' to the outside of the framing,
 * the north wall 25', a 5' x 5' jog out of the north-east corner, 2x6 walls framed the way Site Draft drew them (the
 * across walls run through, the up-and-down walls stop against them). The brick used to stop short at every outside
 * corner and start 6 1/2" inside the framing at the jog; it must run as one band 4" outside the framing.
 */
class BrickBandTest {
    // Inches, y down (north up). Outline: (0,0) (300,0) (300,60) (360,60) (360,360) (0,360).
    private val walls = listOf(
        Rect(0f, 0f, 300f, 5.5f),          // north, 25'
        Rect(294.5f, 5.5f, 300f, 60f),     // the jog's up-and-down wall
        Rect(294.5f, 60f, 360f, 65.5f),    // the jog's north-facing wall
        Rect(354.5f, 65.5f, 360f, 354.5f), // east
        Rect(0f, 354.5f, 360f, 360f),      // south
        Rect(0f, 5.5f, 5.5f, 354.5f)       // west
    )
    private val band = DerivedLayers.outsideBand(walls, 4f, 0.5f)

    private fun overlap(a: Rect, b: Rect): Float {
        val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return if (w > 0f && h > 0f) w * h else 0f
    }

    @Test
    fun `one strip per side of the outline`() {
        assertEquals(6, band.size)
    }

    @Test
    fun `the band covers exactly 4 inches round the outline, no gaps or overlaps`() {
        // Offset area of a square-cornered outline: perimeter x 4" plus 4" x 4" per outside corner less one per inside corner.
        val expected = 4f * 1440f + 16f * (5 - 1)
        assertEquals(expected, band.sumOf { (it.width * it.height).toDouble() }.toFloat(), 0.5f)
        for (i in band.indices) for (j in i + 1 until band.size) assertEquals(0f, overlap(band[i], band[j]), 0.01f)
    }

    @Test
    fun `every corner closes and the jog's brick is on the outside`() {
        val corners = listOf(Offset(-2f, -2f), Offset(302f, -2f), Offset(302f, 58f), Offset(362f, 58f), Offset(362f, 362f), Offset(-2f, 362f))
        for (c in corners) assertTrue("corner at $c", band.any { it.contains(c) })
        // None of it runs into the framing.
        for (b in band) for (w in walls) assertEquals("$b into $w", 0f, overlap(b, w), 0.01f)
    }

    @Test
    fun `the foundation makes the band for a brick house`() {
        val inch = 50f / 12f
        val els = walls.mapIndexed { i, r ->
            DrawingElement.Symbol(id = "w$i", symbolName = "2x6 Wall", category = PlanSymbols.WALLS, color = Color.White,
                center = Offset(r.center.x * inch, r.center.y * inch), size = Size(r.width * inch, r.height * inch))
        }
        val s = DerivedLayers.sync(CanvasState(elements = els,
            building = BuildingSettings(autoLayers = true, exterior = ExteriorFinish(main = WallFinish.BRICK))))
        val veneer = s.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.symbolName == Structure.BRICK_VENEER }
        val ledge = s.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.symbolName == Structure.BRICK_LEDGE }
        assertEquals(6, veneer.size)
        assertEquals(6, ledge.size)
        val area = veneer.sumOf { (it.size.width / inch * it.size.height / inch).toDouble() }.toFloat()
        assertEquals(4f * 1440f + 16f * 4f, area, 1f)
    }

    private val inchPx = 50f / 12f
    private val brickHouse = CanvasState(
        elements = walls.mapIndexed { i, r ->
            DrawingElement.Symbol(id = "w$i", symbolName = "2x6 Wall", category = PlanSymbols.WALLS, color = Color.White,
                center = Offset(r.center.x * inchPx, r.center.y * inchPx), size = Size(r.width * inchPx, r.height * inchPx))
        },
        building = BuildingSettings(autoLayers = true, exterior = ExteriorFinish(main = WallFinish.BRICK)))

    private fun rects(s: CanvasState, prefix: String) = s.elements.filterIsInstance<DrawingElement.Symbol>()
        .filter { it.id.startsWith(DerivedLayers.GEN_PREFIX + prefix) }
        .map { Rect((it.center.x - it.size.width / 2f) / inchPx, (it.center.y - it.size.height / 2f) / inchPx,
            (it.center.x + it.size.width / 2f) / inchPx, (it.center.y + it.size.height / 2f) / inchPx) }

    /** The area between the outline offset by [a] and by [b] (inches, outward positive): 4 more outside corners than inside. */
    private fun bandArea(a: Float, b: Float) = (b - a) * 1440f + (b * b - a * a) * 4f

    @Test
    fun `foundation walls and footings follow the jog, one piece per wall, no gaps or overlaps`() {
        val s = DerivedLayers.sync(brickHouse)
        val set = brickHouse.building
        val ledge = Building.brickLedgeIn(set)
        val t0 = Building.foundationWallIn(set)
        val p = Building.footingProjections(set).first
        val f = set.footingWidthIn + ledge
        for ((prefix, a, b) in listOf(Triple("fw:", -t0, ledge), Triple("ftg:", ledge + p - f, ledge + p))) {
            val pieces = rects(s, prefix)
            assertEquals(prefix, 6, pieces.size)
            assertEquals(prefix, bandArea(a, b), pieces.sumOf { (it.width * it.height).toDouble() }.toFloat(), 1f)
            for (i in pieces.indices) for (j in i + 1 until pieces.size) assertEquals("$prefix ${pieces[i]} ${pieces[j]}", 0f, overlap(pieces[i], pieces[j]), 0.01f)
        }
        // The jog's inside corner (300, 60): the foundation wall turns there, its inside face 11 5/8" in each way.
        val fw = rects(s, "fw:")
        assertTrue(fw.any { it.contains(Offset(300f - t0 / 2f, 60f + t0 / 2f)) })
    }

    @Test
    fun `a beam pocket in the foundation wall at each end of the beam`() {
        val s = DerivedLayers.sync(brickHouse)
        val pockets = s.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.symbolName == Structure.BEAM_POCKET }
        assertEquals(2, pockets.size)
        val fw = rects(s, "fw:")
        for (pk in pockets) {
            val c = Offset(pk.center.x / inchPx, pk.center.y / inchPx)
            assertTrue("$c in a foundation wall", fw.any { it.contains(c) })
        }
    }

    @Test
    fun `the first-floor framing stops at the jog's notch`() {
        val s = DerivedLayers.sync(brickHouse)
        val bay = s.elements.filterIsInstance<DrawingElement.Symbol>().single { it.symbolName == Structure.JOIST_BAY }
        val notches = Structure.notchRects(bay, inchPx)
        assertEquals(1, notches.size)
        // The notch, in the bay's frame: 5' x 5' in its north-east corner (the bay is 30' x 30' round its centre).
        val n = notches.single()
        assertEquals(120f, n.left / inchPx, 0.01f); assertEquals(-180f, n.top / inchPx, 0.01f)
        assertEquals(180f, n.right / inchPx, 0.01f); assertEquals(-120f, n.bottom / inchPx, 0.01f)
        // Nothing of the bay is drawn inside the notch.
        val inside = n.deflate(0.5f * inchPx)
        for (part in Structure.planParts(bay, bay.size.width, bay.size.height, inchPx)) when (part) {
            is com.example.sitedraft.ui.canvas.Shower.Part.Seg -> {
                val mid = Offset((part.a.x + part.b.x) / 2f, (part.a.y + part.b.y) / 2f)
                assertTrue("segment $part in the notch", !inside.contains(mid))
            }
            is com.example.sitedraft.ui.canvas.Shower.Part.Poly -> {
                val c = Offset(part.points.map { it.x }.average().toFloat(), part.points.map { it.y }.average().toFloat())
                assertTrue("outline $part in the notch", !inside.contains(c))
            }
            else -> {}
        }
        // No blocking runs into it either.
        val nPage = n.translate(bay.center).deflate(0.5f * inchPx)
        for (ld in s.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.symbolName == Structure.LADDER }) {
            val r = Rect(ld.center.x - ld.size.width / 2f, ld.center.y - ld.size.height / 2f, ld.center.x + ld.size.width / 2f, ld.center.y + ld.size.height / 2f)
            assertEquals("${ld.id} into the notch", 0f, overlap(r, nPage), 0.01f)
        }
    }
}
