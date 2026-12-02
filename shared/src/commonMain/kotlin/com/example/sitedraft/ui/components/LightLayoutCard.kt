package com.example.sitedraft.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.sitedraft.ui.canvas.DrawingEvent
import com.example.sitedraft.ui.canvas.ElectricalCode
import com.example.sitedraft.ui.canvas.LightSpec
import com.example.sitedraft.ui.canvas.Mep
import com.example.sitedraft.ui.canvas.Placement

/** A number with - and + (and Auto when it is set): [value] 0 = automatic. */
@Composable
fun CountRow(label: String, value: Int, autoText: String, start: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$label: ${if (value > 0) value.toString() else autoText}", Modifier.weight(1f))
        OutlinedButton(onClick = { onChange(((value.takeIf { it > 0 } ?: start) - 1).coerceAtLeast(1)) }) { Text("-") }
        OutlinedButton(onClick = { onChange((value.takeIf { it > 0 } ?: start) + 1) }) { Text("+") }
        if (value > 0) OutlinedButton(onClick = { onChange(0) }) { Text("Auto") }
    }
}

/**
 * How lights are laid out (Dan, Dec 1): the pattern, how many (in all, or rows and columns) or how far apart, and how
 * many to a switch. Shared by the Room card and the Light layout card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LightSpecControls(spec: LightSpec, onChange: (LightSpec) -> Unit) {
    val pattern = ElectricalCode.patternOf(spec.pattern)
    Text("Pattern", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (p in ElectricalCode.LightPattern.entries) FilterChip(selected = pattern == p,
            onClick = { onChange(spec.copy(pattern = p.name, rows = 0, cols = 0)) }, label = { Text(p.label) })
    }
    CountRow(if (pattern == ElectricalCode.LightPattern.RING_CENTER) "Lights in the ring" else "How many", spec.count, "auto", 9) {
        onChange(spec.copy(count = it, rows = 0, cols = 0))
    }
    if (pattern == ElectricalCode.LightPattern.GRID) {
        CountRow("Rows", spec.rows, "auto", 2) { onChange(spec.copy(rows = it, count = 0)) }
        CountRow("Columns", spec.cols, "auto", 3) { onChange(spec.copy(cols = it, count = 0)) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val ft = (spec.spacingIn.takeIf { it >= 12f } ?: ElectricalCode.AUTO_SPACING_IN) / 12f
        Text(if (spec.spacingIn < 12f) "Spacing: auto" else "About ${if (ft % 1f == 0f) ft.toInt().toString() else ft.toString()}' apart", Modifier.weight(1f))
        OutlinedButton(onClick = { onChange(spec.copy(spacingIn = ((ft - 0.5f) * 12f).coerceAtLeast(24f))) }) { Text("-") }
        OutlinedButton(onClick = { onChange(spec.copy(spacingIn = ((ft + 0.5f) * 12f).coerceAtMost(144f))) }) { Text("+") }
    }
    Text("With the count on Auto: about one can per ${ElectricalCode.SQFT_PER_CAN.toInt()} sq ft, or this far apart once a spacing is set (half that from the walls).", style = MaterialTheme.typography.bodySmall)
    if (spec.spacingIn >= 12f) OutlinedButton(onClick = { onChange(spec.copy(spacingIn = 0f)) }) { Text("Spacing: back to auto") }
    CountRow("Most on one switch (a 3-way pair is one)", spec.perSwitch, "${ElectricalCode.MAX_PER_SWITCH}", ElectricalCode.MAX_PER_SWITCH) { onChange(spec.copy(perSwitch = it)) }
}

/**
 * The Light layout card (Dan, Dec 1): pick the light, the pattern and how many, then tap a room or two corners of an
 * area. The lights are grouped (tap one to move them all) and switched at the room's door.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LightLayoutCard(spec: LightSpec, onEvent: (DrawingEvent) -> Unit, modifier: Modifier = Modifier, onDrag: (Offset) -> Unit = {}) {
    val drag by rememberUpdatedState(onDrag)
    Surface(modifier = modifier.width(300.dp).heightIn(max = 560.dp), shape = MaterialTheme.shapes.large, shadowElevation = 10.dp,
        tonalElevation = 2.dp, color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.pointerInput(Unit) { detectDragGestures { change, amount -> change.consume(); drag(amount) } }) {
                Icon(Icons.Default.DragIndicator, contentDescription = "Drag to move the card", modifier = Modifier.padding(end = 4.dp))
                Text("Light layout", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { onEvent(DrawingEvent.CloseLightLayout) }) { Icon(Icons.Default.Close, contentDescription = "Close") }
            }
            HorizontalDivider()
            Text("Light", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (f in listOf(Mep.CAN_6, Mep.CAN_4, Mep.CEILING_LIGHT, Mep.PENDANT)) FilterChip(selected = spec.fixture == f,
                    onClick = { onEvent(DrawingEvent.OpenLightLayout(spec.copy(fixture = f))) }, label = { Text(f) })
            }
            LightSpecControls(spec) { onEvent(DrawingEvent.OpenLightLayout(it)) }
            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onEvent(DrawingEvent.StartPlacement(Placement.LightLayout(spec))) }, modifier = Modifier.weight(1f)) { Text("Tap a room") }
                OutlinedButton(onClick = { onEvent(DrawingEvent.StartPlacement(Placement.LightLayout(spec, area = true))) }, modifier = Modifier.weight(1f)) { Text("Two corners") }
            }
            Text("The lights are grouped: tap one to move them all. Doing the same room again replaces them; lights you placed yourself stay.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
