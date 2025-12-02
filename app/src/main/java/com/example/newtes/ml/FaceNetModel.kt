package com.example.newtes.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.support.common.FileUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

class FaceNetModel(context: Context) : AutoCloseable {

    private val interpreter: Interpreter
    private val embeddingDim = 192
    private val inputSize = 112

    // Model lu punya Batch Size = 2 (float32[2, 112, 112, 3])
    // Jadi kita harus siapin wadah buat 2 gambar sekaligus.
    private val BATCH_SIZE = 2

    private val inputBuffer: ByteBuffer
    private val outputBuffer: ByteBuffer

    init {
        val modelBuffer = FileUtil.loadMappedFile(context, "mobile_face_net.tflite")
        val options = Interpreter.Options()
        interpreter = Interpreter(modelBuffer, options)

        // 1. INPUT BUFFER (FLOAT32 x 2 GAMBAR)
        // Ukuran: 2 * 112 * 112 * 3 * 4 bytes = 301.056 Bytes
        inputBuffer = ByteBuffer.allocateDirect(BATCH_SIZE * inputSize * inputSize * 3 * 4)
        inputBuffer.order(ByteOrder.nativeOrder())

        // 2. OUTPUT BUFFER (FLOAT32 x 2 HASIL)
        // Ukuran: 2 * 192 * 4 bytes
        outputBuffer = ByteBuffer.allocateDirect(BATCH_SIZE * embeddingDim * 4)
        outputBuffer.order(ByteOrder.nativeOrder())

        Log.d("FaceNetModel", "Init Batch 2. Input: 301056 bytes. Output: ${outputBuffer.capacity()}")
    }

    fun getFaceEmbedding(image: Bitmap, crop: Rect): FloatArray {
        // 1. Crop & Scale
        val croppedBitmap = cropRectFromBitmap(image, crop)
        val scaledBitmap = Bitmap.createScaledBitmap(croppedBitmap, inputSize, inputSize, true)

        // 2. ISI BUFFER DENGAN 2 GAMBAR KEMBAR (DUPLIKASI)
        fillBufferWithDuplicateFace(scaledBitmap)

        // 3. JALANKAN MODEL
        outputBuffer.rewind()
        interpreter.run(inputBuffer, outputBuffer)

        // 4. AMBIL HASIL (Cuma ambil wajah pertama aja, index 0)
        val embeddings = FloatArray(embeddingDim)
        outputBuffer.rewind()
        for (i in 0 until embeddingDim) {
            embeddings[i] = outputBuffer.float
        }

        // (Wajah kedua diabaikan/dibuang karena isinya sama aja)

        return l2Normalize(embeddings)
    }

    // Fungsi ini mengisi Buffer dengan wajah yang sama sebanyak 2 KALI
    // Supaya kuota Batch Size 2 terpenuhi.
    private fun fillBufferWithDuplicateFace(bitmap: Bitmap) {
        inputBuffer.rewind()

        val intValues = IntArray(inputSize * inputSize)
        bitmap.getPixels(intValues, 0, inputSize, 0, 0, inputSize, inputSize)

        // Kita lakukan 2 kali loop untuk mengisi Slot 1 dan Slot 2
        for (batch in 0 until BATCH_SIZE) {
            var pixel = 0
            for (i in 0 until inputSize) {
                for (j in 0 until inputSize) {
                    val value = intValues[pixel++]

                    // Extract RGB
                    val r = (value shr 16 and 0xFF)
                    val g = (value shr 8 and 0xFF)
                    val b = (value and 0xFF)

                    // Normalize (Standar MobileFaceNet: -1 s/d 1)
                    val rFloat = (r - 127.5f) / 127.5f
                    val gFloat = (g - 127.5f) / 127.5f
                    val bFloat = (b - 127.5f) / 127.5f

                    // Masukin ke Buffer sebagai Float
                    inputBuffer.putFloat(rFloat)
                    inputBuffer.putFloat(gFloat)
                    inputBuffer.putFloat(bFloat)
                }
            }
        }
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

    private fun cropRectFromBitmap(source: Bitmap, rect: Rect): Bitmap {
        var width = rect.width()
        var height = rect.height()
        var left = rect.left
        var top = rect.top

        if (left < 0) left = 0
        if (top < 0) top = 0
        if (left + width > source.width) width = source.width - left
        if (top + height > source.height) height = source.height - top

        if (width <= 0 || height <= 0) return source

        return Bitmap.createBitmap(source, left, top, width, height)
    }

    override fun close() {
        interpreter.close()
    }
}