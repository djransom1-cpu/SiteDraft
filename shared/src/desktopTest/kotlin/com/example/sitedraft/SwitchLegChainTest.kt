package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import com.example.sitedraft.ui.canvas.Mep
import org.junit.Assert.assertEquals
import org.junit.Test

/** Switch legs run switch -> nearest light -> light to light (Dan, Nov 28), not a leg from the switch to every light. */
class SwitchLegChainTest {
    @Test fun `a row of cans is wired one to the next`() {
        val sw = Offset(0f, 0f)
        val cans = listOf(Offset(300f, 100f), Offset(100f, 100f), Offset(200f, 100f), Offset(400f, 100f))
        assertEquals(listOf(sw, Offset(100f, 100f), Offset(200f, 100f), Offset(300f, 100f), Offset(400f, 100f)), Mep.legChain(sw, cans))
    }

    @Test fun `no lights, just the switch`() {
        assertEquals(listOf(Offset(5f, 5f)), Mep.legChain(Offset(5f, 5f), emptyList()))
    }
}
