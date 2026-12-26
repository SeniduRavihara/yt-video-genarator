package com.senidu.cinematicscroll.render

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.view.Surface
import com.senidu.cinematicscroll.FPS
import com.senidu.cinematicscroll.Quality
import com.senidu.cinematicscroll.Story
import com.senidu.cinematicscroll.frameCount
import com.senidu.cinematicscroll.frameTimeNanos
import com.senidu.cinematicscroll.scrollTop
import java.io.File

/** What the finished file really contains, read back from the file itself. */
data class ExportReport(
    val file: File,
    val encoder: String,
    val width: Int,
    val height: Int,
    val videoSeconds: Float,
    val soundSeconds: Float?,
    val tookSeconds: Float,
)

/**
 * Makes the MP4 on the calling thread, which must stay the same throughout.
 * [checkActive] is called for every frame and throws to cancel.
 */
fun exportVideo(
    context: Context,
    story: Story,
    folder: File,
    sound: Uri?,
    quality: Quality,
    target: File,
    checkActive: () -> Unit,
    onProgress: (Float) -> Unit,
): ExportReport {
    val started = System.nanoTime()
    val art = StoryArt.create(context, story, folder)
    val speed = story.speed * quality.scale
    val frames = frameCount(art.height * quality.scale, quality.height.toFloat(), speed)
    check(frames <= FPS * 60 * 60) { "Videos can be up to one hour long. Make the story shorter or faster." }
    val durationUs = frames * 1_000_000L / FPS

    target.parentFile!!.mkdirs()
    val part = File(target.path + ".part")
    var codec: MediaCodec? = null
    var surface: Surface? = null
    var renderer: FrameRenderer? = null
    var output: Mp4Output? = null
    var track: SoundTrack? = null
    try {
        val mp4 = Mp4Output(part, sound != null).also { output = it }
        val audio = sound?.let { SoundTrack(context, it, durationUs, mp4) }.also { track = it }
        val video = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also { codec = it }
        val capabilities = video.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
        check(capabilities != null && capabilities.isSizeSupported(quality.width, quality.height)) {
            "This phone cannot make ${quality.label} portrait videos. Try 720p."
        }
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, quality.width, quality.height)
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        format.setInteger(MediaFormat.KEY_BIT_RATE, quality.bitRate)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
        format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        video.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val input = video.createInputSurface().also { surface = it }
        video.start()
        val painter = FrameRenderer(input, art, quality).also { renderer = it }

        val info = MediaCodec.BufferInfo()
        /** Returns true once the encoder has delivered its last frame. */
        fun drain(waitUs: Long): Boolean {
            while (true) {
                val index = video.dequeueOutputBuffer(info, waitUs)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) mp4.addVideo(video.outputFormat)
                if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return false
                if (index < 0) continue
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    mp4.writeVideo(video.getOutputBuffer(index)!!, info)
                }
                video.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
            }
        }

        for (frame in 0 until frames) {
            checkActive()
            drain(0)
            painter.drawFrame(scrollTop(frame, quality.height, speed), frameTimeNanos(frame))
            // Keep the sound close to the picture so the file is well interleaved.
            while (audio != null && !audio.finished && audio.writtenUs < frameTimeNanos(frame) / 1000) {
                checkActive()
                audio.step()
            }
            if (frame % 5 == 0) onProgress(frame / frames.toFloat())
        }
        video.signalEndOfInputStream()
        var waits = 0
        while (!drain(10_000)) {
            checkActive()
            check(++waits < 1_500) { "The video encoder did not finish." }
        }
        while (audio != null && !audio.finished) {
            checkActive()
            audio.step()
        }
        mp4.finish()
        val encoderName = video.name
        output?.release()
        output = null
        val report = inspect(part, target, encoderName, (System.nanoTime() - started) / 1e9f)
        check(part.renameTo(target)) { "Could not save the finished video." }
        onProgress(1f)
        return report
    } finally {
        renderer?.release()
        surface?.release()
        codec?.release()
        track?.release()
        runCatching { output?.release() }
        part.delete()
    }
}

private fun inspect(file: File, target: File, encoder: String, took: Float): ExportReport {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.path)
        val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
        fun find(kind: String) = formats.firstOrNull { it.getString(MediaFormat.KEY_MIME)!!.startsWith(kind) }
        val video = checkNotNull(find("video/")) { "The finished file has no picture." }
        return ExportReport(
            file = target,
            encoder = encoder,
            width = video.getInteger(MediaFormat.KEY_WIDTH),
            height = video.getInteger(MediaFormat.KEY_HEIGHT),
            videoSeconds = video.getLong(MediaFormat.KEY_DURATION) / 1e6f,
            soundSeconds = find("audio/")?.let { it.getLong(MediaFormat.KEY_DURATION) / 1e6f },
            tookSeconds = took,
        )
    } finally {
        extractor.release()
    }
}
