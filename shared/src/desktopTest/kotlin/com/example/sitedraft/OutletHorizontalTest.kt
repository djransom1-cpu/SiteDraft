package com.example.sitedraft

import androidx.compose.ui.geometry.Offset
import com.example.sitedraft.ui.canvas.*
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A plug's box set horizontal (Nov 28), through the app's own property event. */
class OutletHorizontalTest {
    @Test fun `set and clear horizontal`() {
        val m = DrawingManager()
        m.onEvent(DrawingEvent.SelectSymbol(Mep.COUNTER, Mep.ELECTRICAL))
        m.onEvent(DrawingEvent.PlaceAt(Offset(500f, 500f)))
        val plug = m.state.value.elements.filterIsInstance<DrawingElement.Symbol>().first { it.symbolName == Mep.COUNTER }
        m.onEvent(DrawingEvent.UpdateElementProperty(plug.id, Mep.HORIZONTAL, "1"))
        assertTrue(Mep.horizontal(m.state.value.elements.filterIsInstance<DrawingElement.Symbol>().first { it.id == plug.id }))
        m.onEvent(DrawingEvent.UpdateElementProperty(plug.id, Mep.HORIZONTAL, "0"))
        assertFalse(Mep.horizontal(m.state.value.elements.filterIsInstance<DrawingElement.Symbol>().first { it.id == plug.id }))
    }
}
