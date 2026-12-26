package com.senidu.cinematicscroll.ui

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.senidu.cinematicscroll.AppState
import com.senidu.cinematicscroll.DESIGN_WIDTH
import com.senidu.cinematicscroll.ExportState
import com.senidu.cinematicscroll.Project
import com.senidu.cinematicscroll.R
import com.senidu.cinematicscroll.Story
import com.senidu.cinematicscroll.Video
import com.senidu.cinematicscroll.displayTitle
import com.senidu.cinematicscroll.formatTime
import com.senidu.cinematicscroll.render.StoryArt
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.senidu.cinematicscroll.Tab as HomeTab

class HomeActions(
    val setTab: (HomeTab) -> Unit = {},
    val newStory: () -> Unit = {},
    val trySample: () -> Unit = {},
    val openStory: (Project) -> Unit = {},
    val deleteStory: (Project) -> Unit = {},
    val openVideo: (Video) -> Unit = {},
    val deleteVideo: (Video) -> Unit = {},
    val cancelExport: () -> Unit = {},
    val backUp: () -> Unit = {},
    val restore: () -> Unit = {},
)

@Composable
fun HomeScreen(state: AppState, folder: (String) -> File, posterFile: (String) -> File, actions: HomeActions) {
    var storyToDelete by remember { mutableStateOf<Project?>(null) }
    var videoToDelete by remember { mutableStateOf<Video?>(null) }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Cinematic Scroll",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                BackupMenu(state, actions)
            }
            PrimaryTabRow(selectedTabIndex = state.tab.ordinal) {
                HomeTab.entries.forEach { tab ->
                    Tab(
                        selected = tab == state.tab,
                        onClick = { actions.setTab(tab) },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = { Text(tab.label, style = MaterialTheme.typography.titleMedium) },
                    )
                }
            }
            state.working?.let {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Hint(it)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            (state.export as? ExportState.Running)?.let { running ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                ) {
                    Column(Modifier.padding(16.dp)) { ExportProgress(running.progress, actions.cancelExport) }
                }
            }
            when (state.tab) {
                HomeTab.Stories -> when {
                    state.projects == null -> Loading()
                    state.projects.isEmpty() -> Empty(
                        "Write your first story", "It is saved here, so you can come back and change it any time.",
                    ) { TextButton(onClick = actions.trySample) { Text("Try the sample story") } }
                    else -> CardGrid {
                        items(state.projects, key = { it.id }) { project ->
                            PosterCard(
                                title = displayTitle(project.story),
                                detail = ago(project.updatedAt),
                                badge = null,
                                deleteLabel = "Delete story",
                                onOpen = { actions.openStory(project) },
                                onDelete = { storyToDelete = project },
                            ) { StoryPoster(project.story, folder(project.id)) }
                        }
                    }
                }
                HomeTab.Videos -> when {
                    state.videos == null -> Loading()
                    state.videos.isEmpty() -> Empty(
                        "No videos yet", "Open a story and tap Make video. Every video you make is kept here.",
                    )
                    else -> CardGrid {
                        items(state.videos, key = { it.id }) { video ->
                            PosterCard(
                                title = video.title,
                                detail = ago(video.createdAt),
                                badge = formatTime(video.seconds.roundToInt()),
                                deleteLabel = "Delete video",
                                onOpen = { actions.openVideo(video) },
                                onDelete = { videoToDelete = video },
                            ) { VideoPoster(posterFile(video.id)) }
                        }
                    }
                }
            }
        }
        if (state.tab == HomeTab.Stories) {
            ExtendedFloatingActionButton(
                onClick = actions.newStory,
                icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                text = { Text("New story", style = MaterialTheme.typography.titleMedium) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            )
        }
    }

    storyToDelete?.let { project ->
        ConfirmDelete(
            "Delete this story?", "“${displayTitle(project.story)}” will be removed. Videos you made from it stay in Videos.",
            onDismiss = { storyToDelete = null },
        ) { actions.deleteStory(project) }
    }
    videoToDelete?.let { video ->
        ConfirmDeleteVideo(video, onDismiss = { videoToDelete = null }) { actions.deleteVideo(video) }
    }
}

@Composable
private fun BackupMenu(state: AppState, actions: HomeActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = state.projects != null && state.working == null) {
            Icon(painterResource(R.drawable.ic_more), contentDescription = "Backup options")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Back up stories") },
                onClick = { open = false; actions.backUp() },
                enabled = !state.projects.isNullOrEmpty(),
            )
            DropdownMenuItem(text = { Text("Restore stories") }, onClick = { open = false; actions.restore() })
        }
    }
}

@Composable
internal fun ConfirmDeleteVideo(video: Video, onDismiss: () -> Unit, onDelete: () -> Unit) = ConfirmDelete(
    "Delete this video?",
    if (video.inGallery) "It will be removed from this app. The copy you saved to your gallery is not touched."
    else "It is not saved to your gallery from this app, so it may be gone for good.",
    onDismiss, onDelete,
)

@Composable
private fun ConfirmDelete(title: String, text: String, onDismiss: () -> Unit, onDelete: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = {
        TextButton(onClick = { onDismiss(); onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Keep") } },
)

@Composable
private fun CardGrid(content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit) = LazyVerticalGrid(
    columns = GridCells.Adaptive(140.dp),
    // Room at the bottom keeps the last card clear of the New story button.
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 100.dp),
    horizontalArrangement = Arrangement.spacedBy(14.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    modifier = Modifier.fillMaxSize(),
    content = content,
)

@Composable
private fun PosterCard(
    title: String, detail: String, badge: String?, deleteLabel: String,
    onOpen: () -> Unit, onDelete: () -> Unit, poster: @Composable () -> Unit,
) {
    Column(Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onOpen)) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(MaterialTheme.shapes.medium)) {
            poster()
            if (badge != null) {
                Text(
                    badge,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                        .background(Color(0xB3000000), MaterialTheme.shapes.small)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 4.dp, top = 8.dp, bottom = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Hint(detail)
            }
            IconButton(onClick = onDelete) {
                Icon(
                    painterResource(R.drawable.ic_delete), contentDescription = "$deleteLabel: $title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StoryPoster(story: Story, folder: File) {
    val context = LocalContext.current
    val art = remember(story) {
        // Only the start is visible, so a long story need not be laid out in full.
        StoryArt.create(context, story.opening(), folder)
    }
    Canvas(Modifier.fillMaxSize().background(Color(story.look.background))) {
        val scale = size.width / DESIGN_WIDTH
        drawIntoCanvas {
            it.nativeCanvas.save()
            it.nativeCanvas.scale(scale, scale)
            art.drawPoster(it.nativeCanvas)
            it.nativeCanvas.restore()
        }
    }
}

@Composable
internal fun VideoPoster(file: File) {
    val picture by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
        picture?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun Loading() = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

@Composable
private fun Empty(title: String, text: String, action: @Composable () -> Unit = {}) = Column(
    Modifier.fillMaxSize().padding(40.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Text(
        text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    action()
}

private fun ago(time: Long): String {
    val now = System.currentTimeMillis()
    return if (now - time < DateUtils.MINUTE_IN_MILLIS) "Just now"
    else DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS).toString()
}
