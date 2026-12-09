package com.guavacare.ai.ai.featureextractor

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.guavacare.ai.core.constants.ModelConstants
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

data class FeatureExtractionOutput(
    val featureVector: FloatArray,
    val spatialFeatureMap: Array<Array<FloatArray>>? = null,
    val inferenceTimeMs: Long
)

data class TFLiteTensorMetadata(
    val inputShape: IntArray,
    val outputFeatureShape: IntArray,
    val spatialMapShape: IntArray?,
    val coldInitTimeMs: Long,
    val pooledOutputIndex: Int = 0,
    val spatialOutputIndex: Int = -1
)

internal data class TensorDescriptor(
    val shape: IntArray,
    val dataType: DataType
)

/**
 * Thin internal wrapper around LiteRT/TFLite [Interpreter] so production inference invokes
 * LiteRT directly while unit tests can exercise strict dual-output and single-output tensor
 * contracts on the JVM without native `.so` libraries.
 */
internal interface InterpreterBackend : AutoCloseable {
    val outputTensorCount: Int
    fun getInputTensorDescriptor(index: Int): TensorDescriptor
    fun getOutputTensorDescriptor(index: Int): TensorDescriptor
    fun runForMultipleInputsOutputs(inputs: Array<Any>, outputs: MutableMap<Int, Any>)
}

private class LiteRtInterpreterBackend(
    private val delegate: Interpreter
) : InterpreterBackend {
    override val outputTensorCount: Int
        get() = delegate.outputTensorCount

    override fun getInputTensorDescriptor(index: Int): TensorDescriptor {
        val tensor = delegate.getInputTensor(index)
        return TensorDescriptor(shape = tensor.shape(), dataType = tensor.dataType())
    }

    override fun getOutputTensorDescriptor(index: Int): TensorDescriptor {
        val tensor = delegate.getOutputTensor(index)
        return TensorDescriptor(shape = tensor.shape(), dataType = tensor.dataType())
    }

    override fun runForMultipleInputsOutputs(inputs: Array<Any>, outputs: MutableMap<Int, Any>) {
        delegate.runForMultipleInputsOutputs(inputs, outputs)
    }

    override fun close() {
        delegate.close()
    }
}

/**
 * Persistent TensorFlow Lite / LiteRT Interpreter wrapper for MobileNetV2 FP16 feature extraction.
 * Keeps the interpreter warm in memory to avoid repeated initialization latency per scan.
 *
 * Loads `guava_convmap_fp16.tflite` from:
 *  1. App-private internal storage (`filesDir/models/guava_convmap_fp16.tflite`) if imported in-app, OR
 *  2. Bundled APK assets (`assets/models/guava_convmap_fp16.tflite`).
 *
 * Supports:
 *  - Conv-map single-output TFLite (v4.1 default): `[1, 224, 224, 3]` -> `[1, 7, 7, 1280]`
 *    computes `F = mean(A, axis=(0, 1))` -> 1280 float32 values in the same pass with zero extra runs.
 *  - Single-output pooled TFLite: `[1, 224, 224, 3]` -> `[1, 1280]`
 *  - Dual-output TFLite in any output index order (`[1, 1280]` + `[1, H, W, 1280]`).
 *
 * Output tensor indices are always inspected dynamically at initialization time and passed
 * explicitly to `runForMultipleInputsOutputs`, avoiding single-output index-0 assumptions.
 */
class TFLiteFeatureExtractor internal constructor(
    private val context: Context?,
    private val modelAssetPath: String = ModelConstants.TFLITE_MODEL_ASSET_PATH,
    private val numThreads: Int = 4,
    private val modelFileStorage: ModelFileStorage? = context?.let { ModelFileStorage(it) },
    private val backendFactory: (() -> InterpreterBackend)? = null
) : AutoCloseable {

    constructor(
        context: Context,
        modelAssetPath: String = ModelConstants.TFLITE_MODEL_ASSET_PATH,
        numThreads: Int = 4,
        modelFileStorage: ModelFileStorage = ModelFileStorage(context)
    ) : this(
        context = context,
        modelAssetPath = modelAssetPath,
        numThreads = numThreads,
        modelFileStorage = modelFileStorage,
        backendFactory = null
    )

    private val lock = Any()
    @Volatile
    private var interpreter: InterpreterBackend? = null
    @Volatile
    private var tensorMetadata: TFLiteTensorMetadata? = null

    private var pooledOutputIndex: Int = -1
    private var spatialOutputIndex: Int = -1

    fun ensureInitialized(): TFLiteTensorMetadata {
        tensorMetadata?.let { return it }
        synchronized(lock) {
            tensorMetadata?.let { return it }
            val startMs = SystemClock.elapsedRealtime()
            val tflite: InterpreterBackend = if (backendFactory != null) {
                backendFactory.invoke()
            } else {
                val mappedModel = loadModelBuffer()
                val options = Interpreter.Options().apply {
                    setNumThreads(numThreads)
                }
                try {
                    LiteRtInterpreterBackend(Interpreter(mappedModel, options))
                } catch (t: Throwable) {
                    throw IllegalStateException(
                        "Unable to initialize TFLite interpreter (${t.message}). " +
                            "Ensure the model was exported with standard TFLITE_BUILTINS ops for TFLite 2.16+.",
                        t
                    )
                }
            }

            val inspected = try {
                inspectInterpreterContract(tflite, startMs)
            } catch (t: Throwable) {
                runCatching { tflite.close() }
                throw t
            }

            pooledOutputIndex = inspected.pooledIndex
            spatialOutputIndex = inspected.spatialIndex
            interpreter = tflite
            tensorMetadata = inspected.metadata
            Log.i(
                TAG,
                "LiteRT contract ready: input=${inspected.metadata.inputShape.contentToString()}, " +
                    "pooledIdx=$pooledOutputIndex ${inspected.metadata.outputFeatureShape.contentToString()}, " +
                    "spatialIdx=$spatialOutputIndex ${inspected.metadata.spatialMapShape?.contentToString() ?: "NONE"}"
            )
            return inspected.metadata
        }
    }

    fun extractFeatures(
        inputBuffer: ByteBuffer,
        includeSpatialMap: Boolean = true
    ): FeatureExtractionOutput {
        val meta = ensureInitialized()
        synchronized(lock) {
            val tflite = requireNotNull(interpreter) { "TFLite interpreter was closed." }
            inputBuffer.rewind()
            val startMs = SystemClock.elapsedRealtime()

            val spatialShape = meta.spatialMapShape
            val isSpatialOnly = pooledOutputIndex < 0 && spatialOutputIndex >= 0
            val needsSpatialOutput = isSpatialOnly || (includeSpatialMap && spatialOutputIndex >= 0 && spatialShape != null)

            val pooledOut: Array<FloatArray>? = if (pooledOutputIndex >= 0) {
                Array(1) { FloatArray(ModelConstants.FEATURE_DIMENSION) }
            } else {
                null
            }

            val spatialOut: Array<Array<Array<FloatArray>>>? = if (needsSpatialOutput && spatialShape != null) {
                val h = spatialShape[1]
                val w = spatialShape[2]
                val c = spatialShape[3]
                Array(1) { Array(h) { Array(w) { FloatArray(c) } } }
            } else {
                null
            }

            val outputs = mutableMapOf<Int, Any>()
            if (pooledOut != null) {
                outputs[pooledOutputIndex] = pooledOut
            }
            if (spatialOut != null) {
                outputs[spatialOutputIndex] = spatialOut
            }

            try {
                tflite.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputs)
            } catch (t: Throwable) {
                val msg = "LiteRT tensor execution failed (includeSpatialMap=$includeSpatialMap, " +
                    "pooledOutputIndex=$pooledOutputIndex, spatialOutputIndex=$spatialOutputIndex, " +
                    "requestedOutputKeys=${outputs.keys}): ${t.message}"
                Log.e(TAG, msg, t)
                throw IllegalStateException(msg, t)
            }

            val featureVector: FloatArray = if (pooledOut != null) {
                pooledOut[0]
            } else {
                val convMap = requireNotNull(spatialOut?.get(0)) {
                    "Spatial feature map output buffer was not populated."
                }
                globalAveragePoolSpatialMap(convMap)
            }

            require(featureVector.size == ModelConstants.FEATURE_DIMENSION) {
                "Extracted feature vector length mismatch: expected ${ModelConstants.FEATURE_DIMENSION}, got ${featureVector.size}."
            }
            for (idx in featureVector.indices) {
                val value = featureVector[idx]
                if (!value.isFinite()) {
                    throw IllegalStateException(
                        "Non-finite MobileNetV2 feature value ($value) at index $idx (pooledOutputIndex=$pooledOutputIndex, spatialOutputIndex=$spatialOutputIndex)."
                    )
                }
            }

            val duration = SystemClock.elapsedRealtime() - startMs
            return FeatureExtractionOutput(
                featureVector = featureVector,
                spatialFeatureMap = if (includeSpatialMap) spatialOut?.get(0) else null,
                inferenceTimeMs = duration
            )
        }
    }

    fun currentMetadata(): TFLiteTensorMetadata? = tensorMetadata

    override fun close() {
        synchronized(lock) {
            interpreter?.close()
            interpreter = null
            tensorMetadata = null
        }
    }

    private fun loadModelBuffer(): MappedByteBuffer {
        val storage = requireNotNull(modelFileStorage) { "ModelFileStorage is unavailable." }
        val appContext = requireNotNull(context) { "Android Context is unavailable." }
        if (storage.hasImportedModel()) {
            return mapFileReadOnly(storage.importedModelFile())
        }
        return try {
            appContext.assets.openFd(modelAssetPath).use { afd ->
                FileInputStream(afd.fileDescriptor).use { fis ->
                    fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
                }
            }
        } catch (e: Exception) {
            throw FileNotFoundException(
                "Missing guava_convmap_fp16.tflite in APK assets ($modelAssetPath) and app storage. " +
                    "Import the .tflite file in Settings or bundle it under app/src/main/assets/$modelAssetPath."
            ).apply { initCause(e) }
        }
    }

    private data class InspectedContract(
        val pooledIndex: Int,
        val spatialIndex: Int,
        val metadata: TFLiteTensorMetadata
    )

    companion object {
        private const val TAG = "GuavaBenchmarkLab"

        /**
         * Global Average Pooling over spatial dimensions (axis=(0, 1)):
         *   A shape [H, W, C] -> F shape [C] where F[c] = mean_{h, w} A[h][w][c].
         * Uses Double accumulation to prevent floating-point drift across the 49 spatial cells.
         */
        fun globalAveragePoolSpatialMap(spatialMap: Array<Array<FloatArray>>): FloatArray {
            val height = spatialMap.size
            require(height > 0) { "Spatial feature map height must be > 0." }
            val width = spatialMap[0].size
            require(width > 0) { "Spatial feature map width must be > 0." }
            val channels = spatialMap[0][0].size
            require(channels > 0) { "Spatial feature map channels must be > 0." }

            val sums = DoubleArray(channels)
            for (h in 0 until height) {
                val row = spatialMap[h]
                for (w in 0 until width) {
                    val cell = row[w]
                    for (c in 0 until channels) {
                        val v = cell[c]
                        if (!v.isFinite()) {
                            throw IllegalStateException(
                                "Non-finite spatial conv map activation ($v) at [$h, $w, $c]."
                            )
                        }
                        sums[c] += v.toDouble()
                    }
                }
            }
            val invCount = 1.0 / (height * width).toDouble()
            return FloatArray(channels) { c -> (sums[c] * invCount).toFloat() }
        }

        fun validateModelFile(file: File): TFLiteTensorMetadata {
            val startMs = SystemClock.elapsedRealtime()
            val mapped = mapFileReadOnly(file)
            val tflite = try {
                LiteRtInterpreterBackend(Interpreter(mapped, Interpreter.Options().apply { setNumThreads(2) }))
            } catch (t: Throwable) {
                throw IllegalArgumentException(
                    "TFLite rejected this model (${t.message}). " +
                        "Re-export using TensorFlow Lite TFLITE_BUILTINS with FP16 quantization.",
                    t
                )
            }
            return try {
                inspectInterpreterContract(tflite, startMs).metadata
            } finally {
                tflite.close()
            }
        }

        private fun mapFileReadOnly(file: File): MappedByteBuffer {
            FileInputStream(file).use { fis ->
                return fis.channel.map(FileChannel.MapMode.READ_ONLY, 0L, file.length())
            }
        }

        private fun inspectInterpreterContract(
            tflite: InterpreterBackend,
            startMs: Long
        ): InspectedContract {
            val inputTensor = tflite.getInputTensorDescriptor(0)
            val inputShape = inputTensor.shape
            val inputType = inputTensor.dataType

            require(inputType == DataType.FLOAT32) {
                "Unsupported TFLite input tensor type: $inputType. Expected FLOAT32 in range [-1, 1]."
            }
            require(
                inputShape.contentEquals(
                    intArrayOf(
                        1,
                        ModelConstants.INPUT_IMAGE_SIZE,
                        ModelConstants.INPUT_IMAGE_SIZE,
                        ModelConstants.INPUT_CHANNELS
                    )
                )
            ) {
                "Unexpected TFLite input tensor shape: ${inputShape.contentToString()}. " +
                    "Expected [1, 224, 224, 3]."
            }

            var detectedPooledIdx = -1
            var detectedSpatialIdx = -1
            var pooledShape: IntArray? = null
            var spatialShape: IntArray? = null

            for (i in 0 until tflite.outputTensorCount) {
                val tensor = tflite.getOutputTensorDescriptor(i)
                val shape = tensor.shape
                if (tensor.dataType != DataType.FLOAT32) continue
                when {
                    shape.size == 2 && shape[0] == 1 && shape[1] == ModelConstants.FEATURE_DIMENSION -> {
                        detectedPooledIdx = i
                        pooledShape = shape
                    }
                    shape.size == 4 && shape[0] == 1 && shape[3] == ModelConstants.FEATURE_DIMENSION -> {
                        detectedSpatialIdx = i
                        spatialShape = shape
                    }
                }
            }

            require(detectedPooledIdx >= 0 || detectedSpatialIdx >= 0) {
                "TFLite model missing required FLOAT32 [1, 7, 7, ${ModelConstants.FEATURE_DIMENSION}] conv map or [1, ${ModelConstants.FEATURE_DIMENSION}] feature output tensor."
            }

            val effectiveFeatureShape = pooledShape ?: intArrayOf(1, ModelConstants.FEATURE_DIMENSION)
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            return InspectedContract(
                pooledIndex = detectedPooledIdx,
                spatialIndex = detectedSpatialIdx,
                metadata = TFLiteTensorMetadata(
                    inputShape = inputShape,
                    outputFeatureShape = effectiveFeatureShape,
                    spatialMapShape = spatialShape,
                    coldInitTimeMs = elapsedMs,
                    pooledOutputIndex = detectedPooledIdx,
                    spatialOutputIndex = detectedSpatialIdx
                )
            )
        }
    }
}
