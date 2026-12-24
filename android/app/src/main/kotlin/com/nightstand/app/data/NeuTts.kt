package com.nightstand.app.data

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.PointerByReference
import java.io.File

/**
 * NeuTTS Mini 1 (Neuphonic) on-device TTS via the neutts C runtime (libneutts.so).
 *
 * The runtime expects a model (backbone + decoder GGUF), a voice (.mtv) with its
 * transcript/language, and the text front-end data dir bundled with the engine.
 */
class NeuTts(
    modelDir: String,
    dataDir: String,
    voicePath: String,
    voiceTranscript: String,
    voiceLanguage: String = "en",
) : AutoCloseable {
    private val lib: Lib = Native.load(NativeTtsEngines.neuttsPath(), Lib::class.java)

    private var model: Pointer? = null
    private var voice: Pointer? = null
    private var onAudio: (FloatArray) -> Boolean = { true }
    private var thrown: Throwable? = null

    private val onFrame = Lib.AudioCallback { samples, n, _ ->
        try {
            if (n.toInt() <= 0) return@AudioCallback 1
            val pcm = samples.getFloatArray(0, n.toInt())
            if (onAudio(pcm)) 1 else 0
        } catch (t: Throwable) {
            thrown = t
            0
        }
    }

    init {
        val backbone = File(modelDir, "neutts-backbone-q8_0.gguf").absolutePath
        val decoder = File(modelDir, "neutts-decoder-q8_0.gguf").absolutePath
        val options = Options().apply {
            n_threads = 0
            data_dir = dataDir
            neural_engine = 0 // BACKGROUND
            telemetry = 0
        }

        val modelRef = PointerByReference()
        val status = lib.neutts_model_open(backbone, decoder, options, modelRef)
        if (status != 0) {
            throw IllegalStateException(err(status))
        }
        model = modelRef.value

        val voiceRef = PointerByReference()
        val voiceStatus = lib.neutts_voice_open(model!!, voicePath, voiceTranscript, voiceLanguage, voiceRef)
        if (voiceStatus != 0) {
            lib.neutts_model_close(model!!)
            model = null
            throw IllegalStateException(err(voiceStatus))
        }
        voice = voiceRef.value
    }

    fun speak(text: String, language: String = "en", onAudio: (FloatArray) -> Boolean) {
        val m = model ?: throw IllegalStateException("NeuTTS is closed")
        val v = voice ?: throw IllegalStateException("NeuTTS is closed")
        this.onAudio = onAudio
        thrown = null
        val out = PointerByReference()
        val status = lib.neutts_synthesize_stream(m, v, text, language, 0L, onFrame, null, out)
        val audio = out.value
        if (audio != null) runCatching { lib.neutts_audio_free(audio) }
        thrown?.let {
            thrown = null
            throw it
        }
        if (status != 0) {
            // 1 = invalid arg (e.g. text too long / empty); surface as a normal error.
            throw IllegalStateException(err(status))
        }
    }

    override fun close() {
        voice?.let { runCatching { lib.neutts_voice_close(it) } }
        voice = null
        model?.let { runCatching { lib.neutts_model_close(it) } }
        model = null
    }

    private fun err(status: Int): String {
        val msg = runCatching { lib.neutts_last_error() }.getOrNull()
        return msg?.takeIf { it.isNotBlank() } ?: "NeuTTS error ($status)"
    }

    @Structure.FieldOrder("n_threads", "data_dir", "neural_engine", "telemetry", "reserved")
    class Options : Structure() {
        @JvmField var n_threads: Int = 0
        @JvmField var data_dir: String? = null
        @JvmField var neural_engine: Int = 0
        @JvmField var telemetry: Int = 0
        @JvmField var reserved: IntArray = IntArray(4)
    }

    @Suppress("FunctionName")
    private interface Lib : Library {
        fun neutts_model_open(backbone: String, decoder: String, options: Options, outModel: PointerByReference): Int
        fun neutts_model_close(model: Pointer)
        fun neutts_voice_open(model: Pointer, voicePath: String, transcript: String, language: String, outVoice: PointerByReference): Int
        fun neutts_voice_close(voice: Pointer)
        fun neutts_synthesize_stream(
            model: Pointer,
            voice: Pointer,
            text: String,
            language: String,
            seed: Long,
            onAudio: AudioCallback,
            user: Pointer?,
            outAudio: PointerByReference,
        ): Int
        fun neutts_audio_free(audio: Pointer)
        fun neutts_last_error(): String?

        fun interface AudioCallback : Callback {
            fun invoke(samples: Pointer, n: Long, user: Pointer?): Int
        }
    }
}
