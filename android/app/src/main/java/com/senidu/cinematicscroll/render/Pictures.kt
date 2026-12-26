package com.senidu.cinematicscroll.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.LruCache
import java.io.File
import java.io.IOException
import kotlin.math.min
import kotlin.math.roundToInt

/** Story pictures. They are shrunk when added, and kept in a limited part of memory when drawn. */
object Pictures {
    private const val MAX_WIDTH = 1080
    private const val MAX_HEIGHT = 2400

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Null when the file is missing or damaged. */
    fun load(file: File): Bitmap? =
        cache.get(file.path) ?: BitmapFactory.decodeFile(file.path)?.also { cache.put(file.path, it) }

    /** Copies a photo to [target], turned the right way up and no larger than a video needs. */
    fun import(context: Context, source: Uri, target: File): Bitmap {
        val bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, source)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = fit(info.size.width, info.size.height)
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        } else decodeOld(context, source)
        target.outputStream().use {
            val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            if (!bitmap.compress(format, 92, it)) throw IOException("Could not store the picture")
        }
        return bitmap
    }

    private fun fit(width: Int, height: Int) = min(1f, min(MAX_WIDTH / width.toFloat(), MAX_HEIGHT / height.toFloat()))

    /** Android 8 has no decoder that shrinks and turns photos by itself. */
    private fun decodeOld(context: Context, source: Uri): Bitmap {
        fun <T> read(use: (java.io.InputStream) -> T): T =
            (context.contentResolver.openInputStream(source) ?: throw IOException("No access to the picture")).use(use)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        read { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0) throw IOException("Not a picture")
        val degrees = read {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (min(options.outWidth, options.outHeight) / (options.inSampleSize * 2) >= MAX_WIDTH) options.inSampleSize *= 2
        val raw = read { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException("Not a picture")
        val sideways = degrees == 90f || degrees == 270f
        val scale = if (sideways) fit(raw.height, raw.width) else fit(raw.width, raw.height)
        val matrix = Matrix().apply { postScale(scale, scale); postRotate(degrees) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    }
}
