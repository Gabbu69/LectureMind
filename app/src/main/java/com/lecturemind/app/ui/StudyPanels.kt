package com.lecturemind.app.ui

import com.lecturemind.app.recording.formatTime
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lecturemind.app.ai.*
import com.lecturemind.app.ui.icons.*

@Composable
internal fun CopyText(label: String, text: String) {
    val context = LocalContext.current
    TextButton(onClick = {
        val message = runCatching {
            require(text.toByteArray().size <= 300000)
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText(label, text))
            "Copied"
        }.getOrDefault("Couldn’t copy this much text. Share a file or copy a smaller section.")
        if (android.os.Build.VERSION.SDK_INT < 33 || message != "Copied")
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }) { Text(label) }
}

@Composable
internal fun PasteDialog(dismiss: () -> Unit, save: (String, String, String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Study from text") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Paste class notes or a transcript. Save it on this phone, then choose offline review or AI.")
            OutlinedTextField(title, { title = it.take(120) }, label = { Text("Title") }, singleLine = true)
            OutlinedTextField(subject, { subject = it.take(60) }, label = { Text("Subject") }, singleLine = true)
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(max = 240.dp),
                minLines = 5, label = { Text("Lecture text") }, isError = text.length > 100000,
                supportingText = { Text("${text.length} / 100,000 characters") })
        }
    }, confirmButton = {
        Button(enabled = text.isNotBlank() && text.length <= 100000, onClick = {
            save(title.trim().ifBlank { text.trim().lineSequence().first().take(60) },
                subject.trim().ifBlank { "General" }, text)
        }) { Text("Save text") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}

@Composable
internal fun SpeechBlock(speech: Speech, busy: Boolean, play: (Long) -> Unit, save: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (speech.endMs > 0) TextButton(onClick = { play(speech.startMs) }) {
                    Icon(Icons.Outlined.PlayCircle, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(formatTime(speech.startMs))
                }
                Spacer(Modifier.weight(1f))
                CopyText("Copy", speech.text)
                IconButton(enabled = !busy, onClick = { editing = true }) {
                    Icon(Icons.Outlined.Edit, "Correct transcript section")
                }
            }
            SelectionContainer { Text(speech.text) }
        }
    }
    if (editing) {
        var draft by remember { mutableStateOf(speech.text) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text("Correct wording") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("New study sets will use this correction. Existing study materials stay unchanged.")
                OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    label = { Text("Transcript") }, minLines = 4)
            }
        }, confirmButton = {
            TextButton(enabled = !busy && draft.isNotBlank() && draft.length <= maxOf(12000,speech.text.length),
                onClick = { save(draft.trim()); editing = false }) { Text("Save correction") }
        }, dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } })
    }
}

@Composable
internal fun StudyCard(index: Int, section: StudySection, review: Boolean, audio: Map<String, Long>, play: (Long) -> Unit) {
    var open by rememberSaveable(section.title) { mutableStateOf(false) }
    Card(onClick = { open = !open }, shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text((index + 1).toString().padStart(2, '0'), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                Text(section.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    if (open) "Collapse" else if (review) "Reveal answer" else "Show notes")
            }
            if (open) {
                HorizontalDivider()
                SelectionContainer { Text(section.body) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    section.sources.mapNotNull { audio[it] }.minOrNull()?.let { time ->
                        TextButton(onClick = { play(time) }) {
                            Icon(Icons.Outlined.Headphones, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(formatTime(time))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    CopyText("Copy", section.title + "\n" + section.body)
                }
            }
        }
    }
}
