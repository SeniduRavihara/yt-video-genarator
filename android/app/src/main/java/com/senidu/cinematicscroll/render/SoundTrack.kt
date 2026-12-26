package com.senidu.cinematicscroll.render

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.senidu.cinematicscroll.rateDivider
import com.senidu.cinematicscroll.reduceSamples
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decodes a sound file to 16-bit samples and starts again from the beginning when it ends. */
private class LoopingDecoder(context: Context, uri: Uri) {
    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    private val info = MediaCodec.BufferInfo()
    private var inputEnded = false
    private var samplesThisLoop = 0L
    private var inChannels = 0
    private var encoding = AudioFormat.ENCODING_PCM_16BIT
    private var divider = 1
    var sampleRate = 0
        private set
    var channels = 0
        private set

    init {
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("This file has no sound in it.")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).apply {
                configure(format, null, null, 0)
                start()
            }
        } catch (error: Throwable) {
            release()
            throw error
        }
    }

    /** The next piece of sound, or null when the decoder needs another call. */
    fun next(): ShortArray? {
        val codec = codec!!
        if (!inputEnded) {
            val index = codec.dequeueInputBuffer(WAIT_US)
            if (index >= 0) {
                val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                if (size < 0) {
                    codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputEnded = true
                } else {
                    codec.queueInputBuffer(index, 0, size, extractor.sampleTime.coerceAtLeast(0), 0)
                    extractor.advance()
                }
            }
        }
        val index = codec.dequeueOutputBuffer(info, WAIT_US)
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) readFormat(codec.outputFormat)
        if (index < 0) return null
        if (sampleRate == 0) readFormat(codec.outputFormat)
        val buffer = codec.getOutputBuffer(index)!!
        buffer.position(info.offset).limit(info.offset + info.size)
        val samples = toShorts(buffer.slice().order(ByteOrder.nativeOrder()))
        codec.releaseOutputBuffer(index, false)
        samplesThisLoop += samples.size
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
            check(samplesThisLoop > 0) { "This sound file is empty or damaged." }
            samplesThisLoop = 0
            codec.flush()
            extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            inputEnded = false
        }
        return reduceSamples(samples, inChannels, channels, divider).takeIf { it.isNotEmpty() }
    }

    private fun readFormat(format: MediaFormat) {
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        inChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        else AudioFormat.ENCODING_PCM_16BIT
        divider = rateDivider(rate)
        val newRate = rate / divider
        val newChannels = inChannels.coerceAtMost(2)
        check(sampleRate == 0 || (sampleRate == newRate && channels == newChannels)) {
            "This sound file changes format in the middle and cannot be used."
        }
        sampleRate = newRate
        channels = newChannels
    }

    private fun toShorts(buffer: ByteBuffer): ShortArray = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> ShortArray(buffer.remaining() / 2).also { buffer.asShortBuffer().get(it) }
        AudioFormat.ENCODING_PCM_FLOAT -> buffer.asFloatBuffer().let { floats ->
            ShortArray(floats.remaining()) { (floats.get(it).coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort() }
        }
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> ShortArray(buffer.remaining() / 3) { buffer.getShort(it * 3 + 1) }
        AudioFormat.ENCODING_PCM_32BIT -> ShortArray(buffer.remaining() / 4) { buffer.getShort(it * 4 + 2) }
        else -> error("This kind of sound file is not supported. Try an MP3.")
    }

    fun release() {
        codec?.release()
        codec = null
        extractor.release()
    }
}

/** Turns a sound file into an AAC track of exactly the video's length. */
class SoundTrack(context: Context, uri: Uri, private val durationUs: Long, private val output: Mp4Output) {
    private val decoder = LoopingDecoder(context, uri)
    private var encoder: MediaCodec? = null
    private val info = MediaCodec.BufferInfo()
    private var pending = ShortArray(0)
    private var pendingAt = 0
    private var framesSent = 0L
    private var totalFrames = 0L
    private var inputEnded = false
    private var idleSteps = 0
    var finished = false
        private set
    var writtenUs = -1L
        private set

    /** Does a small piece of work. */
    fun step() {
        if (finished) return
        var progressed = false
        if (pendingAt >= pending.size && !inputEnded) {
            decoder.next()?.let {
                pending = it
                pendingAt = 0
                progressed = true
            }
        }
        if (encoder == null && decoder.sampleRate > 0) startEncoder()
        val encoder = encoder
        if (encoder != null) {
            if (feed(encoder)) progressed = true
            if (drain(encoder)) progressed = true
        }
        idleSteps = if (progressed) 0 else idleSteps + 1
        check(idleSteps < 2_000) { "The phone stopped responding while preparing the sound." }
    }

    private fun startEncoder() {
        totalFrames = durationUs * decoder.sampleRate / 1_000_000
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, decoder.sampleRate, decoder.channels)
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        format.setInteger(MediaFormat.KEY_BIT_RATE, if (decoder.channels == 2) 192_000 else 96_000)
        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also {
            // Assigned before configure so release() also covers a failed configure.
            encoder = it
            it.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            it.start()
        }
    }

    private fun feed(encoder: MediaCodec): Boolean {
        if (inputEnded || pendingAt >= pending.size) return false
        val index = encoder.dequeueInputBuffer(WAIT_US)
        if (index < 0) return false
        val buffer = encoder.getInputBuffer(index)!!.order(ByteOrder.nativeOrder())
        buffer.clear()
        val channels = decoder.channels
        val left = ((totalFrames - framesSent) * channels).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val count = minOf(pending.size - pendingAt, buffer.remaining() / 2, left) / channels * channels
        buffer.asShortBuffer().put(pending, pendingAt, count)
        val timeUs = framesSent * 1_000_000 / decoder.sampleRate
        pendingAt += count
        framesSent += count / channels
        inputEnded = framesSent >= totalFrames
        encoder.queueInputBuffer(index, 0, count * 2, timeUs, if (inputEnded) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
        return true
    }

    private fun drain(encoder: MediaCodec): Boolean {
        var progressed = false
        while (!finished) {
            val index = encoder.dequeueOutputBuffer(info, 0)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                output.addAudio(encoder.outputFormat)
                progressed = true
                continue
            }
            if (index < 0) break
            progressed = true
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                output.writeAudio(encoder.getOutputBuffer(index)!!, info)
                writtenUs = info.presentationTimeUs
            }
            encoder.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) finished = true
        }
        return progressed
    }

    fun release() {
        decoder.release()
        encoder?.release()
    }
}

private const val WAIT_US = 5_000L
