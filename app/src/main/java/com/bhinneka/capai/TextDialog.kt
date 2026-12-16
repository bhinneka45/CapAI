package com.bhinneka.capai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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

internal val overlayColors = listOf(0xFFFFFFFF, 0xFF000000, 0xFFFFD84D, 0xFFFF5A5F, 0xFF4DD6A8, 0xFF7C6CFF)

@Composable
fun TextDialog(existing: TextItem?, close: () -> Unit, apply: (String, Int, Float) -> Unit) {
    var content by rememberSaveable { mutableStateOf(existing?.content.orEmpty()) }
    var color by rememberSaveable { mutableIntStateOf(existing?.color ?: -1) }
    var size by rememberSaveable { mutableFloatStateOf(existing?.size ?: 0.07f) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (existing == null) "Tambah teks" else "Ubah teks") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it.take(200) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                )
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
                Slider(value = size, onValueChange = { size = it }, valueRange = 0.04f..0.16f)
            }
        },
        confirmButton = {
            Button(onClick = { apply(content, color, size) }, enabled = content.isNotBlank()) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Batal") } },
    )
}
