package com.senidu.cinematicscroll

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.senidu.cinematicscroll.ui.AppTheme
import com.senidu.cinematicscroll.ui.HomeActions
import com.senidu.cinematicscroll.ui.HomeScreen
import com.senidu.cinematicscroll.ui.MakerActions
import com.senidu.cinematicscroll.ui.MakerScreen
import com.senidu.cinematicscroll.ui.VideoActions
import com.senidu.cinematicscroll.ui.VideoScreen
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels()

    /** Where the picture being chosen will go. */
    private var pictureText: Int? = null
    private var pictureCursor = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) model.pickSound(uri)
            }
            val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null) model.pickPicture(uri, pictureText, pictureCursor)
            }
            val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                if (uri != null) model.backUp(uri)
            }
            val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) model.restore(uri)
            }
            // The video is made whatever the answer is. Without it there is just no progress to see.
            val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
            val snackbar = remember { SnackbarHostState() }
            LaunchedEffect(state.message) {
                state.message?.let {
                    snackbar.showSnackbar(it)
                    model.messageShown()
                }
            }
            val project = state.open
            val video = state.viewing
            BackHandler(enabled = project != null || video != null) {
                if (video != null) model.closeVideo() else model.closeProject()
            }
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    Box {
                        if (video != null) VideoScreen(
                            video, state.justMade, state.savingVideo, model.store.posterFile(video.id),
                            VideoActions(
                                close = model::closeVideo,
                                play = { openVideo(video, Intent.ACTION_VIEW) },
                                share = { openVideo(video, Intent.ACTION_SEND) },
                                save = { if (Build.VERSION.SDK_INT >= 29) model.saveToGallery() },
                                delete = { model.deleteVideo(video) },
                            ),
                        ) else if (project != null) MakerScreen(
                            project, model.store.folder(project.id), state.export, state.adding,
                            MakerActions(
                                editStory = model::editStory,
                                pickPicture = { textId, cursor ->
                                    pictureText = textId
                                    pictureCursor = cursor
                                    photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                setQuality = model::setQuality,
                                pickSound = { picker.launch(arrayOf("audio/*")) },
                                useTestTune = model::useTestTune,
                                removeSound = model::removeSound,
                                export = {
                                    model.startExport()
                                    if (Build.VERSION.SDK_INT >= 33) {
                                        val permission = Manifest.permission.POST_NOTIFICATIONS
                                        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                                            notifications.launch(permission)
                                        }
                                    }
                                },
                                cancel = model::cancelExport,
                                back = model::closeProject,
                            ),
                        ) else HomeScreen(
                            state, model.store::folder, model.store::posterFile,
                            HomeActions(
                                setTab = model::setTab,
                                newStory = { model.newProject() },
                                trySample = { model.newProject(sampleStory) },
                                openStory = model::openProject,
                                deleteStory = model::deleteProject,
                                openVideo = model::openVideo,
                                deleteVideo = model::deleteVideo,
                                backUp = { backup.launch("cinematic-scroll-stories-${LocalDate.now()}.zip") },
                                // Some file apps do not know the ZIP type.
                                restore = { restore.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                                cancelExport = model::cancelExport,
                            ),
                        )
                        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as CinematicApp).exporter.appVisible = true
        hideResult(this)
    }

    override fun onStop() {
        super.onStop()
        (application as CinematicApp).exporter.appVisible = false
        model.flush()
    }

    private fun openVideo(video: Video, action: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", model.store.videoFile(video.id))
        val intent = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri(null, uri)
        if (action == Intent.ACTION_SEND) intent.setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
        else intent.setDataAndType(uri, "video/mp4")
        try {
            startActivity(if (action == Intent.ACTION_SEND) Intent.createChooser(intent, null) else intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app on this phone can open videos.", Toast.LENGTH_LONG).show()
        }
    }
}
