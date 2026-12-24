package com.nightstand.app.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** Native TTS engines are downloaded on first use so the base APK stays small. */
object NativeTtsEngines {
    private const val version = "v1"
    private const val url =
        "https://github.com/HimanshuSardana/nightstand/releases/download/tts-engines-v1/tts-engines-arm64-v8a.zip"
    private val files = listOf(
        "libonnxruntime.so",
        "libsherpa-onnx-jni.so",
        "libptts_ffi.so",
    )
    private const val neuttsLib = "libneutts.so"
    private const val neuttsData = "neutts-data"

    private var libDir: File? = null
    private var sherpaLoaded = false

    fun init(context: Context) {
        libDir = dir(context)
    }

    private fun dir(context: Context): File =
        File(File(context.filesDir, "tts-engines"), version)

    private fun currentDir(): File = libDir ?: error("TTS engines are not initialized")

    fun isInstalled(context: Context): Boolean {
        val dir = dir(context)
        return files.all { File(dir, it).let { file -> file.exists() && file.length() > 0 } }
    }

    fun hasNeutts(context: Context): Boolean {
        val dir = dir(context)
        return File(dir, neuttsLib).let { it.exists() && it.length() > 0 } &&
            File(dir, neuttsData).isDirectory
    }

    private fun setProgress(onProgress: ((Float?) -> Unit)?, value: Float?) {
        if (onProgress == null) return
        onProgress(value)
    }

    suspend fun ensureInstalled(context: Context, onProgress: ((Float?) -> Unit)? = null) {
        init(context)
        if (isInstalled(context)) {
            setProgress(onProgress, 1f)
            return
        }
        withContext(Dispatchers.IO) {
            val finalDir = dir(context)
            val tmpDir = File(finalDir.parentFile, "${finalDir.name}.tmp")
            val archive = File(context.cacheDir, "tts-engines-arm64-v8a.zip")
            try {
                if (tmpDir.exists()) tmpDir.deleteRecursively()
                tmpDir.mkdirs()
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 15_000
                conn.readTimeout = 180_000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "NightstandAndroid/0.1 (personal e-reader)")
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) throw ApiException("TTS engine download answered $code")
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
                                        (read.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        null
                                    }
                                    withContext(Dispatchers.Main.immediate) { setProgress(onProgress, progress) }
                                }
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
                ZipInputStream(archive.inputStream().buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val name = entry.name.substringAfterLast('/')
                        if (entry.isDirectory) {
                            if (entry.name.contains(neuttsData)) {
                                File(tmpDir, neuttsData).mkdirs()
                            }
                            continue
                        }
                        if (name == neuttsLib) {
                            val target = File(tmpDir, name)
                            target.outputStream().use { output -> zip.copyTo(output) }
                            continue
                        }
                        if (entry.name.contains("$neuttsData/")) {
                            val rel = entry.name.substringAfter("$neuttsData/")
                            if (rel.isNotBlank()) {
                                val target = File(File(tmpDir, neuttsData), rel)
                                target.parentFile?.mkdirs()
                                target.outputStream().use { output -> zip.copyTo(output) }
                            }
                            continue
                        }
                        if (name !in files) continue
                        val target = File(tmpDir, name)
                        target.outputStream().use { output -> zip.copyTo(output) }
                    }
                }
                if (!files.all { File(tmpDir, it).let { file -> file.exists() && file.length() > 0 } }) {
                    throw ApiException("the TTS engine download was incomplete")
                }
                if (finalDir.exists()) finalDir.deleteRecursively()
                finalDir.parentFile?.mkdirs()
                if (!tmpDir.renameTo(finalDir)) {
                    tmpDir.copyRecursively(finalDir, overwrite = true)
                    tmpDir.deleteRecursively()
                }
                withContext(Dispatchers.Main.immediate) { setProgress(onProgress, 1f) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                throw ApiException(e.message ?: "could not download the TTS engines")
            } finally {
                archive.delete()
                if (tmpDir.exists()) tmpDir.deleteRecursively()
            }
        }
    }

    fun loadSherpa() {
        synchronized(this) {
            if (sherpaLoaded) return
            val dir = currentDir()
            val onnx = File(dir, "libonnxruntime.so")
            val jni = File(dir, "libsherpa-onnx-jni.so")
            if (!onnx.exists() || !jni.exists()) {
                throw IllegalStateException("Neural voice engine is not downloaded")
            }
            System.load(onnx.absolutePath)
            System.load(jni.absolutePath)
            sherpaLoaded = true
        }
    }

    fun phononPath(): String {
        val file = File(currentDir(), "libptts_ffi.so")
        if (!file.exists() || file.length() == 0L) {
            throw IllegalStateException("Phonon voice engine is not downloaded")
        }
        return file.absolutePath
    }

    fun neuttsPath(): String {
        val file = File(currentDir(), neuttsLib)
        if (!file.exists() || file.length() == 0L) {
            throw IllegalStateException("NeuTTS voice engine is not downloaded")
        }
        return file.absolutePath
    }

    fun neuttsDataDir(): String {
        val dir = File(currentDir(), neuttsData)
        if (!dir.isDirectory) {
            throw IllegalStateException("NeuTTS voice data is not downloaded")
        }
        return dir.absolutePath
    }
}
