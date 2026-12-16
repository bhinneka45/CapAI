package com.bhinneka.capai

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f, 3f, 4f)

@Composable
fun SpeedDialog(current: Float, close: () -> Unit, apply: (Float) -> Unit) {
    var chosen by rememberSaveable { mutableFloatStateOf(current) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Kecepatan") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    speeds.forEach {
                        FilterChip(selected = chosen == it, onClick = { chosen = it }, label = { Text("${it}x") })
                    }
                }
                Text("Suara ikut dipercepat atau diperlambat dengan nada tetap.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { apply(chosen) }) { Text("Terapkan") } },
        dismissButton = { TextButton(onClick = close) { Text("Batal") } },
    )
}
