package com.senidu.cinematicscroll.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.senidu.cinematicscroll.R
import com.senidu.cinematicscroll.Video
import com.senidu.cinematicscroll.formatSize
import com.senidu.cinematicscroll.formatTime
import java.io.File
import kotlin.math.roundToInt

class VideoActions(
    val close: () -> Unit = {},
    val play: () -> Unit = {},
    val share: () -> Unit = {},
    val save: () -> Unit = {},
    val delete: () -> Unit = {},
)

/** One video's page: shown when a video is finished and when it is opened from the history. */
@Composable
fun VideoScreen(video: Video, justMade: Boolean, saving: Boolean, poster: File, actions: VideoActions) {
    var confirmDelete by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        val posterHeight = (maxHeight * 0.45f).coerceIn(160.dp, 480.dp)
        Column(Modifier.widthIn(max = 600.dp)) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions.close) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = "Close")
                }
                Text(
                    if (justMade) "Your video is ready" else "Video",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
                )
                IconButton(onClick = { confirmDelete = true }, enabled = !saving) {
                    Icon(painterResource(R.drawable.ic_delete), contentDescription = "Delete video")
                }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Box(
                    Modifier.height(posterHeight).aspectRatio(3f / 4f).clip(MaterialTheme.shapes.large)
                        .clickable(onClickLabel = "Play video", onClick = actions.play),
                    contentAlignment = Alignment.Center,
                ) {
                    VideoPoster(poster)
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(64.dp),
                    ) { Icon(painterResource(R.drawable.ic_play), contentDescription = null, Modifier.padding(14.dp)) }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        video.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Hint(
                        listOf(
                            formatTime(video.seconds.roundToInt()), "${video.width}p", formatSize(video.bytes),
                            if (video.hasSound) "With sound" else "No sound",
                        ).joinToString(" · "),
                    )
                }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BigButton("Share", onClick = actions.share)
                if (Build.VERSION.SDK_INT >= 29) {
                    OutlinedButton(
                        onClick = actions.save,
                        enabled = !saving && !video.inGallery,
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                    ) {
                        Text(
                            if (saving) "Saving…" else if (video.inGallery) "Saved to gallery" else "Save to gallery",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }
    }
    if (confirmDelete) ConfirmDeleteVideo(video, onDismiss = { confirmDelete = false }, onDelete = actions.delete)
}
