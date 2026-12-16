package com.bhinneka.capai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun StickerDialog(existing: StickerItem?, close: () -> Unit, apply: (StickerShape, Int, Float) -> Unit) {
    var shape by rememberSaveable { mutableStateOf(existing?.shape ?: StickerShape.STAR) }
    var color by rememberSaveable { mutableIntStateOf(existing?.color ?: 0xFFFFD84D.toInt()) }
    var size by rememberSaveable { mutableFloatStateOf(existing?.size ?: 0.22f) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (existing == null) "Tambah stiker" else "Ubah stiker") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StickerShape.entries.forEach {
                        FilterChip(selected = shape == it, onClick = { shape = it }, label = { Text(it.label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    overlayColors.forEach { option ->
                        val selected = color == option.toInt()
                        Box(
                            Modifier
                                .size(32.dp)
                                .background(Color(option), CircleShape)
                                .border(
                                    if (selected) 3.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else Color.Gray,
                                    CircleShape,
                                )
                                .clickable { color = option.toInt() },
                        )
                    }
                }
                Text("Ukuran")
                Slider(value = size, onValueChange = { size = it }, valueRange = 0.08f..0.5f)
            }
        },
        confirmButton = { Button(onClick = { apply(shape, color, size) }) { Text("Simpan") } },
        dismissButton = { TextButton(onClick = close) { Text("Batal") } },
    )
}

@Composable
fun TransitionDialog(current: TransitionType, close: () -> Unit, apply: (TransitionType) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Transisi") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TransitionType.entries.forEach {
                        FilterChip(selected = chosen == it, onClick = { chosen = it }, label = { Text(it.label) })
                    }
                }
                Text(
                    "Berlaku di sambungan klip ini dengan klip berikutnya, selama setengah detik.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { Button(onClick = { apply(chosen) }) { Text("Terapkan") } },
        dismissButton = { TextButton(onClick = close) { Text("Batal") } },
    )
}

@Composable
fun OverlaySizeDialog(current: Float, close: () -> Unit, apply: (Float) -> Unit) {
    var size by rememberSaveable { mutableFloatStateOf(current) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Ukuran video lapis") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Slider(value = size, onValueChange = { size = it }, valueRange = 0.15f..1f)
                Text("Geser videonya di pratinjau untuk memindahkan posisinya.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { apply(size) }) { Text("Simpan") } },
        dismissButton = { TextButton(onClick = close) { Text("Batal") } },
    )
}
