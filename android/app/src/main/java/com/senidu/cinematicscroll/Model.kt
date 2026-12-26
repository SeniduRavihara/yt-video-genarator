package com.senidu.cinematicscroll

import kotlin.math.ceil
import kotlin.math.floor

const val FPS = 30

/** Story sizes are designed for this width and scaled for larger videos. */
const val DESIGN_WIDTH = 720

data class Story(
    val title: String = "",
    val blocks: List<Block> = textBlocks(""),
    val font: StoryFont = StoryFont.Abhaya,
    val look: Look = Look.Night,
    /** Design pixels per second. */
    val speed: Float = 100f,
) {
    val isEmpty get() = title.isBlank() && blocks.all { it is Block.Text && it.rich.text.isBlank() }

    /** Just the start, which is all a small card can show. */
    fun opening() = copy(blocks = blocks.take(3).map {
        if (it is Block.Text) it.copy(rich = it.rich.slice(0, minOf(500, it.rich.text.length))) else it
    })
}

/** A saved story with everything needed to make its video again. */
data class Project(
    val id: String,
    val story: Story = Story(),
    val quality: Quality = Quality.Hd720,
    /** Name of the copied sound inside the project's own folder. */
    val soundFile: String? = null,
    val soundName: String? = null,
    val updatedAt: Long = 0,
) {
    val isEmpty get() = story.isEmpty && soundFile == null
}

/** A finished video in the history. It stays even if its project is changed or deleted. */
data class Video(
    val id: String,
    val title: String,
    val createdAt: Long,
    val width: Int,
    val seconds: Float,
    val hasSound: Boolean,
    val bytes: Long,
    val inGallery: Boolean = false,
)

/** The name shown for a story: its title, or its first words. */
fun displayTitle(story: Story): String =
    story.title.trim().ifEmpty {
        story.blocks.firstNotNullOfOrNull { block ->
            (block as? Block.Text)?.rich?.text?.trim()?.lineSequence()?.first()?.take(40)?.ifEmpty { null }
        } ?: "Untitled"
    }

fun formatSize(bytes: Long): String =
    if (bytes < 1_000_000) "${(bytes / 1000).coerceAtLeast(1)} KB" else "%.1f MB".format(java.util.Locale.ROOT, bytes / 1e6)

enum class StoryFont(val label: String, val regular: Int, val bold: Int) {
    Abhaya("අභය", R.font.abhaya, R.font.abhaya_bold),
    Malithi("මාලිති", R.font.malithi, R.font.malithi),
    Samantha("සමන්ත", R.font.samantha, R.font.samantha),
    Basuru("බසුරු", R.font.basuru, R.font.basuru),
    Arjuna("අර්ජුන", R.font.arjuna, R.font.arjuna),
    Baron("බැරන්", R.font.baron, R.font.baron),
}

enum class Look(val label: String, val background: Int, val title: Int, val text: Int) {
    Night("Night", 0xFF0B0D12.toInt(), 0xFFFFB86B.toInt(), 0xFFF3F1EC.toInt()),
    Paper("Paper", 0xFFF3EBDD.toInt(), 0xFF9C2F1C.toInt(), 0xFF2A2521.toInt()),
    Forest("Forest", 0xFF10251F.toInt(), 0xFFB9E08A.toInt(), 0xFFEAF2EA.toInt()),
    Sea("Sea", 0xFF0A2A43.toInt(), 0xFF7FD6E8.toInt(), 0xFFF0F7FA.toInt()),
}

enum class Quality(val label: String, val width: Int, val height: Int, val bitRate: Int) {
    Hd720("720p", 720, 1280, 5_000_000),
    Hd1080("1080p", 1080, 1920, 10_000_000);

    val scale get() = width / DESIGN_WIDTH.toFloat()
}

/** The story enters from below the frame and ends once it has left at the top. */
fun durationSeconds(artHeight: Float, frameHeight: Float, pixelsPerSecond: Float): Float =
    (artHeight + frameHeight) / pixelsPerSecond

fun frameCount(artHeight: Float, frameHeight: Float, pixelsPerSecond: Float): Int =
    ceil(durationSeconds(artHeight, frameHeight, pixelsPerSecond) * FPS).toInt()

/** The story position at the top edge of a frame. Negative means empty space above the story. */
fun scrollTop(frame: Int, frameHeight: Int, pixelsPerSecond: Float): Float =
    (frame.toDouble() * pixelsPerSecond / FPS - frameHeight).toFloat()

fun frameTimeNanos(frame: Int): Long = frame * 1_000_000_000L / FPS

/** The tiles of the tall story picture that a frame can see. */
fun visibleTiles(top: Float, frameHeight: Int, tileHeight: Int, artHeight: Int): IntRange {
    if (artHeight <= 0 || top >= artHeight || top + frameHeight <= 0) return IntRange.EMPTY
    val first = floor(top / tileHeight).toInt().coerceAtLeast(0)
    val last = (ceil((top + frameHeight) / tileHeight).toInt() - 1).coerceAtMost((artHeight - 1) / tileHeight)
    return first..last
}

/** AAC encoders on phones stop at 48 kHz, so higher rates are divided by this number. */
fun rateDivider(sampleRate: Int): Int = ceil(sampleRate / 48_000.0).toInt().coerceAtLeast(1)

/** Keeps the first [outChannels] channels and averages each group of [divider] frames. */
fun reduceSamples(input: ShortArray, inChannels: Int, outChannels: Int, divider: Int): ShortArray {
    if (inChannels == outChannels && divider == 1) return input
    val frames = input.size / inChannels / divider
    val output = ShortArray(frames * outChannels)
    for (frame in 0 until frames) for (channel in 0 until outChannels) {
        var sum = 0
        for (step in 0 until divider) sum += input[(frame * divider + step) * inChannels + channel]
        output[frame * outChannels + channel] = (sum / divider).toShort()
    }
    return output
}

fun formatTime(seconds: Int): String = "%d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)
