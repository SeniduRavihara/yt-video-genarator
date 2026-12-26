package com.senidu.cinematicscroll.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.senidu.cinematicscroll.Block
import com.senidu.cinematicscroll.DESIGN_WIDTH
import com.senidu.cinematicscroll.R
import com.senidu.cinematicscroll.Story
import com.senidu.cinematicscroll.durationSeconds
import com.senidu.cinematicscroll.formatTime
import com.senidu.cinematicscroll.render.StoryArt
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val FRAME_HEIGHT = DESIGN_WIDTH * 16f / 9f

/** Plays the story with the same drawing code as the video. */
@Composable
fun StoryPreview(story: Story, folder: File, active: Boolean, height: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val art = remember(story.title, story.blocks, story.font, story.look) { StoryArt.create(context, story, folder) }
    val duration = durationSeconds(art.height, FRAME_HEIGHT, story.speed)
    var playing by rememberSaveable { mutableStateOf(true) }
    // Start part-way in, so the first thing seen is the title and not an empty frame.
    var progress by rememberSaveable { mutableFloatStateOf(0.35f) }

    val pictures = story.blocks.filterIsInstance<Block.Picture>()
    LaunchedEffect(pictures) { withContext(Dispatchers.IO) { art.warmUp() } }

    LaunchedEffect(playing, active, duration) {
        if (!playing || !active) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            progress = (progress + (now - last) / 1e9f / duration) % 1f
            last = now
        }
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier
                .height(height)
                .aspectRatio(9f / 16f)
                .clip(MaterialTheme.shapes.medium)
                .background(Color(story.look.background))
                .semantics { contentDescription = "Video preview" },
        ) {
            val scale = size.width / DESIGN_WIDTH
            val top = progress * (art.height + FRAME_HEIGHT) - FRAME_HEIGHT
            drawIntoCanvas {
                it.nativeCanvas.save()
                it.nativeCanvas.scale(scale, scale)
                art.draw(it.nativeCanvas, top, FRAME_HEIGHT)
                it.nativeCanvas.restore()
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilledIconButton(onClick = { playing = !playing }, enabled = active) {
                Icon(
                    painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (playing) "Pause preview" else "Play preview",
                )
            }
            IconButton(onClick = { progress = 0f }, enabled = active) {
                Icon(painterResource(R.drawable.ic_restart), contentDescription = "Start preview again")
            }
            Slider(
                value = progress,
                onValueChange = {
                    playing = false
                    progress = it
                },
                enabled = active,
                modifier = Modifier.weight(1f).semantics { contentDescription = "Preview position" },
            )
            Text(
                formatTime(duration.roundToInt()),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}
