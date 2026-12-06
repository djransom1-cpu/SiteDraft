package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.example.sitedraft.ui.canvas.CanvasState
import com.example.sitedraft.ui.canvas.ClaudePicture
import com.example.sitedraft.ui.canvas.DrawingElement
import com.example.sitedraft.ui.canvas.FloorPlan
import com.example.sitedraft.ui.canvas.Building
import com.example.sitedraft.ui.canvas.HvacCode
import com.example.sitedraft.ui.canvas.HvacDucts
import com.example.sitedraft.ui.canvas.HvacSchedules
import com.example.sitedraft.ui.canvas.Layers
import com.example.sitedraft.ui.canvas.HvacSettings
import com.example.sitedraft.ui.canvas.Mep
import com.example.sitedraft.ui.canvas.PlanSymbols
import com.example.sitedraft.ui.canvas.Structure
import com.example.sitedraft.ui.canvas.boundingRect
import com.example.sitedraft.ui.canvas.SheetSetBuilder
import com.example.sitedraft.ui.canvas.inchesToPx
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** HVAC to code (Dan, Dec 2): register counts, placement under windows, returns up high, tonnage. */
class HvacCodeTest {
    private val base = CanvasState(projectName = "Hvac")
    private val inch = base.inchesToPx(1f)

    private fun wall(id: String, l: Float, t: Float, r: Float, b: Float) = DrawingElement.Symbol(
        id = id, symbolName = FloorPlan.INTERIOR_WALL, category = PlanSymbols.WALLS, color = Color.White,
        center = Offset((l + r) / 2f * inch, (t + b) / 2f * inch), size = Size((r - l) * inch, (b - t) * inch)
    )
    private fun label(text: String, x: Float, y: Float) =
        DrawingElement.Text(text = text, topLeft = Offset(x * inch, y * inch), fontSize = 14f, color = Color.White)

    /** A bedroom 139 1/2" x 168" inside, a door in the south wall, a 4' window in the middle of the north wall. */
    private fun bedroom(): CanvasState {
        val walls = listOf(wall("n", 0f, 0f, 148.5f, 4.5f), wall("s", 0f, 172.5f, 148.5f, 177f),
            wall("w", 0f, 0f, 4.5f, 177f), wall("e", 144f, 0f, 148.5f, 177f))
        val door = DrawingElement.Symbol(id = "door", symbolName = "Door 3'-0\"", category = PlanSymbols.DOORS_WINDOWS, color = Color.White,
            center = Offset((4.5f + 30f + 18f) * inch, (174.75f - 18f) * inch), size = Size(36f * inch, 36f * inch))
        val window = DrawingElement.Symbol(id = "win", symbolName = "Window 4'-0\"", category = PlanSymbols.DOORS_WINDOWS, color = Color.White,
            center = Offset(100f * inch, 2.25f * inch), size = Size(48f * inch, 4.5f * inch))
        return base.copy(elements = walls + door + window + label("BEDROOM 2", 40f, 60f))
    }

    private fun hv(s: CanvasState) = s.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.category == Mep.HVAC }

    @Test
    fun `one register per 100 sq ft, every room one first, the extras to the room with the most air per register`() {
        // Dan: 1800 sq ft = 18 registers.
        assertEquals(18, HvacCode.registerCounts(List(18) { 100f }).sum())
        // 600 + 150 + 50: 8 in all; each gets one, then the big room takes extras until the 150 sq ft room carries more per register.
        assertEquals(listOf(5, 2, 1), HvacCode.registerCounts(listOf(600f, 150f, 50f)))
        // Tiny rooms still get one each even when the total is less.
        assertEquals(listOf(1, 1, 1), HvacCode.registerCounts(listOf(40f, 40f, 40f)))
    }

    @Test
    fun `tons at 500 sq ft a ton, up to the half ton`() {
        assertEquals(3.5f, HvacCode.tons(1556f, 500f))
        assertEquals(3f, HvacCode.tons(1500f, 500f))
        assertEquals(4f, HvacCode.tons(1556f, 400f))
        assertEquals(1.5f, HvacCode.tons(300f, 500f))
    }

    @Test
    fun `return grilles are sized to the air`() {
        assertEquals(Mep.RETURN_6X14, HvacCode.returnFor(150f))
        assertEquals(Mep.RETURN_6X30, HvacCode.returnFor(300f))
        assertEquals(Mep.RETURN_12X30, HvacCode.returnFor(5000f))
    }

    @Test
    fun `a bedroom gets its registers under the window, a return 7 foot up on an inside wall, and the equipment`() {
        val out = HvacCode.apply(bedroom())
        val s = hv(out)
        val regs = s.filter { it.symbolName.startsWith("Floor Register") }
        // 139.5" x 168" = 163 sq ft: 2 registers.
        assertEquals(2, regs.size)
        // One under the window (north wall, x = 100"), both near the outside walls.
        assertTrue(regs.any { abs(it.center.x / inch - 100f) < 2f && it.center.y / inch < 12f })
        assertTrue(regs.all { it.properties[Mep.CFM] != null })
        val ret = s.single { it.symbolName.startsWith("Return Grille") }
        assertEquals(HvacCode.RETURN_H, ret.properties[Mep.MOUNT_H])
        assertEquals(1, s.count { it.symbolName == Mep.FURNACE })
        assertEquals(1, s.count { it.symbolName == Mep.CONDENSER })
        // Again: the same, not doubled.
        assertEquals(s.size, hv(HvacCode.apply(out)).size)
    }

    @Test
    fun `a register moved by hand stays and counts`() {
        val out = HvacCode.apply(bedroom())
        val reg = hv(out).first { it.symbolName.startsWith("Floor Register") }
        val moved = out.copy(elements = out.elements.map { if (it.id == reg.id) (it as DrawingElement.Symbol).copy(center = it.center + Offset(20f * inch, 0f)) else it })
        val again = hv(HvacCode.apply(moved))
        assertEquals(2, again.count { it.symbolName.startsWith("Floor Register") })
        assertTrue(again.any { it.id == reg.id })
    }

    @Test
    fun `more sq ft per ton means fewer tons`() {
        val a = HvacCode.apply(bedroom().copy(hvac = HvacSettings(sqftPerTon = 500f)))
        assertEquals(1.5f, hv(a).first { it.symbolName == Mep.FURNACE }.properties[HvacCode.TONS])
    }

    @Test
    fun `a bath gets a toe-kick register under its vanity, not a floor register`() {
        val st = bedroom()
        val vanity = DrawingElement.Symbol(id = "van", symbolName = "Vanity 36\"", category = PlanSymbols.CABINETS, color = Color.White,
            center = Offset(40f * inch, (4.5f + 10.5f) * inch), size = Size(36f * inch, 21f * inch))
        val bath = st.copy(elements = st.elements.map { if (it is DrawingElement.Text) it.copy(text = "BATH") else it } + vanity)
        val s = hv(HvacCode.apply(bath))
        assertTrue(s.none { it.symbolName.startsWith("Floor Register") })
        val tk = s.filter { it.symbolName == Mep.TOE_KICK_3X12 }
        assertTrue(tk.isNotEmpty())
        // In the toe kick: at the vanity front (21" deep from the wall face at 4.5"), 1 1/2" back.
        assertTrue(abs(tk.first().center.y / inch - (4.5f + 21f - 1.5f)) < 0.5f)
        assertTrue(abs(tk.first().center.x / inch - 40f) < 0.5f)
    }

    @Test
    fun `branches are 6 inch, 7 inch over 100 CFM, and mains step down as the air comes off`() {
        assertEquals("Round Duct 6\"", HvacDucts.branchFor(100f))
        assertEquals("Round Duct 7\"", HvacDucts.branchFor(101f))
        // A whole house's 1600 CFM needs a big main; the last 100 CFM the smallest.
        assertTrue((Mep.ductRound(HvacDucts.trunkFor(1600f)) ?: 0f) >= Mep.roundFor(1600f))
        assertEquals("Duct Trunk 8x12", HvacDucts.trunkFor(100f))
    }

    @Test
    fun `under the bedroom a branch per register in a joist bay with a takeoff and damper, a panned joist to the return`() {
        val out = HvacCode.apply(bedroom())
        val ducts = hv(out).filter { Layers.layerOf(it, out).id == Building.DUCTS }
        val regs = hv(out).filter { it.symbolName.startsWith("Floor Register") }
        val branches = ducts.filter { Mep.roundSize(it.symbolName) != null }
        assertEquals(regs.size, branches.size)
        assertEquals(regs.size, ducts.count { it.symbolName == Mep.TAKEOFF })
        assertEquals(regs.size, ducts.count { it.symbolName == Mep.DAMPER })
        assertTrue(ducts.any { Mep.trunkSize(it.symbolName) != null })
        assertEquals(1, ducts.count { it.symbolName == Mep.PANNED_JOIST })
        // The furnace is down in the basement with the ducts.
        assertTrue(ducts.any { it.symbolName == Mep.FURNACE })
        // The room is taller than wide: the beam runs north-south, the joists east-west, so each branch runs east-west
        // down the middle of a 16" bay (8" + 16" k from the layout's start).
        for (b in branches) {
            assertEquals(0f, b.rotation)
            val y = b.center.y / inch
            assertTrue("branch at y=$y", abs(((y - 8f) % 16f + 16f) % 16f) < 0.5f || abs(((y - 8f) % 16f + 16f) % 16f - 16f) < 0.5f)
        }
    }

    @Test
    fun `the equipment schedule lists the bath fans and the hood with their air, and make-up air`() {
        val st = bedroom()
        val bath = st.copy(elements = st.elements.map { if (it is DrawingElement.Text) it.copy(text = "BATH") else it } +
            DrawingElement.Symbol(id = "fan", symbolName = Mep.BATH_FAN, category = Mep.ELECTRICAL, color = Color.White,
                center = Offset(70f * inch, 90f * inch), size = Size(12f * inch, 12f * inch)) +
            DrawingElement.Symbol(id = "hood", symbolName = "Island Hood 42\"", category = PlanSymbols.HOODS, color = Color.White,
                center = Offset(70f * inch, 60f * inch), size = Size(42f * inch, 24f * inch)))
        val rows = HvacSchedules.equipmentRows(bath).map { it.cells }
        // 139.5" x 168" = 163 sq ft: past the 150 CFM fan, the biggest.
        assertEquals("150 CFM", rows.first { it[0] == "EF-1" }[3])
        // An island hood, 150 CFM a foot: 3 1/2' = 525, so make-up air is required.
        assertEquals("530 CFM", rows.first { it[0] == "RH-1" }[3])
        assertTrue(rows.first { it[0] == "MUA-1" }[4].startsWith("Required"))
    }

    /** A wide room 300" x 150" inside walls, a window in the north wall at x = 150, a floor opening (stairs) right below it. */
    private fun wideWithStairs(): CanvasState {
        val walls = listOf(wall("n", 0f, 0f, 300f, 4.5f), wall("s", 0f, 145.5f, 300f, 150f),
            wall("w", 0f, 0f, 4.5f, 150f), wall("e", 295.5f, 0f, 300f, 150f))
        val window = DrawingElement.Symbol(id = "win", symbolName = "Window 3'-0\"", category = PlanSymbols.DOORS_WINDOWS, color = Color.White,
            center = Offset(150f * inch, 2.25f * inch), size = Size(36f * inch, 4.5f * inch))
        val opening = DrawingElement.Symbol(id = "open", symbolName = Structure.OPENING, category = Structure.FRAMING, color = Color.White,
            center = Offset(150f * inch, 45f * inch), size = Size(40f * inch, 40f * inch), layerId = "floor1-structural")
        return base.copy(elements = walls + window + opening + label("FAMILY", 100f, 90f))
    }

    @Test
    fun `ducts stay out of the stair opening, the beam and the foundation walls`() {
        val out = HvacCode.apply(wideWithStairs())
        val ducts = hv(out).filter { Layers.layerOf(it, out).id == Building.DUCTS }
        val opening = out.elements.first { it.id == "open" }.boundingRect()
        val runs = ducts.filter { Mep.roundSize(it.symbolName) != null || Mep.trunkSize(it.symbolName) != null || it.symbolName == Mep.PANNED_JOIST }
        // Dan: around the stairs, up the first open bay, then below the joists over to the register.
        assertTrue(runs.none { HvacDucts.rectOf(it).overlaps(opening) })
        assertTrue(ducts.any { (it.properties[HvacDucts.BELOW_JOISTS] ?: 0f) >= 1f })
        // No main crosses the beam line (the room's middle, y = 75"), and nothing is in the 8" foundation walls.
        val beamY = 75f * inch
        for (t in ducts.filter { Mep.trunkSize(it.symbolName) != null }) assertTrue(t.symbolName, HvacDucts.rectOf(t).top > beamY || HvacDucts.rectOf(t).bottom < beamY)
        // Dan, Dec 2: a branch over the beam comes off the top of the main; no takeoff or damper sits on the beam.
        for (t in ducts.filter { it.symbolName == Mep.TAKEOFF || it.symbolName == Mep.DAMPER }) {
            val r = HvacDucts.rectOf(t)
            assertTrue(t.symbolName, r.top > beamY || r.bottom < beamY)
        }
        assertTrue(ducts.any { it.symbolName == Mep.TAKEOFF && (it.properties[HvacDucts.TOP_TAKEOFF] ?: 0f) >= 1f })
        val inside = HvacDucts.insideFoundation(out, androidx.compose.ui.geometry.Rect(0f, 0f, 300f * inch, 150f * inch))
        for (t in ducts.filter { Mep.trunkSize(it.symbolName) != null || it.symbolName == Mep.END_CAP }) {
            assertTrue(t.symbolName, HvacDucts.rectOf(t).left >= inside.left - 0.5f && HvacDucts.rectOf(t).right <= inside.right + 0.5f)
        }
    }

    /** Not a check: Practice House laid out, pictured to build/hvac-practice-house.png and its notes to the .txt. */
    @Test
    fun `picture HVAC on Practice House`() {
        val st = Json { ignoreUnknownKeys = true }.decodeFromString(CanvasState.serializer(), File("src/desktopTest/fixtures/practice_house.json").readText())
        val out = HvacCode.apply(st)
        val report = StringBuilder()
        HvacCode.zones(st).forEach { report.appendLine("${it.room.name} ${if (it.main) "" else "(part) "}${it.sqft.toInt()} sq ft") }
        HvacCode.lastNotes.forEach { report.appendLine(it) }
        for (s in hv(out)) report.appendLine("${s.symbolName} at ${(s.center.x / inch).toInt()},${(s.center.y / inch).toInt()} cfm=${s.properties[Mep.CFM]}")
        File("build/hvac-practice-house.txt").writeText(report.toString())
        File("build/hvac-practice-house.png").writeBytes(ClaudePicture.render(out, "plan", 9000).png)
        // The basement: the first floor's walls for reference, the ducts under them.
        val below = out.copy(activeLayerId = Building.DUCTS, elements = out.elements.filter { e -> Layers.layerOf(e, out).id == Building.DUCTS ||
            (e is DrawingElement.Symbol && e.category == PlanSymbols.WALLS) })
        // The sheets: M-0 notes and schedules, M-1 the basement duct plan, M-2 the first floor's registers.
        val set = SheetSetBuilder.build(out.copy(sheetGroups = listOf(SheetSetBuilder.Group.MECHANICAL.name)))
        val m = set.sheets.filter { it.number.startsWith("M-") }.associate { it.number to it.title }
        report.appendLine(m.toString())
        File("build/hvac-practice-house.txt").writeText(report.toString())
        assertEquals("Mechanical Notes and Schedules", m["M-0"])
        assertEquals("Basement Duct Plan", m["M-1"])
        assertEquals("First floor Mechanical Plan", m["M-2"])
        val withSheets = out.copy(sheets = set.sheets)
        for (n in listOf("M-0", "M-1")) File("build/hvac-practice-$n.png").writeBytes(ClaudePicture.render(withSheets, n, 5000).png)
        File("build/hvac-practice-basement.png").writeBytes(ClaudePicture.render(below, "plan", 9000).png)
        assertTrue(hv(out).count { it.symbolName.startsWith("Floor Register") } >= 11)
    }
}
