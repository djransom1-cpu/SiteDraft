package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.sitedraft.ui.canvas.*
import com.example.sitedraft.ui.canvas.DetailKit.drawDetail
import com.example.sitedraft.ui.canvas.WallSection.drawSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Brick in the wall sections (Dan, Nov 28: the wall section didn't show brick on a brick house). */
class BrickSectionTest {
    private val brick = BuildingSettings(exterior = ExteriorFinish(main = WallFinish.BRICK, cornerTrimIn = 0f))
    private val skirt = BuildingSettings(exterior = ExteriorFinish(main = WallFinish.LAP, wainscot = WallFinish.BRICK, wainscotHeightIn = 36f))
    private val lap = BuildingSettings()
    private val stone = BuildingSettings(exterior = ExteriorFinish(main = WallFinish.STONE, cornerTrimIn = 0f))
    private val stoneSkirt = BuildingSettings(exterior = ExteriorFinish(main = WallFinish.LAP, wainscot = WallFinish.STONE, wainscotHeightIn = 36f))

    private fun typical(b: BuildingSettings) = WallSection.geometry(CanvasState(building = b)).notes.map { it.text }
    private fun house(b: BuildingSettings) = WallSections.house(CanvasState(building = b)).notes.map { it.text }

    @Test fun `typical wall section - brick house`() {
        val n = typical(brick)
        assertTrue(n.toString(), n.any { it == "BRICK VENEER" })
        assertTrue(n.any { it.startsWith("4\" BRICK LEDGE AT GRADE") })
        assertTrue(n.any { it.startsWith("THROUGH-WALL FLASHING") })
        assertTrue(n.any { it.startsWith("CORR. METAL BRICK TIES") })
        assertTrue(n.any { it == "1\" AIR SPACE" })
        assertFalse(n.any { it == "SIDING" })
        // The footing is wider by the ledge, as on the foundation plan.
        assertTrue(n.any { it.startsWith("${formatInches(brick.footingWidthIn + 4f)}\" x") })
    }

    @Test fun `typical wall section - brick skirt with siding above`() {
        val n = typical(skirt)
        assertTrue(n.any { it == "BRICK VENEER" })
        assertTrue(n.any { it == "STONE SILL" })
        assertTrue(n.any { it.startsWith("4\" BRICK LEDGE") })
    }

    @Test fun `siding house - no brick, no ledge`() {
        val n = typical(lap)
        assertFalse(n.any { it.contains("BRICK") })
        assertTrue(n.any { it == "SIDING" })
        assertEquals(0f, Building.brickLedgeIn(lap))
    }

    @Test fun `a brick or stone skirt gets the ledge on the foundation plan too`() {
        assertEquals(4f, Building.brickLedgeIn(skirt))
        assertEquals(4f, Building.brickLedgeIn(BuildingSettings(exterior = ExteriorFinish(wainscot = WallFinish.STONE))))
        assertEquals(4f, Building.brickLedgeIn(brick))
    }

    @Test fun `exterior wall section - brick house, notes once`() {
        val n = house(brick)
        assertEquals(n.toString(), 1, n.count { it == "BRICK VENEER" })
        assertEquals(1, n.count { it.startsWith("THROUGH-WALL FLASHING") })
        assertTrue(n.any { it.startsWith("4\" BRICK LEDGE") })
        assertFalse(n.any { it.startsWith("SIDING") })
        val s = house(skirt)
        assertTrue(s.toString(), s.any { it == "STONE SILL" })
        assertTrue(s.any { it.startsWith("SIDING OVER HOUSE WRAP") })
    }

    @Test fun `stone is adhered - no air space, no ties, still on the ledge`() {
        for (n in listOf(typical(stone), house(stone))) {
            assertTrue(n.toString(), n.any { it.contains("ADHERED STONE VENEER, NO AIR SPACE") })
            assertTrue(n.any { it.startsWith("4\" BRICK LEDGE") })
            assertTrue(n.any { it == "WEEP SCREED ON LEDGE" })
            assertFalse(n.any { it.contains("AIR SPACE") && !it.contains("NO AIR SPACE") })
            assertFalse(n.any { it.contains("BRICK TIES") || it == "BRICK VENEER" })
        }
        assertEquals(1, house(stone).count { it.contains("ADHERED STONE") })
        val sk = typical(stoneSkirt)
        assertTrue(sk.any { it.contains("ADHERED STONE") })
        assertTrue(sk.any { it == "STONE SILL" })
        // Stone sits on the wrap, 4" out; brick 1" off it, 3 5/8" out.
        assertEquals(-(0.4375f + 0.15f + 4f), BrickVeneer.outerX(stone), 0.001f)
        assertEquals(-(0.4375f + 1f + 3.625f), BrickVeneer.outerX(brick), 0.001f)
    }

    @Test fun `overhang is measured past the masonry face (Dan, Nov 28)`() {
        assertEquals(16.5f, Building.eaveFromFramingIn(brick, 12f), 0.001f)   // Dan: add 4-1/2" for the brick
        assertEquals(12f + 0.4375f + 0.15f + 4f, Building.eaveFromFramingIn(stone, 12f), 0.001f)
        assertEquals(12f, Building.eaveFromFramingIn(lap, 12f), 0.001f)
        assertEquals(12f, Building.eaveFromFramingIn(skirt, 12f), 0.001f)   // a skirt doesn't move the eave
        val label = { b: BuildingSettings -> OverhangDetail.geometry(CanvasState(building = b.copy(roof = RoofSettings()))).parts
            .filterIsInstance<Shower.Part.Label>().map { it.text }.first { it.contains("OVERHANG") } }
        assertEquals("12\" OVERHANG PAST BRICK", label(brick))
        assertEquals("12\" OVERHANG", label(lap))
        // The frieze (Dan, Nov 28: depends on the architect, he prefers it): a 1x6 on every house by default, none at 0.
        val frieze = { b: BuildingSettings, w: Float -> OverhangDetail.geometry(CanvasState(building = b.copy(roof = RoofSettings(friezeIn = w)))).notes.map { it.text }.filter { it.endsWith("FRIEZE") } }
        assertEquals(listOf("1x6 FRIEZE"), frieze(brick, 5.5f)); assertEquals(listOf("1x6 FRIEZE"), frieze(stone, 5.5f)); assertEquals(listOf("1x6 FRIEZE"), frieze(lap, 5.5f))
        assertEquals(listOf("1x4 FRIEZE"), frieze(lap, 3.5f))
        assertTrue(frieze(lap, 0f).isEmpty()); assertTrue(frieze(brick, 0f).isEmpty())
        // Eaves and rakes (Dan, Nov 28): on the roof plan, a brick house's roof edge is 4-1/2" further out all round.
        val base: CanvasState = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(CanvasState.serializer(), File("src/desktopTest/fixtures/practice_run1.json").readText())
        fun eave(b: BuildingSettings): androidx.compose.ui.geometry.Rect {
            val st = base.copy(building = base.building.copy(exterior = b.exterior, roof = RoofSettings()))
            return RoofPlan.geometry(st, st.building.roof!!)!!.eave
        }
        val k = base.inchesToPx(1f)
        val e0 = eave(lap); val e1 = eave(brick)
        assertEquals(4.5f, (e0.left - e1.left) / k, 0.05f)     // a gable rake (default roof: gable ends)
        assertEquals(4.5f, (e0.top - e1.top) / k, 0.05f)       // an eave
        assertEquals(4.5f, (e1.right - e0.right) / k, 0.05f)
        assertEquals(4.5f, (e1.bottom - e0.bottom) / k, 0.05f)
    }

    @Test fun `render brick section previews`() {
        val out = File("build/previews").apply { mkdirs() }
        for ((name, b) in listOf("wallsection-brick.png" to brick, "wallsection-skirt.png" to skirt, "wallsection-stone.png" to stone)) {
            val st = CanvasState(building = b)
            val (pw, ph) = WallSection.paperSizeIn(st, 12)
            val dpi = 120f
            val w = (pw * dpi).toInt() + 40; val h = (ph * dpi).toInt() + 40
            val bmp = ImageBitmap(w, h)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bmp), Size(w.toFloat(), h.toFloat())) {
                drawRect(Color.White); drawSection(st, Offset(w / 2f, h / 2f), dpi, 12)
            }
            ImageIO.write(bmp.toAwtImage(), "png", File(out, name))
        }
        for ((name, b) in listOf("extwall-brick.png" to brick, "extwall-skirt.png" to skirt, "extwall-stone.png" to stone)) {
            val g = WallSections.house(CanvasState(building = b))
            val dpi = 120f
            val w = (g.extent.width / 16f * dpi).toInt() + 40; val h = (g.extent.height / 16f * dpi).toInt() + 40
            val bmp = ImageBitmap(w, h)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bmp), Size(w.toFloat(), h.toFloat())) {
                drawRect(Color.White); drawDetail(g, Offset(w / 2f, h / 2f), dpi, 16, Color.Black)
            }
            ImageIO.write(bmp.toAwtImage(), "png", File(out, name))
        }
    }
}
