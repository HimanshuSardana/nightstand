package com.nightstand.app.data

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

enum class NeuralTtsModel(
    val key: String,
    val label: String,
    val description: String,
    val sizeLabel: String,
    val url: String,
    val dirName: String,
) {
    SUPERTONIC_3(
        key = "supertonic3",
        label = "Supertonic 3",
        description = "Natural, near real-time",
        sizeLabel = "122 MB",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
        dirName = "supertonic3",
    ),
    PIPER_LESSAC(
        key = "piper_lessac",
        label = "Piper · Lessac",
        description = "Fastest, smallest",
        sizeLabel = "19 MB",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-lessac-medium-int8.tar.bz2",
        dirName = "piper_lessac",
    );

    companion object {
        fun fromKey(key: String?): NeuralTtsModel? = entries.firstOrNull { it.key == key }
    }
}

object NeuralTtsStore {
    fun modelDir(context: Context, model: NeuralTtsModel): File =
        File(File(context.filesDir, "neural-tts"), model.dirName)

    fun isInstalled(context: Context, model: NeuralTtsModel): Boolean {
        val dir = modelDir(context, model)
        val required = when (model) {
            NeuralTtsModel.SUPERTONIC_3 -> listOf(
                "duration_predictor.int8.onnx",
                "text_encoder.int8.onnx",
                "vector_estimator.int8.onnx",
                "vocoder.int8.onnx",
                "tts.json",
                "unicode_indexer.bin",
                "voice.bin",
            )
            NeuralTtsModel.PIPER_LESSAC -> listOf(
                "en_US-lessac-medium.onnx",
                "tokens.txt",
                "espeak-ng-data",
            )
        }
        return required.all { File(dir, it).exists() }
    }

    suspend fun download(
        context: Context,
        model: NeuralTtsModel,
        onProgress: (Float?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val finalDir = modelDir(context, model)
        if (isInstalled(context, model)) {
            withContext(Dispatchers.Main.immediate) { onProgress(1f) }
            return@withContext
        }
        val cacheRoot = File(context.cacheDir, "tts-models").apply { mkdirs() }
        val archive = File(cacheRoot, "${model.key}.tar.bz2.part")
        val tmpDir = File(finalDir.parentFile, "${finalDir.name}.tmp")
        if (tmpDir.exists()) tmpDir.deleteRecursively()
        try {
            val conn = URL(model.url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 180_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "NightstandAndroid/0.1 (personal e-reader)")
            try {
                val code = conn.responseCode
                if (code !in 200..299) throw ApiException("download answered $code")
                val total = conn.contentLengthLong
                var read = 0L
                var lastReport = 0L
                conn.inputStream.use { input ->
                    archive.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            read += n
                            val now = System.currentTimeMillis()
                            if (now - lastReport > 100) {
                                lastReport = now
                                val progress = if (total > 0) {
                                    (read.toFloat() / total.toFloat() * 0.85f).coerceIn(0f, 0.85f)
                                } else {
                                    null
                                }
                                withContext(Dispatchers.Main.immediate) { onProgress(progress) }
                            }
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            withContext(Dispatchers.Main.immediate) { onProgress(0.9f) }
            extractTarBz2(archive, tmpDir)
            if (finalDir.exists()) finalDir.deleteRecursively()
            finalDir.parentFile?.mkdirs()
            if (!tmpDir.renameTo(finalDir)) {
                tmpDir.copyRecursively(finalDir, overwrite = true)
                tmpDir.deleteRecursively()
            }
            if (!isInstalled(context, model)) {
                finalDir.deleteRecursively()
                throw ApiException("the downloaded voice is incomplete")
            }
            withContext(Dispatchers.Main.immediate) { onProgress(1f) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(e.message ?: "could not download the voice")
        } finally {
            archive.delete()
            if (tmpDir.exists()) tmpDir.deleteRecursively()
        }
    }

    fun delete(context: Context, model: NeuralTtsModel) {
        modelDir(context, model).deleteRecursively()
    }

    fun createEngine(context: Context, model: NeuralTtsModel): OfflineTts {
        val dir = modelDir(context, model).absolutePath
        val config = when (model) {
            NeuralTtsModel.SUPERTONIC_3 -> OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    supertonic = OfflineTtsSupertonicModelConfig(
                        durationPredictor = "$dir/duration_predictor.int8.onnx",
                        textEncoder = "$dir/text_encoder.int8.onnx",
                        vectorEstimator = "$dir/vector_estimator.int8.onnx",
                        vocoder = "$dir/vocoder.int8.onnx",
                        ttsJson = "$dir/tts.json",
                        unicodeIndexer = "$dir/unicode_indexer.bin",
                        voiceStyle = "$dir/voice.bin",
                    ),
                    numThreads = 4,
                    debug = false,
                ),
            )
            NeuralTtsModel.PIPER_LESSAC -> OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = "$dir/en_US-lessac-medium.onnx",
                        tokens = "$dir/tokens.txt",
                        dataDir = "$dir/espeak-ng-data",
                    ),
                    numThreads = 2,
                    debug = false,
                ),
            )
        }
        return OfflineTts(config = config)
    }

    private fun extractTarBz2(archive: File, dest: File) {
        dest.mkdirs()
        val destPath = dest.canonicalPath + File.separator
        BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive))).use { bz ->
            TarArchiveInputStream(bz).use { tar ->
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    val raw = entry.name.trimStart('/').trimStart('.', '/')
                    val slash = raw.indexOf('/')
                    if (slash < 0) continue
                    val name = raw.substring(slash + 1)
                    if (name.isBlank()) continue
                    val target = File(dest, name)
                    if (!target.canonicalPath.startsWith(destPath)) continue
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = tar.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                            }
                        }
                    }
                }
            }
        }
    }
}
