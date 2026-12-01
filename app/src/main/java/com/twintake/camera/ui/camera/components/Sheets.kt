package com.twintake.camera.ui.camera.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.twintake.camera.ui.camera.CameraUiState
import com.twintake.camera.ui.theme.CameraSurfaceHigh
import com.twintake.camera.ui.theme.Muted
import com.twintake.camera.ui.theme.OnCamera
import com.twintake.camera.ui.theme.RecordRed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectSheet(state: CameraUiState, onSelect: (String) -> Unit, onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CameraSurfaceHigh) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Project folder", style = MaterialTheme.typography.titleMedium, color = OnCamera)
            Text("Takes are saved to Movies/TwinTake/<project>.", style = MaterialTheme.typography.labelSmall, color = Muted)
            for (p in state.projects) {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(p) }.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(p, style = MaterialTheme.typography.bodyLarge, color = OnCamera)
                    if (p == state.project) Text("Current", style = MaterialTheme.typography.labelSmall, color = RecordRed)
                }
            }
            var name by remember { mutableStateOf("") }
            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("New project") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            Button(onClick = { if (name.isNotBlank()) onCreate(name) }, enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("Create project")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeleprompterSheet(state: CameraUiState, onSave: (String, Float) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CameraSurfaceHigh) {
        var text by remember { mutableStateOf(state.settings.teleprompterText) }
        var speed by remember { mutableStateOf(state.settings.teleprompterSpeed) }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Teleprompter", style = MaterialTheme.typography.titleMedium, color = OnCamera)
            OutlinedTextField(
                value = text, onValueChange = { text = it }, label = { Text("Your script") },
                modifier = Modifier.fillMaxWidth(), minLines = 4,
            )
            Text("Scroll speed: ${"%.1f".format(speed)}x", style = MaterialTheme.typography.bodyMedium, color = OnCamera)
            Slider(value = speed, onValueChange = { speed = it }, valueRange = 0.2f..4f)
            Button(onClick = { onSave(text, speed) }, modifier = Modifier.fillMaxWidth()) { Text("Save script") }
        }
    }
}
