package com.senidu.cinematicscroll

import android.app.Application
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.senidu.cinematicscroll.render.writeTestTune
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A file that is being copied into the open story. */
enum class Adding { Sound, Picture }

enum class Tab(val label: String) { Stories("Stories"), Videos("Videos") }

data class AppState(
    val tab: Tab = Tab.Stories,
    /** Null while loading. */
    val projects: List<Project>? = null,
    val videos: List<Video>? = null,
    /** The story being edited. */
    val open: Project? = null,
    /** The video whose page is open. */
    val viewing: Video? = null,
    val justMade: Boolean = false,
    val adding: Adding? = null,
    val savingVideo: Boolean = false,
    val export: ExportState = ExportState.Idle,
    /** What a backup or restore is doing right now. */
    val working: String? = null,
    /** A short note shown once at the bottom of the screen. */
    val message: String? = null,
)

val sampleStory = Story(
    title = "එක රාත්‍රියක",
    blocks = textBlocks(
        "අහස පුරා තරු බැබළුණා.\nගමේ හැමෝම නිදාගෙන.\n\nනමුත් කුඩා ළමයෙක් අවදියෙන් සිටියා.\n\n" +
            "ඔහු අහස දෙස බලා සිතුවා.\nමම දවසක තරු අතරට යනවා.",
    ),
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val cinematicApp = application as CinematicApp
    val store = cinematicApp.store
    private val exporter = cinematicApp.exporter
    private val _state = MutableStateFlow(AppState())
    val state = _state.asStateFlow()
    private var saveJob: Job? = null

    /** The story whose video is being made. It cannot be changed until that is finished. */
    private val busyId get() = (exporter.state.value as? ExportState.Running)?.projectId

    init {
        viewModelScope.launch { exporter.state.collect(::onExport) }
        viewModelScope.launch {
            val projects = withContext(Dispatchers.IO) { store.loadProjects() }
            _state.update { state ->
                // Keep anything already created while the files were loading.
                val known = state.projects.orEmpty()
                state.copy(projects = known + projects.filter { old -> known.none { it.id == old.id } })
            }
            val videos = withContext(Dispatchers.IO) { store.loadVideos(exporter::currentId) }
            _state.update { state ->
                val known = state.videos.orEmpty()
                state.copy(videos = known + videos.filter { old -> known.none { it.id == old.id } })
            }
        }
    }

    fun setTab(tab: Tab) = _state.update { it.copy(tab = tab) }
    fun messageShown() = _state.update { it.copy(message = null) }

    // Projects

    fun newProject(story: Story = Story()) {
        if (_state.value.working != null) return
        val project = Project(UUID.randomUUID().toString(), story, updatedAt = System.currentTimeMillis())
        _state.update { it.copy(open = project, tab = Tab.Stories) }
        if (!project.isEmpty) edit { it }
    }

    // Stories stay closed during a backup or restore, so that it sees all of their changes.
    fun openProject(project: Project) = _state.update { if (it.working != null) it else it.copy(open = project) }

    fun closeProject() {
        val project = _state.value.open ?: return
        flush()
        if (project.isEmpty) forget(project)
        // A running export may still need a picture that was just taken out.
        else if (busyId == null) {
            viewModelScope.launch(Dispatchers.IO) { store.deleteUnusedPictures(project) }
        }
        exporter.clear()
        _state.update { it.copy(open = null) }
    }

    fun deleteProject(project: Project) {
        if (_state.value.working != null) return
        if (busyId == project.id) {
            _state.update { it.copy(message = "Wait until this story's video is finished.") }
        } else forget(project)
    }

    private fun forget(project: Project) {
        _state.update { state -> state.copy(projects = state.projects?.filter { it.id != project.id }) }
        viewModelScope.launch(Dispatchers.IO) { store.deleteProject(project.id) }
    }

    fun editStory(change: (Story) -> Story) = edit { it.copy(story = change(it.story)) }
    fun setQuality(quality: Quality) = edit { it.copy(quality = quality) }

    private fun edit(change: (Project) -> Project) {
        val open = _state.value.open ?: return
        if (busyId == open.id) return
        exporter.clear() // An old failure no longer matters.
        // Always later than the last change, even if the phone's clock was moved back.
        val changed = change(open).copy(updatedAt = maxOf(System.currentTimeMillis(), open.updatedAt + 1))
        _state.update { state ->
            state.copy(
                open = changed,
                projects = listOf(changed) + state.projects.orEmpty().filter { it.id != changed.id },
            )
        }
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(500)
            withContext(Dispatchers.IO) { save(changed) }
        }
    }

    /** Saves right now. Called when a story is closed and when the app leaves the screen. */
    fun flush() {
        if (saveJob?.isActive != true) return
        saveJob?.cancel()
        _state.value.open?.let(::save)
    }

    private fun save(project: Project) {
        try {
            store.saveProject(project)
        } catch (error: java.io.IOException) {
            Log.e("Store", "Saving failed", error)
            _state.update { it.copy(message = "Could not save your story. Is storage full?") }
        }
    }

    // Sound and pictures

    fun pickSound(uri: Uri) = addSound {
        val name = runCatching {
            getApplication<Application>().contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        uri to (name ?: "Your sound")
    }

    fun useTestTune() = addSound {
        val file = File(getApplication<Application>().cacheDir, "test-tune.wav")
        writeTestTune(file)
        Uri.fromFile(file) to "Test tune"
    }

    private fun addSound(source: () -> Pair<Uri, String>) = add(
        Adding.Sound,
        copy = { id ->
            val (uri, name) = source()
            store.addSound(id, uri) to name
        },
        fileOf = { it.first },
    ) { (file, name) ->
        removeSound()
        edit { it.copy(soundFile = file, soundName = name) }
    }

    /** Puts a picture at the cursor of the text with this number, or at the end of the story. */
    fun pickPicture(uri: Uri, textId: Int?, cursor: Int) = add(
        Adding.Picture, copy = { store.addPicture(it, uri) }, fileOf = { it.file },
    ) { picture ->
        editStory {
            it.copy(blocks = it.blocks.withPicture(textId, cursor, picture.file, picture.width, picture.height))
        }
    }

    /** Copies a file into the open story, then uses it if that story is still open. */
    private fun <T> add(kind: Adding, copy: (String) -> T, fileOf: (T) -> String, use: (T) -> Unit) {
        val project = _state.value.open ?: return
        if (_state.value.adding != null) return
        _state.update { it.copy(adding = kind) }
        viewModelScope.launch {
            fun problem(error: Throwable) {
                Log.e("Store", "Adding failed", error)
                val what = if (kind == Adding.Sound) "sound" else "picture"
                _state.update { it.copy(message = "Could not add this $what. Try another file.") }
            }
            try {
                val added = withContext(Dispatchers.IO) { copy(project.id) }
                val now = _state.value
                if (now.open?.id == project.id && busyId != project.id) use(added)
                else withContext(Dispatchers.IO) { store.deleteFile(project.id, fileOf(added)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                problem(error)
            } catch (error: OutOfMemoryError) {
                problem(error)
            } finally {
                _state.update { it.copy(adding = null) }
            }
        }
    }

    fun removeSound() {
        val project = _state.value.open ?: return
        val old = project.soundFile ?: return
        edit { it.copy(soundFile = null, soundName = null) }
        if (_state.value.open?.soundFile == null) store.deleteFile(project.id, old)
    }

    // Videos

    fun startExport() {
        val project = _state.value.open ?: return
        if (project.story.isEmpty || _state.value.adding != null) return
        flush()
        exporter.start(project)
    }

    fun cancelExport() = exporter.cancel()

    private fun onExport(export: ExportState) {
        when (export) {
            ExportState.Idle, is ExportState.Running -> _state.update { it.copy(export = export) }
            is ExportState.Failed -> {
                if (_state.value.open?.id == export.projectId) return _state.update { it.copy(export = export) }
                _state.update { it.copy(export = ExportState.Idle, message = "The video could not be made. ${export.message}") }
                exporter.clear()
            }
            is ExportState.Done -> {
                val video = export.video
                _state.update { state ->
                    // Do not interrupt someone who is writing another story or watching another video.
                    val show = (state.open == null || state.open.id == export.projectId) && state.viewing == null
                    state.copy(
                        export = ExportState.Idle,
                        videos = listOf(video) + state.videos.orEmpty().filter { it.id != video.id },
                        viewing = if (show) video else state.viewing,
                        justMade = show || state.justMade,
                        message = if (show) state.message else "“${video.title}” is ready in Videos.",
                    )
                }
                exporter.clear()
            }
        }
    }

    // Backup

    fun backUp(target: Uri) = work("Backing up your stories…", "Could not make the backup. Is storage full?") {
        val output = resolver.openOutputStream(target) ?: throw java.io.IOException("No access to the file")
        "Backed up ${stories(store.writeBackup(output))}."
    }

    fun restore(source: Uri) = work("Restoring your stories…", "This file is damaged or is not a Cinematic Scroll backup.") {
        val input = resolver.openInputStream(source) ?: throw java.io.IOException("No access to the file")
        val restored = store.readBackup(input)
        val projects = store.loadProjects()
        _state.update { it.copy(projects = projects) }
        when {
            restored.added == 0 -> "All stories in this backup are already here."
            restored.alreadyHere == 0 -> "Restored ${stories(restored.added)}."
            else -> "Restored ${stories(restored.added)}. The others were already here."
        }
    }

    private val resolver get() = getApplication<Application>().contentResolver

    private fun stories(count: Int) = if (count == 1) "1 story" else "$count stories"

    private fun work(doing: String, problem: String, action: () -> String) {
        if (_state.value.working != null || _state.value.open != null) return
        _state.update { it.copy(working = doing) }
        viewModelScope.launch {
            val message = try {
                withContext(Dispatchers.IO) { action() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("Backup", doing, error)
                problem
            }
            _state.update { it.copy(working = null, message = message) }
        }
    }

    fun openVideo(video: Video) = _state.update { it.copy(viewing = video, justMade = false) }
    fun closeVideo() = _state.update { it.copy(viewing = null, justMade = false) }

    fun deleteVideo(video: Video) {
        _state.update { state ->
            state.copy(
                videos = state.videos?.filter { it.id != video.id },
                viewing = state.viewing?.takeIf { it.id != video.id },
            )
        }
        viewModelScope.launch(Dispatchers.IO) { store.deleteVideo(video.id) }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    fun saveToGallery() {
        val video = _state.value.viewing ?: return
        if (_state.value.savingVideo) return
        _state.update { it.copy(savingVideo = true) }
        viewModelScope.launch {
            val saved = video.copy(inGallery = true)
            val ok = withContext(Dispatchers.IO) {
                copyToGallery(store.videoFile(video.id)).also { if (it) runCatching { store.saveVideo(saved) } }
            }
            _state.update { state ->
                if (!ok) state.copy(savingVideo = false, message = "Could not save to the gallery. Is storage full?")
                else state.copy(
                    savingVideo = false,
                    message = "Saved to your gallery.",
                    viewing = if (state.viewing?.id == saved.id) saved else state.viewing,
                    videos = state.videos?.map { if (it.id == saved.id) saved else it },
                )
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun copyToGallery(file: File): Boolean {
        var uri: Uri? = null
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Cinematic Scroll")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            true
        } catch (error: Exception) {
            Log.e("Export", "Saving failed", error)
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            false
        }
    }
}
