package com.example.sitedraft.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.sitedraft.ui.canvas.CanvasState
import com.example.sitedraft.ui.canvas.DrawingEvent
import com.example.sitedraft.ui.canvas.DrawingTool

/**
 * AutoCAD tools for the selection (Dec 5): Mirror, Copy (typed distance, several in a row), Array, Scale, Stretch,
 * Corner and Match properties. Works on one thing or a box-selected group; every button is one undo step.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditToolsPanel(state: CanvasState, onEvent: (DrawingEvent) -> Unit) {
    val count = state.selectedElementIds.size.takeIf { it > 0 } ?: if (state.selectedElementId != null) 1 else 0
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Mirror
        var keep by remember { mutableStateOf(true) }
        Text("Mirror", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { onEvent(DrawingEvent.MirrorSelection("vertical", keep)) }) { Text("Left ↔ right") }
            OutlinedButton(onClick = { onEvent(DrawingEvent.MirrorSelection("horizontal", keep)) }) { Text("Up ↕ down") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = keep, onCheckedChange = { keep = it })
            Text("Keep the original", style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()

        // Copy / Stretch share a distance and a direction.
        var dist by remember { mutableStateOf("") }
        var dir by remember { mutableStateOf("E") }
        var times by remember { mutableStateOf("1") }
        Text("Distance and direction (Copy, Stretch)", style = MaterialTheme.typography.labelLarge)
        OutlinedTextField(dist, { dist = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Distance, e.g. 12' 6\"") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((k, l) in listOf("N" to "North", "S" to "South", "E" to "East", "W" to "West"))
                FilterChip(selected = dir == k, onClick = { dir = k }, label = { Text(l) })
        }
        val inches = typedInches(dist, state)
        fun dxdy(d: Float) = when (dir) { "N" -> 0f to -d; "S" -> 0f to d; "W" -> -d to 0f; else -> d to 0f }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(times, { times = it }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("How many") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done))
            OutlinedButton(enabled = inches != null, modifier = Modifier.weight(1f), onClick = {
                val (dx, dy) = dxdy(inches!!)
                onEvent(DrawingEvent.CopySelectionBy(dx, dy, times.trim().toIntOrNull()?.coerceAtLeast(1) ?: 1))
            }) { Text("Copy") }
        }
        val picking = state.currentTool == DrawingTool.COPY_PRECISE
        OutlinedButton(enabled = count >= 1 || picking, modifier = Modifier.fillMaxWidth(), onClick = {
            onEvent(DrawingEvent.SelectTool(if (picking) DrawingTool.SELECT else DrawingTool.COPY_PRECISE))
        }) { Text(if (picking) "Done copying" else "Copy by picking points") }
        if (picking) Text(if (state.preciseMoveFromPoint == null) "Tap the base point on the selection." else "Tap where each copy goes. Done when finished.",
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(enabled = inches != null, modifier = Modifier.fillMaxWidth(), onClick = {
            onEvent(DrawingEvent.StretchSelection(dir, inches!!))
        }) { Text("Stretch that side of the selection") }
        Text("Stretch: the half of the selection on that side moves; walls across the middle get longer (a minus distance shortens).",
            style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()

        // Array
        var rows by remember { mutableStateOf("1") }
        var cols by remember { mutableStateOf("3") }
        var rowGap by remember { mutableStateOf("") }
        var colGap by remember { mutableStateOf("") }
        Text("Array (rows go south, columns east)", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(rows, { rows = it }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("Rows") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(cols, { cols = it }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("Columns") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(rowGap, { rowGap = it }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("Row spacing") })
            OutlinedTextField(colGap, { colGap = it }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("Column spacing") })
        }
        val r = rows.trim().toIntOrNull() ?: 0
        val c = cols.trim().toIntOrNull() ?: 0
        val rg = if (r > 1) typedInches(rowGap, state) else 0f
        val cg = if (c > 1) typedInches(colGap, state) else 0f
        OutlinedButton(enabled = r >= 1 && c >= 1 && r * c > 1 && rg != null && cg != null, modifier = Modifier.fillMaxWidth(), onClick = {
            onEvent(DrawingEvent.ArraySelection(r, c, rg ?: 0f, cg ?: 0f))
        }) { Text("Array") }
        var pCount by remember { mutableStateOf("6") }
        var pRadius by remember { mutableStateOf("") }
        Text("Round array (around a point south of the selection)", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(pCount, { pCount = it }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("How many in all") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(pRadius, { pRadius = it }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("Radius, e.g. 3'") })
        }
        val pn = pCount.trim().toIntOrNull() ?: 0
        val pr = typedInches(pRadius, state)
        OutlinedButton(enabled = pn >= 2 && pr != null && pr > 0f, modifier = Modifier.fillMaxWidth(), onClick = {
            onEvent(DrawingEvent.PolarArraySelection(pn, 360f, null, pr!!))
        }) { Text("Round array") }
        HorizontalDivider()

        // Scale
        var factor by remember { mutableStateOf("") }
        Text("Scale (walls, doors and windows keep their thickness)", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(factor, { factor = it }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("Factor, e.g. 2 or 0.5") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            val f = factor.trim().toFloatOrNull()
            OutlinedButton(enabled = f != null && f > 0f, modifier = Modifier.weight(1f), onClick = { onEvent(DrawingEvent.ScaleSelection(f!!)) }) { Text("Scale") }
        }
        HorizontalDivider()

        // Corner and Match
        Text("Corner and Match", style = MaterialTheme.typography.labelLarge)
        OutlinedButton(enabled = count == 2, modifier = Modifier.fillMaxWidth(), onClick = { onEvent(DrawingEvent.CornerSelection) }) {
            Text(if (count == 2) "Clean up the corner" else "Corner: select 2 walls or lines")
        }
        val matching = state.currentTool == DrawingTool.MATCH
        OutlinedButton(enabled = count == 1 || matching, modifier = Modifier.fillMaxWidth(), onClick = {
            onEvent(DrawingEvent.SelectTool(if (matching) DrawingTool.SELECT else DrawingTool.MATCH))
        }) { Text(if (matching) "Done matching" else "Match: tap things to give them this one's look") }
    }
}
