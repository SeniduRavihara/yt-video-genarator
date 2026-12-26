package com.senidu.cinematicscroll.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.senidu.cinematicscroll.Adding
import com.senidu.cinematicscroll.ExportState
import com.senidu.cinematicscroll.Look
import com.senidu.cinematicscroll.Project
import com.senidu.cinematicscroll.Quality
import com.senidu.cinematicscroll.R
import com.senidu.cinematicscroll.Story
import com.senidu.cinematicscroll.StoryFont
import java.io.File
import kotlin.math.roundToInt

class MakerActions(
    val editStory: ((Story) -> Story) -> Unit = {},
    /** The number of the text with the cursor, if any, and the cursor's place in it. */
    val pickPicture: (Int?, Int) -> Unit = { _, _ -> },
    val setQuality: (Quality) -> Unit = {},
    val pickSound: () -> Unit = {},
    val useTestTune: () -> Unit = {},
    val removeSound: () -> Unit = {},
    val export: () -> Unit = {},
    val cancel: () -> Unit = {},
    val back: () -> Unit = {},
)

@Composable
fun MakerScreen(project: Project, folder: File, export: ExportState, adding: Adding?, actions: MakerActions) {
    var writing by remember { mutableStateOf<TextState?>(null) }
    val focus = LocalFocusManager.current
    val story = project.story
    val editable = (export as? ExportState.Running)?.projectId != project.id
    BoxWithConstraints(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        val previewHeight = (maxHeight * 0.48f).coerceIn(200.dp, 460.dp)
        Column(Modifier.widthIn(max = 600.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions.back) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = "Back to stories")
                }
                Hint("Changes are saved automatically")
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                StoryPreview(story, folder, active = editable, height = previewHeight, modifier = Modifier.fillMaxWidth())

                Section("Story") {
                    var title by remember(project.id) { mutableStateOf(story.title) }
                    OutlinedTextField(
                        value = title,
                        onValueChange = { new ->
                            title = new
                            actions.editStory { it.copy(title = new) }
                        },
                        label = { Text("Title") },
                        enabled = editable,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    StoryEditor(
                        story.blocks, folder, editable,
                        onChange = { change -> actions.editStory { it.copy(blocks = change(it.blocks)) } },
                        onFocus = { text, focused ->
                            if (focused) writing = text else if (writing?.id == text.id) writing = null
                        },
                    )
                    if (adding == Adding.Picture) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Hint("Adding the picture…")
                    } else OutlinedButton(onClick = { actions.pickPicture(null, 0) }, enabled = editable && adding == null) {
                        Text("Add a picture")
                    }
                }

                Section("Look") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Look.entries.forEach { look ->
                            LookCard(look, look == story.look, editable, Modifier.weight(1f)) {
                                actions.editStory { it.copy(look = look) }
                            }
                        }
                    }
                }

                Section("Font") {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StoryFont.entries.forEach { font ->
                            FilterChip(
                                selected = font == story.font,
                                onClick = { actions.editStory { it.copy(font = font) } },
                                enabled = editable,
                                label = {
                                    Text(
                                        font.label,
                                        fontFamily = FontFamily(Font(font.regular)),
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.padding(vertical = 8.dp).semantics { contentDescription = font.name },
                                    )
                                },
                            )
                        }
                    }
                }

                Section("Speed") {
                    Slider(
                        value = story.speed,
                        onValueChange = { new -> actions.editStory { it.copy(speed = new.roundToInt().toFloat()) } },
                        valueRange = 40f..240f,
                        enabled = editable,
                        modifier = Modifier.semantics { contentDescription = "Scroll speed" },
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Hint("Slow")
                        Hint("Fast")
                    }
                }

                Section("Sound") { SoundRow(project.soundName, adding == Adding.Sound, editable && adding == null, actions) }

                Section("Quality") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Quality.entries.forEach { quality ->
                            FilterChip(
                                selected = quality == project.quality,
                                onClick = { actions.setQuality(quality) },
                                enabled = editable,
                                label = { Text(quality.label, Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) },
                            )
                        }
                    }
                }
            }
            val text = writing
            if (text != null && editable) FormatBar(
                text, adding == Adding.Picture,
                onPicture = { actions.pickPicture(text.id, text.value.selection.end) },
                onDone = { focus.clearFocus() },
            ) else ExportBar(project, export, adding != null, actions)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        content()
    }
}

@Composable
internal fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun LookCard(look: Look, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            color = Color(look.background),
            shape = MaterialTheme.shapes.medium,
            border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
            else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().height(76.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                Line(look.title, 34)
                Line(look.text, 44)
                Line(look.text, 28)
            }
        }
        Text(
            look.label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun Line(color: Int, width: Int) = Box(Modifier.size(width.dp, 5.dp).background(Color(color), CircleShape))

@Composable
private fun SoundRow(sound: String?, adding: Boolean, enabled: Boolean, actions: MakerActions) {
    if (adding) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Hint("Adding the sound…")
    } else if (sound == null) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = actions.pickSound, enabled = enabled) { Text("Choose a file") }
            OutlinedButton(onClick = actions.useTestTune, enabled = enabled) { Text("Use test tune") }
        }
        Hint("Short sound repeats until the video ends.")
    } else {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(sound, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(onClick = actions.removeSound, enabled = enabled) { Text("Remove") }
            }
        }
    }
}

@Composable
private fun ExportBar(project: Project, export: ExportState, adding: Boolean, actions: MakerActions) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val ready = !project.story.isEmpty && !adding
            when (export) {
                ExportState.Idle, is ExportState.Done -> BigButton("Make video", enabled = ready, onClick = actions.export)

                is ExportState.Running -> if (export.projectId == project.id) {
                    ExportProgress(export.progress, actions.cancel)
                    Hint("You can leave the app. It keeps working.")
                } else {
                    BigButton("Make video", enabled = false, onClick = {})
                    Hint("Another video is being made. You can keep writing.")
                }

                is ExportState.Failed -> {
                    Text(
                        export.message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    BigButton("Try again", enabled = ready, onClick = actions.export)
                }
            }
        }
    }
}

@Composable
internal fun ExportProgress(progress: Float, onCancel: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Making your video… ${(progress * 100).toInt()}%",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onCancel) { Text("Cancel") }
    }
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
}

@Composable
internal fun BigButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().height(54.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}
