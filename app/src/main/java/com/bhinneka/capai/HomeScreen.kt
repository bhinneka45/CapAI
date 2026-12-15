package com.bhinneka.capai

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(model: EditorViewModel, openSettings: () -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) {
        model.newProject(it)
    }
    val pick = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }
    val timeline = model.timeline
    val hasProject = timeline.clips.isNotEmpty()

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("CapAI", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.weight(1f))
            SmallIcon(R.drawable.ic_settings, "Pengaturan", onClick = openSettings)
        }
        Button(
            onClick = { if (hasProject) confirm = true else pick() },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(96.dp),
        ) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Text("Proyek baru", style = MaterialTheme.typography.titleLarge)
        }
        if (hasProject) {
            Card(onClick = model::openEditor, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Lanjutkan proyek", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${timeline.clips.size} klip · ${formatTimecode(timeline.durationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        model.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Ganti proyek lama?") },
            text = { Text("Baru ada satu proyek. Proyek lama akan dihapus setelah Anda memilih video.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirm = false
                        pick()
                    },
                ) { Text("Pilih video") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Batal") } },
        )
    }
}
