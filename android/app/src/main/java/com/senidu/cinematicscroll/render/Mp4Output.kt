package com.senidu.cinematicscroll.render

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/** Writes the MP4. Samples wait in memory until every track is known, as the muxer requires. */
class Mp4Output(file: File, private val hasAudio: Boolean) {
    private class Waiting(val video: Boolean, val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var videoTrack = -1
    private var audioTrack = -1
    private var started = false
    private val waiting = mutableListOf<Waiting>()

    fun addVideo(format: MediaFormat) {
        videoTrack = muxer.addTrack(format)
        startWhenReady()
    }

    fun addAudio(format: MediaFormat) {
        audioTrack = muxer.addTrack(format)
        startWhenReady()
    }

    fun writeVideo(data: ByteBuffer, info: MediaCodec.BufferInfo) = write(true, data, info)
    fun writeAudio(data: ByteBuffer, info: MediaCodec.BufferInfo) = write(false, data, info)

    private fun startWhenReady() {
        if (videoTrack < 0 || (hasAudio && audioTrack < 0)) return
        muxer.start()
        started = true
        waiting.forEach { muxer.writeSampleData(if (it.video) videoTrack else audioTrack, it.data, it.info) }
        waiting.clear()
    }

    private fun write(video: Boolean, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (started) {
            muxer.writeSampleData(if (video) videoTrack else audioTrack, data, info)
            return
        }
        val source = data.duplicate()
        source.position(info.offset).limit(info.offset + info.size)
        val copy = ByteBuffer.allocateDirect(info.size)
        copy.put(source).flip()
        waiting += Waiting(video, copy, MediaCodec.BufferInfo().apply {
            set(0, info.size, info.presentationTimeUs, info.flags)
        })
    }

    /** Completes the file. Throws if it could not be written, for example when storage is full. */
    fun finish() {
        check(started) { "The video encoder produced nothing." }
        muxer.stop()
    }

    fun release() = muxer.release()
}
