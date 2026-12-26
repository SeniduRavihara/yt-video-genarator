package com.senidu.cinematicscroll.render

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** Writes a four-second melody, so sound and looping can be tried without finding a file. */
fun writeTestTune(file: File) {
    val rate = 44_100
    val notes = doubleArrayOf(261.63, 329.63, 392.0, 523.25, 440.0, 392.0, 329.63, 293.66)
    val perNote = rate / 2
    val data = ByteBuffer.allocate(44 + notes.size * perNote * 2).order(ByteOrder.LITTLE_ENDIAN)
    val soundBytes = notes.size * perNote * 2
    data.put("RIFF".toByteArray()).putInt(36 + soundBytes).put("WAVEfmt ".toByteArray())
    data.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    data.put("data".toByteArray()).putInt(soundBytes)
    for (note in notes) for (i in 0 until perNote) {
        val time = i / rate.toDouble()
        val volume = min(1.0, i / 400.0) * exp(-4 * time) * min(1.0, (perNote - i) / 400.0)
        data.putShort((sin(2 * PI * note * time) * volume * 14_000).toInt().toShort())
    }
    file.writeBytes(data.array())
}
