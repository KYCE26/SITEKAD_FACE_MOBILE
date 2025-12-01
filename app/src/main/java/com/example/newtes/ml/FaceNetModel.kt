package com.example.newtes.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.util.Log
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.support.common.FileUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

class FaceNetModel(context: Context) {

    private val interpreter: Interpreter
    private val embeddingDim = 192

    // Info Input
    private val inputImageWidth: Int
    private val inputImageHeight: Int
    private val isInputDouble: Boolean
    private val isInputQuantized: Boolean

    // Info Output
    private val isOutputDouble: Boolean

    init {
        val modelBuffer = FileUtil.loadMappedFile(context, "mobile_face_net.tflite")
        val options = Interpreter.Options()
        interpreter = Interpreter(modelBuffer, options)

        // 1. INSPEKSI INPUT
        val inputTensor = interpreter.getInputTensor(0)
        val inputShape = inputTensor.shape()

        inputImageHeight = inputShape[1]
        inputImageWidth = inputShape[2]
        val inputDataType = inputTensor.dataType()

        val expectedSizeFloat = 1 * inputImageWidth * inputImageHeight * 3 * 4
        val actualInputSize = inputTensor.numBytes()

        isInputDouble = (actualInputSize == expectedSizeFloat * 2)
        isInputQuantized = (inputDataType == DataType.UINT8)

        // 2. INSPEKSI OUTPUT
        val outputTensor = interpreter.getOutputTensor(0)
        val expectedOutputSizeFloat = 1 * embeddingDim * 4
        val actualOutputSize = outputTensor.numBytes()

        isOutputDouble = (actualOutputSize == expectedOutputSizeFloat * 2)

        Log.d("FaceNetModel", "Model Loaded. Input Double: $isInputDouble, Output Double: $isOutputDouble")
    }

    fun getFaceEmbedding(image: Bitmap, crop: Rect): FloatArray {
        // 1. Crop & Resize
        val croppedBitmap = cropRectFromBitmap(image, crop)
        val scaledBitmap = Bitmap.createScaledBitmap(croppedBitmap, inputImageWidth, inputImageHeight, true)

        // 2. Convert to Buffer (Pake Rumus Standar -1 s/d 1)
        val inputBuffer = convertBitmapToByteBuffer(scaledBitmap)

        // 3. Output Buffer
        val outputBytesSize = if (isOutputDouble) embeddingDim * 8 else embeddingDim * 4
        val outputBuffer = ByteBuffer.allocateDirect(outputBytesSize)
        outputBuffer.order(ByteOrder.nativeOrder())

        // 4. Run Model
        interpreter.run(inputBuffer, outputBuffer)

        // 5. Baca Output & Cegah Infinity/NaN
        val embeddings = FloatArray(embeddingDim)
        outputBuffer.rewind()

        for (i in 0 until embeddingDim) {
            val value = if (isOutputDouble) outputBuffer.double.toFloat() else outputBuffer.float

            if (value.isNaN() || value.isInfinite()) {
                embeddings[i] = 0.0f
            } else {
                embeddings[i] = value
            }
        }

        // 6. L2 Normalize (Wajib untuk Cosine Similarity)
        return l2Normalize(embeddings)
    }

    private fun l2Normalize(embeddings: FloatArray): FloatArray {
        var sum = 0.0f
        for (f in embeddings) { sum += f * f }
        val magnitude = sqrt(sum)

        if (magnitude > 0) {
            for (i in embeddings.indices) {
                embeddings[i] /= magnitude
            }
        }
        return embeddings
    }

    private fun convertBitmapToByteBuffer(bitmap: Bitmap): ByteBuffer {
        val bytesPerChannel = if (isInputDouble) 8 else if (isInputQuantized) 1 else 4
        val bufferSize = 1 * inputImageWidth * inputImageHeight * 3 * bytesPerChannel

        val byteBuffer = ByteBuffer.allocateDirect(bufferSize)
        byteBuffer.order(ByteOrder.nativeOrder())

        val intValues = IntArray(inputImageWidth * inputImageHeight)
        bitmap.getPixels(intValues, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)

        var pixel = 0
        for (i in 0 until inputImageHeight) {
            for (j in 0 until inputImageWidth) {
                val input = intValues[pixel++]

                val r = Color.red(input)
                val g = Color.green(input)
                val b = Color.blue(input)

                if (isInputDouble) {
                    // --- FLOAT64 (DOUBLE) ---
                    // Rumus Standar: (x - 127.5) / 127.5 -> Range [-1, 1]
                    byteBuffer.putDouble((r - 127.5) / 127.5)
                    byteBuffer.putDouble((g - 127.5) / 127.5)
                    byteBuffer.putDouble((b - 127.5) / 127.5)
                } else if (isInputQuantized) {
                    // --- UINT8 ---
                    // Tidak perlu normalisasi, langsung byte
                    byteBuffer.put(r.toByte())
                    byteBuffer.put(g.toByte())
                    byteBuffer.put(b.toByte())
                } else {
                    // --- FLOAT32 (BIASA) ---
                    // Rumus Standar: (x - 127.5) / 127.5 -> Range [-1, 1]
                    byteBuffer.putFloat((r - 127.5f) / 127.5f)
                    byteBuffer.putFloat((g - 127.5f) / 127.5f)
                    byteBuffer.putFloat((b - 127.5f) / 127.5f)
                }
            }
        }
        return byteBuffer
    }

    private fun cropRectFromBitmap(source: Bitmap, rect: Rect): Bitmap {
        var width = rect.width()
        var height = rect.height()
        var left = rect.left
        var top = rect.top

        // Safety check crop
        if (left < 0) left = 0
        if (top < 0) top = 0
        if (left + width > source.width) width = source.width - left
        if (top + height > source.height) height = source.height - top

        if (width <= 0 || height <= 0) return source

        return Bitmap.createBitmap(source, left, top, width, height)
    }
}