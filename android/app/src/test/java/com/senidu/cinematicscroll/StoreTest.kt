package com.senidu.cinematicscroll

import android.app.Application
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class StoreTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val project = Project("p", sampleStory.copy(look = Look.Sea, speed = 77f), Quality.Hd1080, "s", "මගේ.mp3", 10)

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!check()) {
            assertTrue("Timed out: $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @org.junit.Before fun addSoundFile() {
        File(app.filesDir, "projects/p").mkdirs()
        File(app.filesDir, "projects/p/s").writeText("sound")
    }

    @Test fun `a missing sound is dropped`() {
        Store(app).saveProject(project)
        File(app.filesDir, "projects/p/s").delete()
        assertEquals(listOf(project.copy(soundFile = null, soundName = null)), Store(app).loadProjects())
    }

    @Test fun `projects survive a restart`() {
        Store(app).saveProject(project)
        assertEquals(listOf(project), Store(app).loadProjects())
    }

    @Test fun `styles and pictures survive a restart`() {
        val blocks = listOf(Block.Text(3, Rich("ab\ncd", listOf(Span(0, 1, Style.Bold), Span(3, 5, Style.Heading)))))
            .withPicture(3, 2, "picture-1", 40, 30)
        val rich = project.copy(story = Story("T", blocks))
        Store(app).saveProject(rich)
        assertEquals(rich, Store(app).loadProjects().single())
    }

    @Test fun `stories from version 0_2 still open`() {
        File(app.filesDir, "projects/p/project.json").writeText("""{"title":"T","text":"one\ntwo","updatedAt":5}""")
        assertEquals(Story("T", textBlocks("one\ntwo")), Store(app).loadProjects().single().story)
    }

    @Test fun `unused pictures are deleted and used ones stay`() {
        val folder = File(app.filesDir, "projects/p")
        listOf("picture-1", "picture-2").forEach { File(folder, it).writeText("x") }
        val used = textBlocks("").withPicture(null, 0, "picture-1", 1, 1)
        Store(app).deleteUnusedPictures(project.copy(story = Story("T", used)))
        assertEquals(setOf("picture-1", "s"), folder.list()!!.toSet())
    }

    @Test fun `stories in the removed Siri font open in Abhaya`() {
        File(app.filesDir, "projects/p/project.json").writeText("""{"title":"T","font":"Siri","updatedAt":5}""")
        assertEquals(StoryFont.Abhaya, Store(app).loadProjects().single().story.font)
    }

    private fun backup() = ByteArrayOutputStream().also { Store(app).writeBackup(it) }.toByteArray()

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()) }
        }
    }.toByteArray()

    @Test fun `a backup brings back stories with pictures and sound after a reinstall`() {
        File(app.filesDir, "projects/p/picture-1").writeText("photo")
        File(app.filesDir, "projects/p/sound-1").writeText("tune")
        val story = Story("T", textBlocks("a").withPicture(0, 1, "picture-1", 4, 3))
        val full = project.copy(story = story, soundFile = "sound-1")
        Store(app).saveProject(full)
        val bytes = backup()
        File(app.filesDir, "projects").deleteRecursively()
        val restored = Store(app).readBackup(bytes.inputStream())
        assertEquals(1 to 0, restored.added to restored.alreadyHere)
        assertEquals(listOf(full), Store(app).loadProjects())
        assertEquals("photo", File(app.filesDir, "projects/p/picture-1").readText())
        assertEquals("tune", File(app.filesDir, "projects/p/sound-1").readText())
        assertTrue(app.cacheDir.listFiles()!!.none { it.name.startsWith("restore-") })
    }

    @Test fun `restoring never replaces a story`() {
        val store = Store(app)
        store.saveProject(project)
        val bytes = backup()
        assertEquals(0, store.readBackup(bytes.inputStream()).added)
        val newer = project.copy(story = Story("Newer"), updatedAt = 20)
        store.saveProject(newer)
        assertEquals(1, store.readBackup(bytes.inputStream()).added)
        assertEquals(listOf("Newer", project.story.title), store.loadProjects().map { it.story.title })
        assertEquals(newer, store.loadProjects().first())
    }

    @Test fun `wrong, damaged and harmful files change nothing`() {
        val store = Store(app)
        store.saveProject(project)
        val before = app.filesDir.walk().map { it.path }.toSet()
        val good = backup()
        val bad = listOf(
            "hello".toByteArray(), good.copyOf(good.size / 3), zip("photo.jpg" to "x"),
            zip("stories/x/project.json" to "{broken"), zip("stories/../../evil" to "x", "stories/x/evil.sh" to "x"),
        )
        for (bytes in bad) {
            assertTrue(runCatching { store.readBackup(bytes.inputStream()) }.isFailure)
            assertEquals(before, app.filesDir.walk().map { it.path }.toSet())
        }
    }

    @Test fun `backup and restore through the app`() {
        val file = File(app.cacheDir, "backup.zip")
        val model = AppViewModel(app)
        waitFor("loading") { model.state.value.videos != null }
        model.newProject(sampleStory)
        model.closeProject()
        model.backUp(android.net.Uri.fromFile(file))
        waitFor("backup") { model.state.value.message == "Backed up 1 story." }
        model.deleteProject(model.state.value.projects!!.single())
        waitFor("delete") { Store(app).loadProjects().isEmpty() }
        model.restore(android.net.Uri.fromFile(file))
        waitFor("restore") { model.state.value.message == "Restored 1 story." }
        assertEquals(sampleStory, model.state.value.projects!!.single().story)
        // A restored story can be changed and saved like any other.
        model.openProject(model.state.value.projects!!.single())
        model.editStory { it.copy(title = "After") }
        model.closeProject()
        assertEquals("After", Store(app).loadProjects().single().story.title)
    }

    @Test fun `an older save never replaces a newer one or a deleted project`() {
        val store = Store(app)
        store.saveProject(project)
        store.saveProject(project.copy(story = Story("old"), updatedAt = 9))
        assertEquals(project, store.loadProjects().single())
        store.deleteProject("p")
        store.saveProject(project.copy(updatedAt = 11))
        assertTrue(store.loadProjects().isEmpty())
    }

    @Test fun `a damaged project does not hide the others`() {
        val store = Store(app)
        store.saveProject(project)
        File(app.filesDir, "projects/bad").mkdirs()
        File(app.filesDir, "projects/bad/project.json").writeText("{broken")
        assertEquals(listOf(project), store.loadProjects())
    }

    @Test fun `video history survives a restart and unfinished files are removed`() {
        val store = Store(app)
        val video = Video("v", "Title", 5, 720, 19.5f, true, 3, inGallery = true)
        store.saveVideo(video)
        store.savePoster("v", sampleStory, store.folder("p"))
        store.videoFile("v").writeBytes(byteArrayOf(1, 2, 3))
        val unfinished = File(store.videoFile("w").path + ".part").apply { writeText("x") }
        assertEquals(listOf(video), Store(app).loadVideos())
        assertFalse(unfinished.exists())
        store.deleteVideo("v")
        assertTrue(store.loadVideos().isEmpty())
        assertFalse(store.posterFile("v").exists())
    }

    @Test fun `written stories are saved and blank ones are not kept`() {
        val model = AppViewModel(app)
        waitFor("loading") { model.state.value.videos != null }
        model.newProject()
        model.editStory { it.copy(title = "සිහිනය") }
        model.closeProject()
        assertNull(model.state.value.open)
        assertEquals("සිහිනය", Store(app).loadProjects().single().story.title)

        model.newProject()
        model.closeProject()
        assertEquals(1, model.state.value.projects!!.size)
        assertEquals(1, AppViewModel(app).also { m -> waitFor("reload") { m.state.value.projects != null } }.state.value.projects!!.size)
    }

    @Test fun `sound is copied into the project and removed with it`() {
        val model = AppViewModel(app)
        waitFor("loading") { model.state.value.videos != null }
        model.newProject(sampleStory)
        model.useTestTune()
        waitFor("sound") { model.state.value.adding == null }
        val open = model.state.value.open!!
        assertEquals("Test tune", open.soundName)
        val file = model.store.soundFile(open)
        assertNotNull(file)
        assertTrue(file!!.length() > 300_000)
        model.closeProject()
        model.deleteProject(open)
        waitFor("delete") { !file.exists() }
        assertTrue(model.state.value.projects!!.isEmpty())
    }
}
