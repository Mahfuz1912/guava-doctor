package com.guavacare.ai.ai.preprocessing

import android.graphics.Bitmap
import android.graphics.Color
import com.guavacare.ai.core.constants.ModelConstants
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Exact MobileNetV2 RGB preprocessing matching training:
 * 1. If the photo is not square, center-crop to a square (`min(width, height)`).
 * 2. Resize to 224 x 224 RGB with bilinear filtering.
 * 3. Convert to float32 and normalize: `value = pixel / 127.5f - 1.0f` (range [-1.0, 1.0]).
 *    No additional mean/std normalization.
 * 4. Pack into a direct ByteBuffer with channels-last shape `[1, 224, 224, 3]`.
 */
class ImagePreprocessor(
    private val inputSize: Int = ModelConstants.INPUT_IMAGE_SIZE
) {
    fun centerCropToSquare(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        if (width == height) return source
        val side = min(width, height)
        val xOffset = (width - side) / 2
        val yOffset = (height - side) / 2
        return Bitmap.createBitmap(source, xOffset, yOffset, side, side)
    }

    fun resizeForModel(source: Bitmap): Bitmap {
        val argb = if (source.config != Bitmap.Config.ARGB_8888) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            source
        }

        val square = centerCropToSquare(argb)
        if (square != argb && argb != source) {
            argb.recycle()
        }

        if (square.width == inputSize && square.height == inputSize) {
            return square
        }

        val resized = Bitmap.createScaledBitmap(square, inputSize, inputSize, true)
        if (square != source && square != resized) {
            square.recycle()
        }
        return resized
    }

    fun preprocessToByteBuffer(source: Bitmap): ByteBuffer {
        val resized = resizeForModel(source)
        val pixels = IntArray(inputSize * inputSize)
        resized.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
        if (resized != source) {
            resized.recycle()
        }

        val buffer = ByteBuffer
            .allocateDirect(1 * inputSize * inputSize * ModelConstants.INPUT_CHANNELS * 4)
            .order(ByteOrder.nativeOrder())

        for (pixel in pixels) {
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            buffer.putFloat(normalizeChannel(r))
            buffer.putFloat(normalizeChannel(g))
            buffer.putFloat(normalizeChannel(b))
        }
        buffer.rewind()
        return buffer
    }

    fun preprocessPixelsToFloatArray(argbPixels: IntArray): FloatArray {
        val out = FloatArray(argbPixels.size * 3)
        var offset = 0
        for (pixel in argbPixels) {
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            out[offset++] = normalizeChannel(r)
            out[offset++] = normalizeChannel(g)
            out[offset++] = normalizeChannel(b)
        }
        return out
    }

    fun normalizeChannel(channel0To255: Int): Float = (channel0To255 / 127.5f) - 1.0f
}
