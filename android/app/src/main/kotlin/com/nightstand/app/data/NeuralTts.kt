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
    val files: List<String> = emptyList(),
    val fileSizes: Map<String, Long> = emptyMap(),
) {
    SUPERTONIC_3(
        key = "supertonic3",
        label = "Supertonic 3",
        description = "Natural, near real-time",
        sizeLabel = "122 MB",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
        dirName = "supertonic3",
    ),
    NEUTTS_MINI_1(
        key = "neutts_mini_1",
        label = "NeuTTS Mini 1",
        description = "Tiny, very fast, natural",
        sizeLabel = "36 MB",
        url = "https://huggingface.co/neuphonic/neutts-mini-1/resolve/main/",
        dirName = "neutts_mini_1",
        files = listOf(
            "amelia.mtv",
            "neutts-decoder-q8_0.gguf",
            "neutts-backbone-q8_0.gguf",
        ),
        fileSizes = mapOf(
            "amelia.mtv" to 88_376L,
            "neutts-decoder-q8_0.gguf" to 1_718_944L,
            "neutts-backbone-q8_0.gguf" to 35_324_448L,
        ),
    ),
    PHONON_31M(
        key = "phonon_31m",
        label = "Phonon 31M",
        description = "Streaming, natural",
        sizeLabel = "62 MB",
        url = "https://huggingface.co/gradium/phonon-31m-en/resolve/main/",
        dirName = "phonon_31m",
        files = listOf(
            "config.json",
            "tokenizer.json",
            "tokenizer.model",
            "model.q8.gguf",
            "default-voice.safetensors",
        ),
        fileSizes = mapOf(
            "config.json" to 4_634L,
            "tokenizer.json" to 277_967L,
            "tokenizer.model" to 65_045L,
            "model.q8.gguf" to 64_512_352L,
            "default-voice.safetensors" to 256_136L,
        ),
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
            NeuralTtsModel.NEUTTS_MINI_1 -> listOf(
                "neutts-backbone-q8_0.gguf",
                "neutts-decoder-q8_0.gguf",
                "amelia.mtv",
            )
            NeuralTtsModel.PHONON_31M -> listOf(
                "config.json",
                "tokenizer.json",
                "model.q8.gguf",
                "default-voice.safetensors",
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
        NativeTtsEngines.ensureInstalled(context, onProgress)
        if (model.files.isNotEmpty()) {
            downloadFiles(context, model, onProgress)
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

    private fun resolveFileUrl(model: NeuralTtsModel, name: String): String = when {
        model == NeuralTtsModel.NEUTTS_MINI_1 && name.endsWith(".mtv") ->
            "https://raw.githubusercontent.com/neuphonic/neutts/main/neutts/voices/$name"
        else -> model.url + name
    }

    private suspend fun downloadFiles(
        context: Context,
        model: NeuralTtsModel,
        onProgress: (Float?) -> Unit,
    ) {
        val finalDir = modelDir(context, model)
        val tmpDir = File(finalDir.parentFile, "${finalDir.name}.tmp")
        if (tmpDir.exists()) tmpDir.deleteRecursively()
        tmpDir.mkdirs()
        val total = model.fileSizes.values.sum().coerceAtLeast(1L)
        var completed = 0L
        var lastReport = 0L
        try {
            for (name in model.files) {
                val dest = File(tmpDir, name)
                val conn = URL(resolveFileUrl(model, name)).openConnection() as HttpURLConnection
                conn.connectTimeout = 15_000
                conn.readTimeout = 180_000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "NightstandAndroid/0.1 (personal e-reader)")
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        if (code == 401 || code == 403) {
                            val host = conn.url.host ?: "huggingface.co"
                            if (host.contains("huggingface.co")) {
                                throw ApiException(
                                    "$name needs Hugging Face access ($code). " +
                                        "Accept the model terms at https://huggingface.co/${model.url.removePrefix("https://huggingface.co/").substringBefore("/resolve/")} " +
                                        "and download the model files manually."
                                )
                            }
                        }
                        throw ApiException("$name answered $code")
                    }
                    conn.inputStream.use { input ->
                        dest.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                completed += n
                                val now = System.currentTimeMillis()
                                if (now - lastReport > 100) {
                                    lastReport = now
                                    val progress = (completed.toFloat() / total * 0.95f).coerceIn(0f, 0.95f)
                                    withContext(Dispatchers.Main.immediate) { onProgress(progress) }
                                }
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }
            withContext(Dispatchers.Main.immediate) { onProgress(0.95f) }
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
            if (tmpDir.exists()) tmpDir.deleteRecursively()
        }
    }

    fun createPhononEngine(context: Context, model: NeuralTtsModel): PhononTTS {
        android.system.Os.setenv("RAYON_NUM_THREADS", "2", true)
        val tts = PhononTTS(modelDir(context, model).absolutePath, "en")
        val voices = runCatching { tts.voices }.getOrElse { emptyList() }
        val chosen = voices.firstOrNull { it == "default" } ?: voices.firstOrNull()
        if (chosen != null) runCatching { tts.setVoice(chosen) }
        return tts
    }

    fun createNeuTtsEngine(context: Context, model: NeuralTtsModel): NeuTts {
        if (!NativeTtsEngines.hasNeutts(context)) {
            throw IllegalStateException("NeuTTS voice engine is not downloaded")
        }
        val dir = modelDir(context, model)
        val voice = File(dir, "amelia.mtv")
        val transcript = "It is part of the National Underground Railroad Network"
        val dataDir = runCatching { NativeTtsEngines.neuttsDataDir() }.getOrElse { dir.absolutePath }
        return NeuTts(
            modelDir = dir.absolutePath,
            dataDir = dataDir,
            voicePath = voice.absolutePath,
            voiceTranscript = transcript,
            voiceLanguage = "en",
        )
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
            NeuralTtsModel.NEUTTS_MINI_1 -> throw IllegalArgumentException("NeuTTS uses NeuTts")
            NeuralTtsModel.PHONON_31M -> throw IllegalArgumentException("Phonon uses PhononTTS")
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
