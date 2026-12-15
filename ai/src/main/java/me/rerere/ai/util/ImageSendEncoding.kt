package me.rerere.ai.util

import android.graphics.Bitmap
import android.os.Build
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/** Shared by local image inputs (including OCR), never by the original file store. */
object ImageSendEncoding {
    const val DEFAULT_QUALITY = 85

    @Volatile
    var qualityProvider: () -> Int = { DEFAULT_QUALITY }
}

internal data class ImageEncoding(val quality: Int, val sdk: Int) {
    val png = quality == 0 && sdk < 29
    val mimeType = if (png) "image/png" else "image/webp"
    val cacheTag = "$mimeType|$quality|$sdk"

    // API 29 introduced lossless encoding at WEBP quality 100. API 30 split the
    // formats; WEBP_LOSSLESS's quality parameter controls effort, not fidelity.
    val encoderQuality = when {
        png -> 100
        quality == 0 -> if (sdk == 29) 100 else 75
        sdk == 29 -> quality.coerceAtMost(99)
        else -> quality
    }

    @Suppress("DEPRECATION")
    fun compress(bitmap: Bitmap, output: OutputStream): Boolean {
        val format = when {
            png -> Bitmap.CompressFormat.PNG
            Build.VERSION.SDK_INT < 30 -> Bitmap.CompressFormat.WEBP
            quality == 0 -> Bitmap.CompressFormat.WEBP_LOSSLESS
            else -> Bitmap.CompressFormat.WEBP_LOSSY
        }
        return bitmap.compress(format, encoderQuality, output)
    }
}

/** Inspect container headers before either cropping or encoding flattens an animation. */
fun isAnimatedUpload(stream: InputStream): Boolean {
    val input = DataInputStream(stream.buffered())
    try {
        return when (input.readInt()) {
            0x47494638 -> true // GIF8
            0x52494646 -> { // RIFF size, WEBP, VP8X size, feature flags
                input.readInt()
                if (input.readInt() != 0x57454250 || input.readInt() != 0x56503858) return false
                input.readInt()
                (input.readUnsignedByte() and 2) != 0
            }
            0x89504E47.toInt() -> {
                if (input.readInt() != 0x0D0A1A0A) return false
                // APNG requires acTL before the first IDAT. Skip ancillary data without decoding.
                while (true) {
                    val size = input.readInt()
                    when (input.readInt()) {
                        0x6163544C -> return true // acTL
                        0x49444154, 0x49454E44 -> break // IDAT / IEND
                    }
                    if (size !in 0..Int.MAX_VALUE - 4 || input.skipBytes(size + 4) != size + 4) break
                }
                false
            }
            else -> false
        }
    } catch (_: EOFException) {
        return false
    }
}
