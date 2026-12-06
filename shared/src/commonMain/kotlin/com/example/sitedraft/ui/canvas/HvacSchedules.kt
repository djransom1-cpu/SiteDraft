package com.example.sitedraft.ui.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.roundToInt

/**
 * The M-0 sheet's tables (Dan, Dec 2: "M-0 would be notes like a cfm and equipment schedule and other notes"), read off
 * the mechanical layers: the air by room, the equipment and mains, and the mechanical notes.
 */
object HvacSchedules {
    private val AIR_COLS = listOf("ROOM" to 2.2f, "SUPPLY REGISTERS" to 2.6f, "CFM" to 0.9f, "BRANCH" to 1.6f, "RETURN" to 2.4f)
    private val EQUIP_COLS = listOf("MARK" to 0.8f, "EQUIPMENT" to 1.9f, "SIZE" to 2.4f, "AIR" to 1.2f, "NOTES" to 4.2f)
    private val NOTE_COLS = listOf("#" to 0.4f, "MECHANICAL NOTES" to 9.6f)

    private val supplies = setOf(Mep.REG_4X10, Mep.REG_4X12, Mep.WALL_REG_6X12, Mep.TOE_KICK_3X12)
    private fun hvac(state: CanvasState) = state.elements.filterIsInstance<DrawingElement.Symbol>().filter { it.category == Mep.HVAC }
    private fun cfm(s: DrawingElement.Symbol) = s.properties[Mep.CFM]?.takeIf { it > 0f } ?: 0f
    private fun size(name: String) = name.substringAfterLast(' ')

    /** Room by room: its registers, their air, the branches feeding them, its returns. The totals last. */
    fun airRows(state: CanvasState): List<ScheduleTable.Row> {
        val all = hvac(state)
        val regs = all.filter { it.symbolName in supplies }
        val rets = all.filter { it.symbolName.startsWith("Return Grille") }
        if (regs.isEmpty() && rets.isEmpty()) return emptyList()
        val byRoom = (regs + rets).groupBy { ScheduleTable.roomOf(it, state) }
        fun counted(list: List<DrawingElement.Symbol>) = list.groupBy { size(it.symbolName) + if (it.symbolName == Mep.TOE_KICK_3X12) " toe kick" else if (it.symbolName == Mep.WALL_REG_6X12) " wall" else "" }
            .entries.joinToString(", ") { (k, v) -> "${v.size} - $k" }
        val rows = byRoom.entries.sortedByDescending { (_, l) -> l.sumOf { cfm(it).toDouble() } }.map { (room, list) ->
            val rs = list.filter { it.symbolName in supplies }
            val branch = rs.groupBy { HvacDucts.branchFor(cfm(it).takeIf { c -> c > 0f } ?: 100f) }.entries
                .joinToString(", ") { (k, v) -> "${v.size} - ${Mep.roundSize(k)!!.toInt()}\" Ø" }
            ScheduleTable.Row(listOf(room, counted(rs), rs.sumOf { cfm(it).toDouble() }.roundToInt().toString(), branch,
                counted(list.filter { it.symbolName.startsWith("Return Grille") })))
        }
        val total = ScheduleTable.Row(listOf("TOTAL", "${regs.size} registers", regs.sumOf { cfm(it).toDouble() }.roundToInt().toString(), "",
            "${rets.size} grilles, ${rets.sumOf { HvacCode.returnCfm(it.symbolName).toDouble() }.roundToInt()} CFM"), bold = true)
        return rows + total
    }

    /** The furnace, the AC and the two mains. */
    fun equipmentRows(state: CanvasState): List<ScheduleTable.Row> {
        val all = hvac(state)
        val out = mutableListOf<ScheduleTable.Row>()
        val furnace = all.firstOrNull { it.symbolName == Mep.FURNACE }
        val ac = all.firstOrNull { it.symbolName == Mep.CONDENSER }
        val tons = (furnace ?: ac)?.properties?.get(HvacCode.TONS)?.takeIf { it > 0f }
        val supply = all.filter { it.symbolName in supplies }.sumOf { cfm(it).toDouble() }.roundToInt()
        if (furnace != null) out += ScheduleTable.Row(listOf("F-1", "Furnace",
            tons?.let { "${HvacCode.fmtTons(it)} ton blower" } ?: "",
            tons?.let { "${(it * 400f).roundToInt()} CFM" } ?: "",
            (if ((furnace.properties[HvacCode.BELOW] ?: 0f) >= 0.5f || furnace.layerId == Building.DUCTS) "In the basement. " else "") +
                "Heating size by Manual J / S"))
        if (ac != null) out += ScheduleTable.Row(listOf("AC-1", "AC condenser",
            ac.properties[HvacCode.TONS]?.takeIf { it > 0f }?.let { "${HvacCode.fmtTons(it)} ton (${(it * 12000f).roundToInt()} BTU/h)" } ?: "",
            "", "Outside on a pad, matched to F-1's coil"))
        // The two mains, as HVAC to code tagged them.
        val panned = all.count { it.symbolName == Mep.PANNED_JOIST }
        for (main in listOf(HvacDucts.SUPPLY_MAIN, HvacDucts.RETURN_MAIN)) {
            val g = all.filter { Mep.trunkSize(it.symbolName) != null && it.properties[HvacDucts.MAIN] == main }
            if (g.isEmpty()) continue
            val isReturn = main == HvacDucts.RETURN_MAIN
            val sizes = g.sortedByDescending { Mep.ductRound(it.symbolName) ?: 0f }.map { p -> Mep.trunkSize(p.symbolName)!!.let { (h, w) -> "${w.toInt()}x${h.toInt()}" } }.distinct()
            out += ScheduleTable.Row(listOf(if (isReturn) "RM" else "SM", if (isReturn) "Return main" else "Supply main",
                if (sizes.size > 1) "${sizes.first()} to ${sizes.last()}" else sizes.first(), "${g.maxOf { cfm(it) }.roundToInt()} CFM",
                if (isReturn) "Along the beam; $panned panned joist bays to the grilles" else "Along the beam; round branches, a damper at each takeoff"))
        }
        if (out.none { it.cells.firstOrNull() == "SM" } && supply > 0)
            out += ScheduleTable.Row(listOf("SM", "Supply main", "", "$supply CFM", "Not laid out yet: HVAC to code on the first floor"))
        out += exhaustRows(state)
        return out
    }

    /** Standard bath fan sizes, CFM. */
    private val fanSizes = listOf(50, 80, 110, 150)

    /**
     * A bath fan's air (Dan, Dec 2: "we need exhaust fan cfm"): set on the fan (CFM), else 1 CFM per sq ft of its room
     * up to the next standard fan, 50 at least (IRC M1505.4.4: 50 CFM intermittent).
     */
    fun bathFanCfm(fan: DrawingElement.Symbol, state: CanvasState): Int {
        fan.properties[Mep.CFM]?.takeIf { it > 0f }?.let { return it.roundToInt() }
        val inch = state.inchesToPx(1f)
        val room = ElectricalCode.rooms(state.copy(activeLayerId = Layers.layerOf(fan, state).id)).firstOrNull { it.contains(fan.center) }
        val sqft = room?.shape?.sumOf { (it.width / inch * it.height / inch / 144f).toDouble() }?.toFloat() ?: 0f
        return fanSizes.firstOrNull { it >= sqft } ?: fanSizes.last()
    }

    /**
     * A range hood's air: set on the hood (CFM), else the usual 100 CFM per foot of hood on a wall, 150 over an island
     * (open on all sides).
     */
    fun hoodCfm(hood: DrawingElement.Symbol, state: CanvasState): Int {
        hood.properties[Mep.CFM]?.takeIf { it > 0f }?.let { return it.roundToInt() }
        val ft = hood.size.width / state.inchesToPx(1f) / 12f
        return ((if (hood.symbolName.startsWith("Island")) 150f else 100f) * ft / 10f).roundToInt() * 10
    }

    /** The exhaust (Dan, Dec 2): bath fans, the range hood, the dryer vent, and the make-up air. */
    fun exhaustRows(state: CanvasState): List<ScheduleTable.Row> {
        val syms = state.elements.filterIsInstance<DrawingElement.Symbol>()
        val out = mutableListOf<ScheduleTable.Row>()
        val fans = syms.filter { it.symbolName == Mep.BATH_FAN || it.symbolName == Mep.BATH_FAN_LIGHT }
        fans.forEachIndexed { i, f ->
            out += ScheduleTable.Row(listOf("EF-${i + 1}", if (f.symbolName == Mep.BATH_FAN) "Bath exhaust fan" else "Bath fan / light",
                ScheduleTable.roomOf(f, state), "${bathFanCfm(f, state)} CFM", "Ducted to outside, 4\" min; 50 CFM min (IRC M1505.4.4)"))
        }
        val hoods = syms.filter { it.category == PlanSymbols.HOODS }
        var bigHood = false
        hoods.forEachIndexed { i, h ->
            val c = hoodCfm(h, state)
            if (c > 400) bigHood = true
            out += ScheduleTable.Row(listOf("RH-${i + 1}", "Range hood", h.symbolName, "$c CFM", "Ducted to outside, not into the attic or a wall (IRC M1503.3)"))
        }
        if (syms.any { it.symbolName == "Dryer" }) out += ScheduleTable.Row(listOf("DV-1", "Dryer vent", "4\" rigid metal", "",
            "To outside with a back-draft damper; 35 ft max less fittings (IRC M1502.4.5.1)"))
        if (hoods.isNotEmpty()) out += ScheduleTable.Row(listOf("MUA-1", "Make-up air", "Motorized damper", "",
            if (bigHood) "Required: hood over 400 CFM (IRC M1503.6); opens with the hood" else "Opens with the hood (required over 400 CFM, IRC M1503.6)"))
        return out
    }


    /** The notes, a line a row, long ones carried on to the next row. */
    fun noteRows(state: CanvasState): List<ScheduleTable.Row> {
        val s = state.hvac
        val notes = listOf(
            "Sized by rule of thumb: ${fmt(s.cfmPerSqft)} CFM per sq ft, about ${s.cfmPerRegister.roundToInt()} CFM a supply register, " +
                "${s.sqftPerTon.roundToInt()} sq ft a ton. Verify with ACCA Manual J (loads), S (equipment) and D (ducts): IRC M1401.3, M1601.1.",
            "Supply registers on the floor at outside walls, under the windows. Baths: a 3x12 toe-kick register under the vanity, none in the floor or tub.",
            "Supply main follows the beam. Round branches run in the joist bays, in line with the joists: 6\", 7\" over 100 CFM.",
            "A volume damper in every branch near its takeoff; balance the air room by room at start-up.",
            "Returns: one in each bedroom and in the main areas, on inside walls, 7'-0\" to the bottom of the grille. " +
                "Main return duct with panned joist bays to the grilles.",
            "Ducts sized at 0.10\" w.c. per 100 ft; 0.5\" w.c. total external static pressure.",
            "Seal all duct joints and seams (IRC M1601.4.1). Insulate ducts outside the conditioned space (IRC N1103.3).",
            "Bath fans, range hood and dryer vent ducted to the outside. Provide make-up air (required for a hood over 400 CFM, IRC M1503.6).",
            "Furnace in the basement at the end of the house; condensate to a drain. AC condenser outside on a pad."
        )
        val out = mutableListOf<ScheduleTable.Row>()
        notes.forEachIndexed { i, n -> wrap(n, 110).forEachIndexed { k, line -> out += ScheduleTable.Row(listOf(if (k == 0) "${i + 1}" else "", line)) } }
        return out
    }

    private fun fmt(f: Float) = if (f % 1f == 0f) f.toInt().toString() else f.toString()

    private fun wrap(text: String, chars: Int): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        for (w in text.split(' ')) {
            if (line.isNotEmpty() && line.length + 1 + w.length > chars) { out += line; line = w } else line = if (line.isEmpty()) w else "$line $w"
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    fun sizeIn(kind: SheetViewKind, state: CanvasState, size: Float): Size? = when (kind) {
        SheetViewKind.HVAC_AIR_SCHEDULE -> ScheduleTable.sizeIn(AIR_COLS, airRows(state).size, size)
        SheetViewKind.HVAC_EQUIPMENT_SCHEDULE -> ScheduleTable.sizeIn(EQUIP_COLS, equipmentRows(state).size, size)
        SheetViewKind.HVAC_NOTES -> ScheduleTable.sizeIn(NOTE_COLS, noteRows(state).size, size)
        else -> null
    }

    fun DrawScope.drawHvac(kind: SheetViewKind, state: CanvasState, topLeft: Offset, dpi: Float, size: Float) = with(ScheduleTable) {
        when (kind) {
            SheetViewKind.HVAC_AIR_SCHEDULE -> drawTable("AIR DISTRIBUTION (CFM) SCHEDULE", AIR_COLS, airRows(state), "No registers yet: Library > HVAC to code", topLeft, dpi, size)
            SheetViewKind.HVAC_EQUIPMENT_SCHEDULE -> drawTable("EQUIPMENT SCHEDULE", EQUIP_COLS, equipmentRows(state), "No furnace yet: Library > HVAC to code", topLeft, dpi, size)
            SheetViewKind.HVAC_NOTES -> drawTable("MECHANICAL NOTES", NOTE_COLS, noteRows(state), "", topLeft, dpi, size)
            else -> {}
        }
    }
}
