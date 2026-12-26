package com.senidu.cinematicscroll

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import com.senidu.cinematicscroll.render.ExportReport
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Everything around the video encoder, which only exists on a real phone. */
@RunWith(RobolectricTestRunner::class)
class ExportTest {
    private val app = RuntimeEnvironment.getApplication() as CinematicApp
    private val exporter = app.exporter
    private val release = CountDownLatch(1)
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))

    init {
        exporter.render = { _, target, checkActive, onProgress ->
            target.parentFile!!.mkdirs()
            val part = File(target.path + ".part").apply { writeText("half") }
            onProgress(0.5f)
            while (!release.await(5, TimeUnit.MILLISECONDS)) checkActive()
            part.renameTo(target)
            ExportReport(target, "fake", 720, 1280, 12f, null, 1f)
        }
    }

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!check()) {
            assertTrue("Timed out: $what", System.currentTimeMillis() < end)
            // The test clock only moves when told to.
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            Thread.sleep(5)
        }
    }

    private fun model() = AppViewModel(app).also { waitFor("loading") { it.state.value.videos != null } }
    private fun halfway() = waitFor("halfway") { (exporter.state.value as? ExportState.Running)?.progress == 0.5f }

    private fun exporting(): AppViewModel = model().also {
        it.newProject(sampleStory)
        it.startExport()
        halfway()
    }

    @Test fun `a finished video is shown and kept, and the story is locked meanwhile`() {
        val model = exporting()
        model.editStory { it.copy(title = "changed") }
        assertEquals(sampleStory.title, model.state.value.open!!.story.title)
        release.countDown()
        waitFor("video") { model.state.value.viewing != null }
        assertTrue(model.state.value.justMade)
        assertEquals(ExportState.Idle, exporter.state.value)
        assertEquals(listOf(model.state.value.viewing), app.store.loadVideos())
    }

    @Test fun `a reopened app finds the running video and does not harm it`() {
        // Swiping the app away ends its model. Opening it again makes a new one in the same process.
        ViewModelStore().apply { put("screen", exporting()) }.clear()
        val again = model()
        assertTrue(again.state.value.export is ExportState.Running)
        assertTrue(again.state.value.videos!!.isEmpty())
        assertTrue(File(app.store.videoFile(exporter.currentId!!).path + ".part").exists())
        release.countDown()
        waitFor("video") { again.state.value.videos!!.size == 1 }
        assertEquals(again.state.value.videos!!.single(), again.state.value.viewing)
    }

    @Test fun `someone writing another story is not interrupted`() {
        val model = exporting()
        model.closeProject()
        model.newProject(Story("Other"))
        release.countDown()
        waitFor("video") { model.state.value.videos!!.size == 1 }
        assertNull(model.state.value.viewing)
        assertEquals("Other", model.state.value.open!!.story.title)
        assertNotNull(model.state.value.message)
    }

    @Test fun `cancelling leaves nothing behind`() {
        val model = exporting()
        val id = exporter.currentId!!
        model.cancelExport()
        waitFor("cancel") { model.state.value.export == ExportState.Idle }
        app.store.loadVideos()
        assertFalse(File(app.store.videoFile(id).path + ".part").exists())
        assertEquals(0, notifications.size())
    }

    @Test fun `a failure stays with its story until something changes`() {
        exporter.render = { _, _, _, _ -> error("No space") }
        val model = model()
        model.newProject(sampleStory)
        model.startExport()
        waitFor("failure") { model.state.value.export is ExportState.Failed }
        model.editStory { it.copy(title = "New") }
        waitFor("cleared") { model.state.value.export == ExportState.Idle }
    }

    @Test fun `the user is told when the phone closed the app halfway`() {
        app.getSharedPreferences("export", Context.MODE_PRIVATE).edit().putString("project", "p").commit()
        assertTrue(Exporter(app, app.store).state.value is ExportState.Failed)
        assertEquals(ExportState.Idle, Exporter(app, app.store).state.value)
    }

    @Test fun `the service shows progress, then the result, and stops`() {
        exporting()
        assertEquals(ExportService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        val service = Robolectric.buildService(ExportService::class.java).create().startCommand(0, 1)
        val shown = shadowOf(service.get()).lastForegroundNotification
        assertEquals("50%", shadowOf(shown).contentText.toString())
        release.countDown()
        waitFor("service end") { shadowOf(service.get()).isStoppedBySelf }
        assertTrue(notifications.allNotifications.any { shadowOf(it).contentTitle == "Your video is ready" })
        service.destroy()
    }

    @Test fun `the notification can cancel, and a late service stops at once`() {
        exporting()
        val service = Robolectric.buildService(ExportService::class.java).create().startCommand(0, 1)
        service.get().onStartCommand(Intent().setAction("cancel"), 0, 2)
        waitFor("cancel") { exporter.state.value == ExportState.Idle }
        waitFor("service end") { shadowOf(service.get()).isStoppedBySelf }
        service.destroy()
        val late = Robolectric.buildService(ExportService::class.java).create().startCommand(0, 1)
        assertTrue(shadowOf(late.get()).isStoppedBySelf)
        assertNull(shadowOf(late.get()).lastForegroundNotification)
    }

    @Test fun `running out of background time is explained`() {
        val model = exporting()
        val service = Robolectric.buildService(ExportService::class.java).create().startCommand(0, 1)
        service.get().onTimeout(1, 0)
        waitFor("failure") { model.state.value.export is ExportState.Failed }
        assertTrue((model.state.value.export as ExportState.Failed).message.contains("too long"))
    }
}
