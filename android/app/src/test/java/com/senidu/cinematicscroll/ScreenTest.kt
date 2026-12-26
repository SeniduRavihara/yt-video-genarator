package com.senidu.cinematicscroll

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import com.senidu.cinematicscroll.render.StoryArt
import com.senidu.cinematicscroll.render.writeTestTune
import com.senidu.cinematicscroll.ui.AppTheme
import com.senidu.cinematicscroll.ui.HomeActions
import com.senidu.cinematicscroll.ui.HomeScreen
import com.senidu.cinematicscroll.ui.MakerActions
import com.senidu.cinematicscroll.ui.MakerScreen
import com.senidu.cinematicscroll.ui.VideoActions
import com.senidu.cinematicscroll.ui.VideoScreen
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class ScreenTest {
    @get:Rule val compose = createComposeRule()

    private val now = System.currentTimeMillis()
    private val project = Project("a", sampleStory, updatedAt = now - 3 * 3_600_000)
    private val projects = listOf(
        project,
        Project("b", Story("සඳ එළිය", textBlocks("ගඟ අසබඩ නිහඬයි.\nසඳ එළිය දිය මත නටයි."), StoryFont.Samantha, Look.Sea), updatedAt = now - 86_400_000),
        Project("c", Story("", textBlocks("පරණ ගස යට අපි හමු වුණා."), StoryFont.Malithi, Look.Paper), updatedAt = now - 5 * 86_400_000),
    )
    private val video = Video("v1", "එක රාත්‍රියක", now - 120_000, 720, 19.3f, true, 8_400_000)
    private val store by lazy {
        Store(RuntimeEnvironment.getApplication()).also {
            it.videoFile("v1").parentFile!!.mkdirs()
            it.savePoster("v1", sampleStory, it.folder("a"))
            it.savePoster("v2", projects[1].story, it.folder("b"))
        }
    }

    private fun showContent(dark: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit) {
        // The preview animates forever, so time is moved by hand.
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme(dark) { Surface(Modifier.fillMaxSize()) { content() } } }
        compose.mainClock.advanceTimeBy(500)
    }

    private fun show(
        project: Project = this.project, export: ExportState = ExportState.Idle,
        dark: Boolean = false, actions: MakerActions = MakerActions(),
    ) = showContent(dark) { MakerScreen(project, store.folder(project.id), export, null, actions) }

    private fun showHome(state: AppState, dark: Boolean = false, actions: HomeActions = HomeActions()) =
        showContent(dark) { HomeScreen(state, store::folder, store::posterFile, actions) }

    /** Posters are read on another thread. */
    private fun waitForPosters() {
        Thread.sleep(400)
        compose.mainClock.advanceTimeBy(100)
    }

    private fun save(bitmap: Bitmap, name: String) {
        val file = File("build/screenshots/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shot(name: String) = save(compose.onRoot().captureToImage().asAndroidBitmap(), name)

    @Test fun light() { show(); shot("light") }
    @Test fun dark() { show(dark = true); shot("dark") }

    @Test fun controls() {
        show(project.copy(soundFile = "s", soundName = "Test tune"))
        // Scrolling needs the automatic clock, which only settles once the preview is paused.
        compose.onNodeWithContentDescription("Pause preview").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("1080p").performScrollTo()
        shot("controls")
    }

    @Test fun running() { show(export = ExportState.Running("a", 0.42f), dark = true); shot("running") }

    @Test @Config(qualifiers = "w320dp-h568dp-320dpi")
    fun smallScreen() { show(export = ExportState.Failed("a", "This phone cannot make 1080p portrait videos. Try 720p.")); shot("small-failed") }

    @Test fun `another story can be written during an export`() {
        show(export = ExportState.Running("other", 0.2f))
        compose.onNodeWithText("Make video").assertIsNotEnabled()
        compose.onNodeWithText("Title").assertIsEnabled()
    }

    @Test fun homeStories() {
        var opened: Project? = null
        showHome(AppState(projects = projects, videos = emptyList()), actions = HomeActions(openStory = { opened = it }))
        shot("home-stories")
        compose.onNodeWithText("සඳ එළිය").performClick()
        assertEquals("b", opened?.id)
    }

    @Test fun homeVideos() {
        val videos = listOf(video, video.copy(id = "v2", title = "සඳ එළිය", seconds = 75f, createdAt = now - 90_000_000))
        showHome(AppState(tab = Tab.Videos, projects = projects, videos = videos, export = ExportState.Running("a", 0.6f)), dark = true)
        waitForPosters()
        shot("home-videos")
    }

    @Test fun `backup menu`() {
        var backups = 0
        showHome(AppState(projects = projects, videos = emptyList()), actions = HomeActions(backUp = { backups++ }))
        compose.mainClock.autoAdvance = true
        compose.onNodeWithContentDescription("Backup options").performClick()
        compose.onNodeWithText("Restore stories").assertIsEnabled()
        compose.onNodeWithText("Back up stories").performClick()
        assertEquals(1, backups)
    }

    @Test fun homeEmpty() { showHome(AppState(projects = emptyList(), videos = emptyList())); shot("home-empty") }

    @Test fun `deleting a video asks first`() {
        var deleted: Video? = null
        showHome(AppState(tab = Tab.Videos, projects = projects, videos = listOf(video)), actions = HomeActions(deleteVideo = { deleted = it }))
        compose.mainClock.autoAdvance = true // Nothing moves forever on this screen.
        compose.onNodeWithContentDescription("Delete video: ${video.title}").performClick()
        assertEquals(null, deleted)
        compose.onNodeWithText("Delete").performClick()
        assertEquals(video, deleted)
    }

    @Test fun `finished video can be closed`() {
        var closed = 0
        showContent { VideoScreen(video, true, false, store.posterFile("v1"), VideoActions(close = { closed++ })) }
        waitForPosters()
        shot("video")
        compose.onNodeWithContentDescription("Close").performClick()
        assertEquals(1, closed)
    }

    @Test @Config(qualifiers = "w320dp-h568dp-320dpi")
    fun smallVideo() {
        showContent(dark = true) { VideoScreen(video, false, false, store.posterFile("v1"), VideoActions()) }
        waitForPosters()
        shot("small-video")
    }

    @Test fun `an empty story cannot be exported`() {
        show(Project("x"))
        compose.onNodeWithText("Make video").assertIsNotEnabled()
        shot("empty")
    }

    @Test fun `make video button works`() {
        var clicks = 0
        show(actions = MakerActions(export = { clicks++ }))
        compose.onNodeWithText("Make video").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Pause preview").assertIsEnabled()
        assertEquals(1, clicks)
    }

    @Test fun `every font draws the Sinhala story`() {
        val sheet = Bitmap.createBitmap(720 * StoryFont.entries.size, 1280, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Look.Night.background)
        StoryFont.entries.forEachIndexed { index, font ->
            val art = StoryArt.create(RuntimeEnvironment.getApplication(), sampleStory.copy(font = font), store.folder("a"))
            // Title plus at least five lines of text.
            assertTrue("${font.name} is only ${art.height} high", art.height > 84 + 5 * 46)
            canvas.save()
            canvas.translate(index * 720f, 0f)
            art.draw(canvas, -30f, 1280f)
            canvas.restore()
        }
        save(Bitmap.createScaledBitmap(sheet, sheet.width / 3, sheet.height / 3, true), "fonts")
    }

    @Test fun `test tune is a valid WAV length`() {
        val file = File.createTempFile("tune", ".wav")
        writeTestTune(file)
        assertEquals(44 + 4 * 44_100 * 2L, file.length())
        file.copyTo(File("build/screenshots/tune.wav"), overwrite = true)
        file.delete()
    }

    /** A colourful stand-in for a photo. */
    private fun addPicture(): Block.Picture {
        val bitmap = Bitmap.createBitmap(1600, 1000, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint()
        paint.shader = android.graphics.LinearGradient(0f, 0f, 1600f, 1000f, 0xFFFF8E74.toInt(), 0xFF0A2A43.toInt(), android.graphics.Shader.TileMode.CLAMP)
        Canvas(bitmap).drawRect(0f, 0f, 1600f, 1000f, paint)
        val file = File.createTempFile("photo", ".png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return store.addPicture("a", android.net.Uri.fromFile(file)).also { file.delete() }
    }

    private fun richStory(): Story {
        val picture = addPicture()
        val text = Rich("පළමු කොටස\nඅහස පුරා තරු බැබළුණා.\nගමේ හැමෝම නිදාගෙන.")
            .toggled(Style.Heading, 0, 0).toggled(Style.Bold, 11, 15).toggled(Style.Italic, 37, 40)
        val start = listOf(Block.Text(0, text))
        return sampleStory.copy(blocks = start.withPicture(0, 35, picture.file, picture.width, picture.height))
    }

    @Test fun `styles and pictures are drawn in every font`() {
        val story = richStory()
        val picture = story.blocks[1] as Block.Picture
        assertEquals(1080 to 675, picture.width to picture.height)
        val sheet = Bitmap.createBitmap(720 * StoryFont.entries.size, 1280, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Look.Night.background)
        StoryFont.entries.forEachIndexed { index, font ->
            canvas.save()
            canvas.translate(index * 720f, 0f)
            StoryArt.create(RuntimeEnvironment.getApplication(), story.copy(font = font), store.folder("a")).draw(canvas, -30f, 1280f)
            canvas.restore()
        }
        // The middle of the first picture must not be background.
        assertTrue((300..900).any { sheet.getPixel(360, it) != Look.Night.background })
        save(Bitmap.createScaledBitmap(sheet, sheet.width / 3, sheet.height / 3, true), "rich-fonts")
    }

    @Test fun editor() {
        show(project.copy(story = richStory()))
        waitForPosters()
        compose.onNodeWithContentDescription("Pause preview").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Add a picture").performScrollTo()
        shot("editor")
    }

    @Test fun `typing with bold and heading`() {
        var story by mutableStateOf(Story())
        var place: Pair<Int?, Int>? = null
        val actions = MakerActions(editStory = { story = it(story) }, pickPicture = { id, at -> place = id to at })
        showContent { MakerScreen(project.copy(story = story), store.folder("a"), ExportState.Idle, null, actions) }
        compose.onNodeWithContentDescription("Pause preview").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.mainClock.autoAdvance = true

        val field = compose.onNodeWithText("Your story")
        field.performScrollTo().performClick()
        field.performTextInput("ab ")
        compose.onNodeWithContentDescription("Bold").assertIsOff().performClick().assertIsOn()
        field.performTextInput("c")
        field.performTextInput("d")
        compose.onNodeWithContentDescription("Bold").assertIsOn().performClick()
        field.performTextInput("e")
        assertEquals(Rich("ab cde", listOf(Span(3, 5, Style.Bold))), (story.blocks.single() as Block.Text).rich)

        compose.onNodeWithContentDescription("Heading").performClick().assertIsOn()
        assertTrue((story.blocks.single() as Block.Text).rich.has(Style.Heading, 0, 6))
        compose.onNodeWithContentDescription("Add a picture here").performClick()
        assertEquals(0 to 6, place)
        shot("typing")
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Make video").assertIsEnabled()
    }

    @Test fun `removing a picture joins the text`() {
        var story by mutableStateOf(richStory())
        showContent {
            MakerScreen(project.copy(story = story), store.folder("a"), ExportState.Idle, null, MakerActions(editStory = { story = it(story) }))
        }
        compose.onNodeWithContentDescription("Pause preview").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithContentDescription("Remove picture").performScrollTo().performClick()
        assertEquals(1, story.blocks.size)
        compose.onNodeWithText("Your story").assertIsEnabled()
    }
}
