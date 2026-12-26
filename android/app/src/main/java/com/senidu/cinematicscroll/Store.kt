package com.senidu.cinematicscroll

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import com.senidu.cinematicscroll.render.Pictures
import com.senidu.cinematicscroll.render.StoryArt
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** Keeps projects and finished videos as plain files in the app's private folder. */
class Store(private val context: Context) {
    private val projects = File(context.filesDir, "projects")
    private val videos = File(context.filesDir, "videos")
    private val written = mutableMapOf<String, Long>()

    // Projects: projects/<id>/project.json, with the sound file beside it.

    fun loadProjects(): List<Project> = projects.listFiles().orEmpty()
        .mapNotNull { folder -> readJson(File(folder, "project.json"))?.let { projectFrom(folder.name, it) } }
        // A sound can be missing if the phone switched off while it was being replaced.
        .map { if (soundFile(it)?.exists() == false) it.copy(soundFile = null, soundName = null) else it }
        .sortedByDescending { it.updatedAt }

    /** Older versions of a project never replace newer ones, whichever thread is faster. */
    @Synchronized
    fun saveProject(project: Project) {
        if ((written[project.id] ?: -1) > project.updatedAt) return
        writeJson(File(projects, "${project.id}/project.json"), toJson(project))
        written[project.id] = project.updatedAt
    }

    @Synchronized
    fun deleteProject(id: String) {
        written[id] = Long.MAX_VALUE
        File(projects, id).deleteRecursively()
    }

    fun folder(projectId: String) = File(projects, projectId)

    fun soundFile(project: Project): File? = project.soundFile?.let { File(projects, "${project.id}/$it") }

    /** Copies the sound, because Android may take away access to the original later. */
    fun addSound(projectId: String, source: Uri): String {
        val name = "sound-${System.currentTimeMillis()}"
        val target = File(projects, "$projectId/$name")
        target.parentFile!!.mkdirs()
        try {
            val input = context.contentResolver.openInputStream(source) ?: throw IOException("No access to the file")
            input.use { from -> target.outputStream().use { from.copyTo(it) } }
        } catch (error: Exception) {
            target.delete()
            throw error
        }
        return name
    }

    /** Copies a picture into the project. The caller gives the block its place and number. */
    fun addPicture(projectId: String, source: Uri): Block.Picture {
        val name = "picture-${System.currentTimeMillis()}"
        val target = File(folder(projectId), name)
        target.parentFile!!.mkdirs()
        try {
            val bitmap = Pictures.import(context, source, target)
            return Block.Picture(0, name, bitmap.width, bitmap.height)
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
    }

    fun deleteFile(projectId: String, name: String) {
        File(projects, "$projectId/$name").delete()
    }

    /** Pictures taken out of a story are deleted once it is closed. */
    fun deleteUnusedPictures(project: Project) {
        val used = project.story.blocks.mapNotNull { (it as? Block.Picture)?.file }
        folder(project.id).listFiles { file -> file.name.startsWith("picture-") && file.name !in used }
            ?.forEach { it.delete() }
    }

    // Backup: a ZIP file with stories/<id>/ holding the same files as projects/<id>/.

    /** Writes all stories with their sounds and pictures. Returns how many there were. */
    fun writeBackup(output: OutputStream): Int {
        val all = loadProjects()
        ZipOutputStream(output.buffered()).use { zip ->
            for (project in all) {
                val used = project.story.blocks.mapNotNull { (it as? Block.Picture)?.file } + listOfNotNull(project.soundFile)
                zip.putNextEntry(ZipEntry("stories/${project.id}/project.json"))
                zip.write(toJson(project).toString().toByteArray())
                for (file in used.map { File(folder(project.id), it) }.filter { it.exists() }) {
                    zip.putNextEntry(ZipEntry("stories/${project.id}/${file.name}"))
                    file.inputStream().use { it.copyTo(zip) }
                }
            }
        }
        return all.size
    }

    class Restored(val added: Int, val alreadyHere: Int)

    /**
     * Adds the stories of a backup. Nothing on the phone is replaced: a story that was changed
     * since the backup is kept, and the older one is added beside it.
     */
    fun readBackup(input: InputStream): Restored {
        val temporary = File(context.cacheDir, "restore-${UUID.randomUUID()}")
        try {
            // Everything is unpacked first, so a damaged file changes nothing.
            ZipInputStream(input.buffered()).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entry ->
                    // Only names this app writes, so that a file cannot land anywhere else.
                    val (id, name) = BACKUP_NAME.matchEntire(entry.name)?.destructured ?: return@forEach
                    val target = File(temporary, "$id/$name")
                    target.parentFile!!.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
            val found = temporary.listFiles().orEmpty().mapNotNull { folder ->
                readJson(File(folder, "project.json"))?.let { projectFrom(folder.name, it) }
            }
            if (found.isEmpty()) throw IOException("No stories in this file")
            val here = loadProjects().associateBy { it.id }
            val new = found.filter { here[it.id]?.updatedAt != it.updatedAt }
            projects.mkdirs()
            for (project in new) {
                val id = if (File(projects, project.id).exists()) UUID.randomUUID().toString() else project.id
                synchronized(this) { written.remove(id) }
                if (!File(temporary, project.id).renameTo(File(projects, id))) throw IOException("Could not store a story")
            }
            return Restored(new.size, found.size - new.size)
        } finally {
            temporary.deleteRecursively()
        }
    }

    // Videos: videos/<id>.mp4 with <id>.json and <id>.jpg.

    fun videoFile(id: String) = File(videos, "$id.mp4")
    fun posterFile(id: String) = File(videos, "$id.jpg")

    /** [current] names the video being made right now, which is not touched or listed. */
    fun loadVideos(current: () -> String? = { null }): List<Video> {
        // Unfinished files are left only if Android closed the app during an export.
        videos.listFiles { file -> file.name.endsWith(".part") && file.name != "${current()}.mp4.part" }
            ?.forEach { it.delete() }
        adoptOldExports()
        return videos.listFiles { file -> file.extension == "mp4" && file.nameWithoutExtension != current() }.orEmpty().mapNotNull { file ->
            val id = file.nameWithoutExtension
            readJson(File(videos, "$id.json"))?.let { videoFrom(id, file.length(), it) } ?: describeUnknown(file)
        }.sortedByDescending { it.createdAt }
    }

    fun saveVideo(video: Video) = writeJson(File(videos, "${video.id}.json"), toJson(video))

    fun savePoster(id: String, story: Story, folder: File) {
        val bitmap = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(story.look.background)
        canvas.scale(480f / DESIGN_WIDTH, 480f / DESIGN_WIDTH)
        StoryArt.create(context, story.opening(), folder).drawPoster(canvas)
        writePoster(id, bitmap)
    }

    fun deleteVideo(id: String) {
        listOf("mp4", "json", "jpg").forEach { File(videos, "$id.$it").delete() }
    }

    private fun writePoster(id: String, bitmap: Bitmap) =
        posterFile(id).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }

    /** The first test version kept its last video in another folder. */
    private fun adoptOldExports() {
        val old = File(context.filesDir, "exports")
        val files = old.listFiles { file -> file.extension == "mp4" } ?: return
        videos.mkdirs()
        files.forEach { it.renameTo(File(videos, it.name)) }
    }

    /** Builds the history entry from the video itself when its description is missing. */
    private fun describeUnknown(file: File): Video? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.path)
            fun number(key: Int) = reader.extractMetadata(key)?.toLongOrNull()
            val millis = number(MediaMetadataRetriever.METADATA_KEY_DURATION) ?: return null
            val video = Video(
                id = file.nameWithoutExtension,
                title = "Earlier video",
                createdAt = file.lastModified(),
                width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: return null,
                seconds = millis / 1000f,
                hasSound = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null,
                bytes = file.length(),
            )
            reader.getFrameAtTime(millis * 400)?.let { writePoster(video.id, it) }
            saveVideo(video)
            video
        } catch (error: Exception) {
            Log.w("Store", "Skipped a damaged video", error)
            null
        } finally {
            reader.release()
        }
    }

    private fun readJson(file: File): JSONObject? = try {
        JSONObject(AtomicFile(file).readFully().decodeToString())
    } catch (_: java.io.FileNotFoundException) {
        null
    } catch (error: Exception) {
        Log.w("Store", "Could not read ${file.name}", error)
        null
    }

    private fun writeJson(file: File, json: JSONObject) {
        file.parentFile!!.mkdirs()
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(json.toString().toByteArray())
            atomic.finishWrite(stream)
        } catch (error: IOException) {
            atomic.failWrite(stream)
            throw error
        }
    }
}

private val BACKUP_NAME = Regex("stories/([A-Za-z0-9-]+)/(project\\.json|sound-[0-9]+|picture-[0-9]+)")

private inline fun <reified T : Enum<T>> named(name: String, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: fallback

private fun toJson(project: Project) = JSONObject()
    .put("title", project.story.title)
    .put("blocks", JSONArray(project.story.blocks.map(::toJson)))
    .put("font", project.story.font.name)
    .put("look", project.story.look.name)
    .put("speed", project.story.speed.toDouble())
    .put("quality", project.quality.name)
    .putOpt("soundFile", project.soundFile)
    .putOpt("soundName", project.soundName)
    .put("updatedAt", project.updatedAt)

private fun projectFrom(id: String, json: JSONObject) = Project(
    id = id,
    story = Story(
        title = json.optString("title"),
        // Version 0.2 saved plain text only.
        blocks = json.optJSONArray("blocks")?.let(::blocksFrom) ?: textBlocks(json.optString("text")),
        font = named(json.optString("font"), StoryFont.Abhaya),
        look = named(json.optString("look"), Look.Night),
        speed = json.optDouble("speed", 100.0).toFloat().coerceIn(40f, 240f),
    ),
    quality = named(json.optString("quality"), Quality.Hd720),
    soundFile = json.optString("soundFile").ifEmpty { null },
    soundName = json.optString("soundName").ifEmpty { null },
    updatedAt = json.optLong("updatedAt"),
)

private fun toJson(block: Block): JSONObject = when (block) {
    is Block.Text -> JSONObject().put("id", block.id).put("text", block.rich.text)
        .put("spans", JSONArray(block.rich.spans.map { JSONArray(listOf(it.start, it.end, it.style.name)) }))
    is Block.Picture -> JSONObject().put("id", block.id).put("picture", block.file)
        .put("width", block.width).put("height", block.height)
}

private fun blocksFrom(array: JSONArray): List<Block> = (0 until array.length()).map { index ->
    val json = array.getJSONObject(index)
    val id = json.getInt("id")
    if (json.has("picture")) return@map Block.Picture(id, json.getString("picture"), json.getInt("width"), json.getInt("height"))
    val spans = json.getJSONArray("spans")
    Block.Text(id, Rich.tidy(json.getString("text"), (0 until spans.length()).mapNotNull { at ->
        val span = spans.getJSONArray(at)
        Style.entries.firstOrNull { it.name == span.getString(2) }?.let { Span(span.getInt(0), span.getInt(1), it) }
    }))
}

private fun toJson(video: Video) = JSONObject()
    .put("title", video.title)
    .put("createdAt", video.createdAt)
    .put("width", video.width)
    .put("seconds", video.seconds.toDouble())
    .put("hasSound", video.hasSound)
    .put("inGallery", video.inGallery)

private fun videoFrom(id: String, bytes: Long, json: JSONObject) = Video(
    id = id,
    title = json.optString("title", "Untitled"),
    createdAt = json.optLong("createdAt"),
    width = json.optInt("width", 720),
    seconds = json.optDouble("seconds", 0.0).toFloat(),
    hasSound = json.optBoolean("hasSound"),
    bytes = bytes,
    inGallery = json.optBoolean("inGallery"),
)
