package com.example.sitedraft

import com.example.sitedraft.ui.canvas.BuildingSettings
import com.example.sitedraft.ui.canvas.FormADrain
import org.junit.Assert.assertEquals
import org.junit.Test

/** Form-A-Drain profile (Dan, Nov 28): flush with the top of the footing; default the tallest that fits; pickable. */
class FormADrainTest {
    @Test fun `the tallest profile that fits the footing`() {
        assertEquals(8f, FormADrain.heightIn(BuildingSettings(footingThicknessIn = 8f)))
        assertEquals(8f, FormADrain.heightIn(BuildingSettings(footingThicknessIn = 9f)))
        assertEquals(10f, FormADrain.heightIn(BuildingSettings(footingThicknessIn = 12f)))
        assertEquals(1.5f, FormADrain.widthIn(BuildingSettings(footingThicknessIn = 12f)))
        assertEquals(2.25f, FormADrain.widthIn(BuildingSettings(footingThicknessIn = 8f)))
    }
    @Test fun `a picked profile wins`() {
        assertEquals(6f, FormADrain.heightIn(BuildingSettings(footingThicknessIn = 12f, formADrainIn = 6f)))
        assertEquals("Form-A-Drain 2 1/4\" x 8\"", FormADrain.label(BuildingSettings(footingThicknessIn = 12f, formADrainIn = 8f)))
    }
}

class FormADrainPartsTest {
    @Test fun `parts for a plain rectangle`() {
        val st: com.example.sitedraft.ui.canvas.CanvasState = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(com.example.sitedraft.ui.canvas.CanvasState.serializer(), java.io.File("src/desktopTest/fixtures/practice_run1.json").readText())
        val p = FormADrain.parts(st)
        println("FADPARTS $p")
        if (p != null) {
            assertEquals(8, p.corners)          // a rectangle: 4 corners, each line
            org.junit.Assert.assertTrue(p.outlets >= p.corners)
            org.junit.Assert.assertTrue(p.lineals * 12 >= p.feet)
            if (st.building.footingBarsTop > 0) org.junit.Assert.assertTrue("spreaders ${p.spreaders}", p.spreaders >= p.feet / 2f / 4f)
        }
    }
}

class TopBarSupportsTest {
    @Test fun `chairs in regular forms, spreaders on Form-A-Drain`() {
        val st: com.example.sitedraft.ui.canvas.CanvasState = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(com.example.sitedraft.ui.canvas.CanvasState.serializer(), java.io.File("src/desktopTest/fixtures/practice_run1.json").readText())
        val fad = com.example.sitedraft.ui.canvas.TopBarSupports.count(st)
        val pipe = com.example.sitedraft.ui.canvas.TopBarSupports.count(st.copy(building = st.building.copy(drainTile = com.example.sitedraft.ui.canvas.DrainTile.PERFORATED)))
        println("SUPPORTS fad=$fad pipe=$pipe")
        if (st.building.footingBarsTop > 0 && st.building.foundation == com.example.sitedraft.ui.canvas.FoundationType.BASEMENT) {
            org.junit.Assert.assertEquals(fad.first * st.building.footingBarsTop, pipe.second)   // same spots; a chair under each top bar
            org.junit.Assert.assertEquals(0, pipe.first)
        }
    }
}

class FootingRebarTest {
    @Test fun `sticks with laps`() {
        val lap = com.example.sitedraft.ui.canvas.FootingRebar.lapIn(4) / 12f   // 20"
        assertEquals(20f, com.example.sitedraft.ui.canvas.FootingRebar.lapIn(4))
        assertEquals(1, com.example.sitedraft.ui.canvas.FootingRebar.sticksFor(18f, lap))
        assertEquals(2, com.example.sitedraft.ui.canvas.FootingRebar.sticksFor(30f, lap))   // 20 + 18'-4" after the lap
        assertEquals(4, com.example.sitedraft.ui.canvas.FootingRebar.sticksFor(60f, lap))   // 20 + 3 x 18'-4" = 75' > 60
        assertEquals(3, com.example.sitedraft.ui.canvas.FootingRebar.sticksFor(56f, lap))   // 20 + 2 x 18'-4" = 56'-8"
    }
}
