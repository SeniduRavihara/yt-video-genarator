package com.senidu.cinematicscroll

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.senidu.cinematicscroll.render.ExportReport
import com.senidu.cinematicscroll.render.exportVideo
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CinematicApp : Application() {
    val store by lazy { Store(this) }
    val exporter by lazy { Exporter(this, store) }
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val projectId: String, val progress: Float) : ExportState
    data class Done(val projectId: String, val video: Video) : ExportState
    data class Failed(val projectId: String, val message: String) : ExportState
}

/**
 * Makes one video at a time. It belongs to the app and not to a screen, so the work goes on
 * when the screen is closed. [ExportService] keeps Android from stopping the app meanwhile.
 * Results wait in [state] until a screen has shown them and calls [clear].
 */
class Exporter(private val app: Application, private val store: Store) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val unfinished = app.getSharedPreferences("export", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        // Still noted from last time means that the phone closed the app halfway.
        unfinished.getString(PROJECT, null)?.let {
            ExportState.Failed(it, "The phone closed the app before the video was finished. Please make it again.")
        } ?: ExportState.Idle,
    )
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var stopReason: String? = null

    /** The video being written. Its unfinished files must be left alone. */
    @Volatile var currentId: String? = null
        private set

    /** Whether the user is looking at the app, so that no notification is needed. */
    var appVisible = false

    /** Replaced in tests, where there is no video encoder. */
    var render: (Project, File, () -> Unit, (Float) -> Unit) -> ExportReport = { project, target, checkActive, onProgress ->
        exportVideo(
            app, project.story, store.folder(project.id), store.soundFile(project)?.let { Uri.fromFile(it) },
            project.quality, target, checkActive, onProgress,
        )
    }

    init {
        unfinished.edit().clear().apply()
    }

    fun start(project: Project) {
        if (job?.isActive == true) return
        val id = "cinematic-scroll-${System.currentTimeMillis()}"
        currentId = id
        stopReason = null
        unfinished.edit().putString(PROJECT, project.id).apply()
        _state.value = ExportState.Running(project.id, 0f)
        job = scope.launch {
            val result = try {
                ExportState.Done(project.id, withContext(Dispatchers.Default) { make(id, project) { ensureActive() } })
            } catch (_: CancellationException) {
                stopReason?.let { ExportState.Failed(project.id, it) } ?: ExportState.Idle
            } catch (error: Exception) {
                Log.e("Export", "Export failed", error)
                ExportState.Failed(project.id, error.message ?: "Something went wrong (${error.javaClass.simpleName}).")
            } catch (_: OutOfMemoryError) {
                ExportState.Failed(project.id, "The phone ran out of memory. Close other apps or try 720p.")
            }
            if (result !is ExportState.Done) store.deleteVideo(id)
            currentId = null
            unfinished.edit().clear().apply()
            _state.value = result
            if (!appVisible) notifyResult(app, result)
        }
        try {
            app.startService(Intent(app, ExportService::class.java))
        } catch (error: IllegalStateException) {
            // The video is still made, but only for as long as Android lets the app run.
            Log.w("Export", "No background service", error)
        }
    }

    private fun make(id: String, project: Project, checkActive: () -> Unit): Video {
        val report = render(project, store.videoFile(id), checkActive) { _state.value = ExportState.Running(project.id, it) }
        store.savePoster(id, project.story, store.folder(project.id))
        return Video(
            id, displayTitle(project.story), System.currentTimeMillis(), report.width,
            report.videoSeconds, report.soundSeconds != null, report.file.length(),
        ).also(store::saveVideo)
    }

    /** Without a [reason] the user cancelled, and nothing more needs to be said. */
    fun cancel(reason: String? = null) {
        stopReason = reason
        job?.cancel()
    }

    fun clear() {
        if (_state.value !is ExportState.Running) _state.value = ExportState.Idle
    }

    private companion object {
        const val PROJECT = "project"
    }
}
