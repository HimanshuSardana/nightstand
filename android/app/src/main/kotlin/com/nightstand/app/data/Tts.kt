package com.nightstand.app.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class TtsVoiceInfo(val name: String, val label: String)

class TtsManager(context: Context) {
    interface Listener {
        fun onWord(itemIndex: Int, start: Int, end: Int)
        fun onFinished()
        fun onError(message: String)
    }

    var listener: Listener? = null
    var onPlayingChanged: ((Boolean) -> Unit)? = null
    var onReady: (() -> Unit)? = null

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val readyDeferred = CompletableDeferred<TextToSpeech>()
    private var engine: TextToSpeech? = null
    private var neuralTts: OfflineTts? = null
    private var phononTts: PhononTTS? = null
    private var neuTts: NeuTts? = null
    private var neuralModelKey: String? = null
    private var activeAudioTrack: AudioTrack? = null
    private var previewJob: Job? = null
    private var previewTrack: AudioTrack? = null
    private var playJob: Job? = null
    private var isPlaying = false
    private var currentUtteranceId: String? = null
    private var currentContinuation: kotlin.coroutines.Continuation<Unit>? = null
    private var currentItem = 0
    private var currentSentenceStart = -1
    private var startItemStored = 0
    private var resumeItem = 0
    private var resumeSentenceStart = -1

    val isReady: Boolean get() = readyDeferred.isCompleted && !readyDeferred.isCancelled
    val playing: Boolean get() = isPlaying

    init {
        var created: TextToSpeech? = null
        var initSucceeded = false
        val tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                initSucceeded = true
                engine = created
                applySettings()
                created?.let { readyDeferred.complete(it) }
                onReady?.invoke()
            } else {
                readyDeferred.completeExceptionally(IllegalStateException("text-to-speech unavailable"))
            }
        }
        created = tts
        if (initSucceeded && !readyDeferred.isCompleted) {
            engine = tts
            applySettings()
            readyDeferred.complete(tts)
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, @Suppress("UNUSED_PARAMETER") audioStart: Int) {
                val id = utteranceId ?: return
                val (item, sentenceStart) = parseId(id) ?: return
                listener?.onWord(item, sentenceStart + start, sentenceStart + end)
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId != null && utteranceId == currentUtteranceId) {
                    val cont = currentContinuation
                    currentContinuation = null
                    cont?.resume(Unit)
                }
            }

            override fun onError(utteranceId: String?) = handleError(utteranceId)

            override fun onError(utteranceId: String?, errorCode: Int) = handleError(utteranceId)
        })
        engine = tts
    }

    private fun handleError(utteranceId: String?) {
        if (utteranceId != null && utteranceId == currentUtteranceId) {
            val cont = currentContinuation
            currentContinuation = null
            cont?.resumeWithException(IllegalStateException("speech error"))
        }
    }

    private fun parseId(id: String): Pair<Int, Int>? {
        val parts = id.split(":")
        if (parts.size != 2) return null
        val item = parts[0].toIntOrNull() ?: return null
        val start = parts[1].toIntOrNull() ?: return null
        return item to start
    }

    fun voices(): List<TtsVoiceInfo> {
        val all = engine?.voices ?: return emptyList()
        return all.filter { it.locale.language == "en" }
            .sortedBy { it.name }
            .map { voice -> TtsVoiceInfo(voice.name, voice.label()) }
    }

    fun preview() {
        val previewText = "The quick brown fox jumps over the lazy dog. This is how narration will sound at this speed."
        val model = selectedNeuralModel()
        if (model != null) {
            previewJob?.cancel()
            previewJob = scope.launch {
                if (!previewNeural(model, previewText)) {
                    runCatching { engine?.speak(previewText, TextToSpeech.QUEUE_FLUSH, Bundle(), "preview") }
                }
            }
            return
        }
        val tts = engine ?: return
        if (!readyDeferred.isCompleted || readyDeferred.isCancelled) return
        runCatching {
            tts.speak(
                previewText,
                TextToSpeech.QUEUE_FLUSH,
                Bundle(),
                "preview",
            )
        }
    }

    private fun Voice.label(): String {
        val lang = locale.getDisplayLanguage(Locale.getDefault())
            .replaceFirstChar { it.uppercase() }
        val network = if (isNetworkConnectionRequired) " · online" else ""
        return "$lang · $name$network"
    }

    fun applySettings() {
        val tts = engine ?: return
        runCatching { tts.setSpeechRate(ServerConfig.ttsRate) }
        val saved = ServerConfig.ttsVoiceName
        runCatching {
            val voices = tts.voices
            val chosen = voices?.firstOrNull { it.name == saved && saved.isNotBlank() }
                ?: voices?.filter { it.locale.language == "en" }?.sortedBy { it.name }?.firstOrNull()
            if (chosen != null) tts.voice = chosen
        }
        if (selectedNeuralModel()?.key != neuralModelKey) {
            releaseNeural()
        }
    }

    fun play(itemCount: Int, startItem: Int, provider: suspend (Int) -> String) {
        startItemStored = startItem
        resumeItem = startItem
        resumeSentenceStart = -1
        launchLoop(itemCount, provider)
    }

    fun resume() {
        val provider = lastProvider ?: return
        launchLoop(lastItemCount, provider)
    }

    fun pause() {
        resumeItem = currentItem
        resumeSentenceStart = currentSentenceStart
        playJob?.cancel()
        playJob = null
        activeAudioTrack?.let { runCatching { it.pause() } }
        previewJob?.cancel()
        previewTrack?.let { runCatching { it.pause() } }
        runCatching { engine?.stop() }
        setPlaying(false)
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        activeAudioTrack?.let { runCatching { it.stop() } }
        previewJob?.cancel()
        previewTrack?.let { runCatching { it.stop() } }
        runCatching { engine?.stop() }
        resumeItem = startItemStored
        resumeSentenceStart = -1
        setPlaying(false)
    }

    fun shutdown() {
        playJob?.cancel()
        playJob = null
        previewJob?.cancel()
        previewJob = null
        releaseNeural()
        runCatching { engine?.stop(); engine?.shutdown() }
        engine = null
        scope.cancel()
    }

    private var lastProvider: (suspend (Int) -> String)? = null
    private var lastItemCount = 0

    private fun setPlaying(value: Boolean) {
        if (isPlaying != value) {
            isPlaying = value
            onPlayingChanged?.invoke(value)
        }
    }

    private data class PrefetchedSentence(
        val modelKey: String,
        val item: Int,
        val start: Int,
        val text: String,
        val audio: Deferred<GeneratedAudio>,
    )

    private fun launchLoop(itemCount: Int, provider: suspend (Int) -> String) {
        lastProvider = provider
        lastItemCount = itemCount
        playJob?.cancel()
        setPlaying(true)
        playJob = scope.launch {
            var pending: PrefetchedSentence? = null
            try {
                var item = resumeItem
                while (item < itemCount) {
                    val text = runCatching { provider(item) }.getOrDefault("")
                    val sentences = splitSentences(text)
                    for (index in sentences.indices) {
                        val (sentenceStart, sentenceText) = sentences[index]
                        if (item == resumeItem && resumeSentenceStart >= 0 && sentenceStart < resumeSentenceStart) {
                            continue
                        }
                        currentItem = item
                        currentSentenceStart = sentenceStart
                        val model = selectedNeuralModel()
                        if (model != null) {
                            if (model == NeuralTtsModel.PHONON_31M || model == NeuralTtsModel.NEUTTS_MINI_1) {
                                val cached = pending
                                pending = null
                                val prefetched = if (
                                    cached != null &&
                                    cached.modelKey == model.key &&
                                    cached.item == item &&
                                    cached.start == sentenceStart &&
                                    cached.text == sentenceText
                                ) {
                                    cached.audio
                                } else {
                                    cached?.audio?.cancel()
                                    null
                                }
                                if (prefetched != null) {
                                    val audio = prefetched.await()
                                    val next = nextSentenceAfter(itemCount, provider, item, sentences, index)
                                    pending = next?.let { (nextItem, nextStart, nextText) ->
                                        PrefetchedSentence(
                                            modelKey = model.key,
                                            item = nextItem,
                                            start = nextStart,
                                            text = nextText,
                                            audio = async(Dispatchers.IO) { synthesize(model, nextText) },
                                        )
                                    }
                                    val playbackRate = ServerConfig.ttsRate
                                    speakNeuralAudio(audio, item, sentenceStart, sentenceText, playbackRate)
                                } else {
                                    val next = nextSentenceAfter(itemCount, provider, item, sentences, index)
                                    val prefetchHolder = arrayOf<PrefetchedSentence?>(null)
                                    val onSynthesisDone = {
                                        if (prefetchHolder[0] == null && next != null) {
                                            val (nextItem, nextStart, nextText) = next
                                            prefetchHolder[0] = PrefetchedSentence(
                                                modelKey = model.key,
                                                item = nextItem,
                                                start = nextStart,
                                                text = nextText,
                                                audio = async(Dispatchers.IO) { synthesize(model, nextText) },
                                            )
                                        }
                                    }
                                    if (model == NeuralTtsModel.NEUTTS_MINI_1) {
                                        speakNeuTtsStreaming(model, item, sentenceStart, sentenceText, onSynthesisDone)
                                    } else {
                                        speakPhononStreaming(model, item, sentenceStart, sentenceText, onSynthesisDone)
                                    }
                                    pending = prefetchHolder[0]
                                }
                            } else {
                                val cached = pending
                                pending = null
                                val audio = if (
                                    cached != null &&
                                    cached.modelKey == model.key &&
                                    cached.item == item &&
                                    cached.start == sentenceStart &&
                                    cached.text == sentenceText
                                ) {
                                    cached.audio.await()
                                } else {
                                    cached?.audio?.cancel()
                                    synthesize(model, sentenceText)
                                }
                                val next = nextSentenceAfter(itemCount, provider, item, sentences, index)
                                pending = next?.let { (nextItem, nextStart, nextText) ->
                                    PrefetchedSentence(
                                        modelKey = model.key,
                                        item = nextItem,
                                        start = nextStart,
                                        text = nextText,
                                        audio = async(Dispatchers.IO) { synthesize(model, nextText) },
                                    )
                                }
                                speakNeuralAudio(audio, item, sentenceStart, sentenceText, 1f)
                            }
                        } else {
                            pending?.audio?.cancel()
                            pending = null
                            speakSystemAndAwait(item, sentenceStart, sentenceText)
                        }
                    }
                    if (item == resumeItem) resumeSentenceStart = -1
                    item++
                }
                setPlaying(false)
                listener?.onFinished()
            } catch (e: CancellationException) {
                pending?.audio?.cancel()
                throw e
            } catch (e: Exception) {
                pending?.audio?.cancel()
                setPlaying(false)
                listener?.onError(e.message ?: "narration failed")
            } finally {
                pending?.audio?.cancel()
            }
        }
    }

    private suspend fun nextSentenceAfter(
        itemCount: Int,
        provider: suspend (Int) -> String,
        item: Int,
        sentences: List<Pair<Int, String>>,
        index: Int,
    ): Triple<Int, Int, String>? {
        if (index + 1 < sentences.size) {
            val (start, text) = sentences[index + 1]
            return Triple(item, start, text)
        }
        var nextItem = item + 1
        while (nextItem < itemCount) {
            val text = runCatching { provider(nextItem) }.getOrDefault("")
            val nextSentences = splitSentences(text)
            if (nextSentences.isNotEmpty()) {
                val (start, sentence) = nextSentences[0]
                return Triple(nextItem, start, sentence)
            }
            nextItem++
        }
        return null
    }

    private suspend fun speakSystemAndAwait(item: Int, sentenceStart: Int, sentenceText: String) {
        val tts = readyDeferred.await()
        suspendCancellableCoroutine<Unit> { cont ->
            val id = "$item:$sentenceStart"
            currentUtteranceId = id
            @Suppress("UNCHECKED_CAST")
            currentContinuation = cont as kotlin.coroutines.Continuation<Unit>
            cont.invokeOnCancellation {
                runCatching { tts.stop() }
            }
            val result = tts.speak(sentenceText, TextToSpeech.QUEUE_ADD, Bundle(), id)
            if (result == TextToSpeech.ERROR) {
                currentContinuation = null
                cont.resume(Unit)
            }
        }
    }

    private fun selectedNeuralModel(): NeuralTtsModel? {
        val model = NeuralTtsModel.fromKey(ServerConfig.ttsModelKey) ?: return null
        return model.takeIf { NeuralTtsStore.isInstalled(appContext, it) }
    }

    private fun releaseNeural() {
        activeAudioTrack?.let { runCatching { it.stop() } }
        activeAudioTrack = null
        previewTrack?.let { runCatching { it.stop(); it.release() } }
        previewTrack = null
        runCatching { neuralTts?.release() }
        neuralTts = null
        runCatching { phononTts?.close() }
        phononTts = null
        runCatching { neuTts?.close() }
        neuTts = null
        neuralModelKey = null
    }

    private suspend fun neuralEngine(model: NeuralTtsModel): OfflineTts {
        synchronized(this) {
            val existing = neuralTts
            if (existing != null && neuralModelKey == model.key) return existing
        }
        val created = withContext(Dispatchers.IO) {
            NativeTtsEngines.ensureInstalled(appContext)
            NeuralTtsStore.createEngine(appContext, model)
        }
        synchronized(this) {
            val existing = neuralTts
            if (existing != null && neuralModelKey == model.key) {
                runCatching { created.release() }
                return existing
            }
            runCatching { neuralTts?.release() }
            neuralTts = null
            runCatching { phononTts?.close() }
            phononTts = null
            runCatching { neuTts?.close() }
            neuTts = null
            neuralTts = created
            neuralModelKey = model.key
            return created
        }
    }

    private suspend fun phononEngine(model: NeuralTtsModel): PhononTTS {
        synchronized(this) {
            val existing = phononTts
            if (existing != null && neuralModelKey == model.key) return existing
        }
        val created = withContext(Dispatchers.IO) {
            NativeTtsEngines.ensureInstalled(appContext)
            NeuralTtsStore.createPhononEngine(appContext, model)
        }
        synchronized(this) {
            val existing = phononTts
            if (existing != null && neuralModelKey == model.key) {
                runCatching { created.close() }
                return existing
            }
            runCatching { neuralTts?.release() }
            neuralTts = null
            runCatching { phononTts?.close() }
            phononTts = null
            runCatching { neuTts?.close() }
            neuTts = null
            phononTts = created
            neuralModelKey = model.key
            return created
        }
    }

    private suspend fun neuttsEngine(model: NeuralTtsModel): NeuTts {
        synchronized(this) {
            val existing = neuTts
            if (existing != null && neuralModelKey == model.key) return existing
        }
        val created = withContext(Dispatchers.IO) {
            NativeTtsEngines.ensureInstalled(appContext)
            NeuralTtsStore.createNeuTtsEngine(appContext, model)
        }
        synchronized(this) {
            val existing = neuTts
            if (existing != null && neuralModelKey == model.key) {
                runCatching { created.close() }
                return existing
            }
            runCatching { neuralTts?.release() }
            neuralTts = null
            runCatching { phononTts?.close() }
            phononTts = null
            runCatching { neuTts?.close() }
            neuTts = null
            neuTts = created
            neuralModelKey = model.key
            return created
        }
    }

    private suspend fun synthesize(model: NeuralTtsModel, text: String): GeneratedAudio {
        val clean = text.trim()
        if (clean.isEmpty()) return GeneratedAudio(FloatArray(0), 24000)
        val speed = ServerConfig.ttsRate
        if (model == NeuralTtsModel.PHONON_31M) {
            val engine = phononEngine(model)
            return withContext(Dispatchers.IO) {
                try {
                    val chunks = ArrayList<FloatArray>()
                    engine.speak(clean) { pcm ->
                        chunks.add(pcm)
                        true
                    }
                    val total = chunks.sumOf { it.size }
                    val merged = FloatArray(total)
                    var offset = 0
                    for (chunk in chunks) {
                        chunk.copyInto(merged, offset)
                        offset += chunk.size
                    }
                    GeneratedAudio(merged, 24000)
                } catch (e: IllegalStateException) {
                    if (e.message?.contains("nothing to synthesize", ignoreCase = true) == true) {
                        GeneratedAudio(FloatArray(0), 24000)
                    } else {
                        throw e
                    }
                }
            }
        }
        if (model == NeuralTtsModel.NEUTTS_MINI_1) {
            val engine = neuttsEngine(model)
            return withContext(Dispatchers.IO) {
                try {
                    val chunks = ArrayList<FloatArray>()
                    engine.speak(clean) { pcm ->
                        chunks.add(pcm)
                        true
                    }
                    val total = chunks.sumOf { it.size }
                    val merged = FloatArray(total)
                    var offset = 0
                    for (chunk in chunks) {
                        chunk.copyInto(merged, offset)
                        offset += chunk.size
                    }
                    GeneratedAudio(merged, 24000)
                } catch (e: IllegalStateException) {
                    if (e.message?.contains("nothing to synthesize", ignoreCase = true) == true) {
                        GeneratedAudio(FloatArray(0), 24000)
                    } else {
                        throw e
                    }
                }
            }
        }
        val tts = neuralEngine(model)
        return withContext(Dispatchers.IO) {
            when (model) {
                NeuralTtsModel.SUPERTONIC_3 -> tts.generateWithConfig(
                    clean,
                    GenerationConfig(
                        sid = 6,
                        speed = speed,
                        numSteps = 5,
                        extra = mapOf("lang" to "en"),
                    ),
                )
                NeuralTtsModel.PIPER_LESSAC -> tts.generate(
                    text = clean,
                    sid = 0,
                    speed = speed,
                )
                NeuralTtsModel.NEUTTS_MINI_1,
                NeuralTtsModel.PHONON_31M -> error("handled above")
            }
        }
    }

    private fun samplesToPcm(samples: FloatArray): ShortArray =
        ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }

    private fun createTrack(audio: GeneratedAudio): AudioTrack? {
        if (audio.samples.isEmpty() || audio.sampleRate <= 0) return null
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(audio.sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(audio.samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
    }

    private fun createStreamingTrack(sampleRate: Int): AudioTrack {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufferSize = (minBuffer.coerceAtLeast(sampleRate / 4) * 2).coerceAtLeast(minBuffer)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private suspend fun speakNeuralAudio(
        audio: GeneratedAudio,
        item: Int,
        sentenceStart: Int,
        sentenceText: String,
        playbackRate: Float = 1f,
    ) {
        val pcm = samplesToPcm(audio.samples)
        if (pcm.isEmpty()) return
        val track = createTrack(audio) ?: return
        activeAudioTrack = track
        val rate = playbackRate.coerceIn(0.5f, 2f)
        try {
            track.write(pcm, 0, pcm.size)
            if (rate != 1f) {
                runCatching {
                    val params = track.playbackParams
                    params.speed = rate
                    params.pitch = 1f
                    track.playbackParams = params
                }
            }
            val words = wordRanges(sentenceText)
            val totalMs = (pcm.size * 1000L / audio.sampleRate / rate).toLong().coerceAtLeast(1L)
            val startedAt = SystemClock.elapsedRealtime()
            var lastWord = -1
            track.play()
            while (true) {
                coroutineContext.ensureActive()
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                if (words.isNotEmpty() && elapsed < totalMs) {
                    val index = ((elapsed.toFloat() / totalMs) * words.size)
                        .toInt().coerceIn(0, words.size - 1)
                    if (index != lastWord) {
                        lastWord = index
                        val (start, end) = words[index]
                        listener?.onWord(item, sentenceStart + start, sentenceStart + end)
                    }
                }
                if (elapsed >= totalMs) break
                delay(40)
            }
        } finally {
            if (activeAudioTrack === track) activeAudioTrack = null
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private suspend fun speakPhononStreaming(
        model: NeuralTtsModel,
        item: Int,
        sentenceStart: Int,
        sentenceText: String,
        onSynthesisDone: () -> Unit = {},
    ) {
        val clean = sentenceText.trim()
        if (clean.isEmpty() || !clean.any { it.isLetterOrDigit() }) return
        val engine = phononEngine(model)
        val sampleRate = 24000
        val track = createStreamingTrack(sampleRate)
        activeAudioTrack = track
        val rate = ServerConfig.ttsRate.coerceIn(0.5f, 2f)
        val samplesWritten = AtomicLong(0)
        val synthesisDone = AtomicBoolean(false)
        val words = wordRanges(sentenceText)
        val cancelled = AtomicBoolean(false)
        try {
            if (rate != 1f) {
                runCatching {
                    val params = track.playbackParams
                    params.speed = rate
                    params.pitch = 1f
                    track.playbackParams = params
                }
            }
            track.play()
            withContext(Dispatchers.IO) {
                val highlightJob = launch(Dispatchers.Main) {
                    var lastWord = -1
                    val estimatedMs = (words.size * 350.0 / rate).toLong().coerceAtLeast(500L)
                    while (isActive && !cancelled.get()) {
                        val written = samplesWritten.get()
                        val playedMs = (track.playbackHeadPosition.toLong() * 1000L / sampleRate / rate).toLong()
                        val totalMs = if (synthesisDone.get() && written > 0) {
                            (written * 1000L / sampleRate / rate).toLong().coerceAtLeast(1L)
                        } else {
                            maxOf(estimatedMs, playedMs + 1L)
                        }
                        if (words.isNotEmpty() && written > 0) {
                            val index = ((playedMs.toFloat() / totalMs) * words.size)
                                .toInt()
                                .coerceIn(0, words.size - 1)
                            if (index != lastWord) {
                                lastWord = index
                                val (start, end) = words[index]
                                listener?.onWord(item, sentenceStart + start, sentenceStart + end)
                            }
                        }
                        if (synthesisDone.get()) {
                            if (track.playbackHeadPosition.toLong() >= written) break
                        }
                        delay(40)
                    }
                    val written = samplesWritten.get()
                    while (isActive && !cancelled.get() && written > 0 && track.playbackHeadPosition.toLong() < written) {
                        delay(20)
                    }
                }
                try {
                    engine.speak(clean) { pcm ->
                        if (cancelled.get() || !isActive) return@speak false
                        val shortPcm = ShortArray(pcm.size) { i ->
                            (pcm[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                        }
                        var offset = 0
                        while (offset < shortPcm.size) {
                            if (cancelled.get() || !isActive) return@speak false
                            val n = track.write(shortPcm, offset, shortPcm.size - offset)
                            if (n <= 0) return@speak false
                            offset += n
                            samplesWritten.addAndGet(n.toLong())
                        }
                        !cancelled.get() && isActive
                    }
                } catch (e: IllegalStateException) {
                    if (e.message?.contains("nothing to synthesize", ignoreCase = true) != true) throw e
                } finally {
                    synthesisDone.set(true)
                    onSynthesisDone()
                }
                highlightJob.join()
            }
        } catch (e: CancellationException) {
            cancelled.set(true)
            throw e
        } finally {
            if (activeAudioTrack === track) activeAudioTrack = null
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private suspend fun speakNeuTtsStreaming(
        model: NeuralTtsModel,
        item: Int,
        sentenceStart: Int,
        sentenceText: String,
        onSynthesisDone: () -> Unit = {},
    ) {
        val clean = sentenceText.trim()
        if (clean.isEmpty() || !clean.any { it.isLetterOrDigit() }) return
        val engine = neuttsEngine(model)
        val sampleRate = 24000
        val track = createStreamingTrack(sampleRate)
        activeAudioTrack = track
        val rate = ServerConfig.ttsRate.coerceIn(0.5f, 2f)
        val samplesWritten = AtomicLong(0)
        val synthesisDone = AtomicBoolean(false)
        val words = wordRanges(sentenceText)
        val cancelled = AtomicBoolean(false)
        try {
            if (rate != 1f) {
                runCatching {
                    val params = track.playbackParams
                    params.speed = rate
                    params.pitch = 1f
                    track.playbackParams = params
                }
            }
            track.play()
            withContext(Dispatchers.IO) {
                val highlightJob = launch(Dispatchers.Main) {
                    var lastWord = -1
                    val estimatedMs = (words.size * 350.0 / rate).toLong().coerceAtLeast(500L)
                    while (isActive && !cancelled.get()) {
                        val written = samplesWritten.get()
                        val playedMs = (track.playbackHeadPosition.toLong() * 1000L / sampleRate / rate).toLong()
                        val totalMs = if (synthesisDone.get() && written > 0) {
                            (written * 1000L / sampleRate / rate).toLong().coerceAtLeast(1L)
                        } else {
                            maxOf(estimatedMs, playedMs + 1L)
                        }
                        if (words.isNotEmpty() && written > 0) {
                            val index = ((playedMs.toFloat() / totalMs) * words.size)
                                .toInt()
                                .coerceIn(0, words.size - 1)
                            if (index != lastWord) {
                                lastWord = index
                                val (start, end) = words[index]
                                listener?.onWord(item, sentenceStart + start, sentenceStart + end)
                            }
                        }
                        if (synthesisDone.get()) {
                            if (track.playbackHeadPosition.toLong() >= written) break
                        }
                        delay(40)
                    }
                    val written = samplesWritten.get()
                    while (isActive && !cancelled.get() && written > 0 && track.playbackHeadPosition.toLong() < written) {
                        delay(20)
                    }
                }
                try {
                    engine.speak(clean) { pcm ->
                        if (cancelled.get() || !isActive) return@speak false
                        val shortPcm = ShortArray(pcm.size) { i ->
                            (pcm[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                        }
                        var offset = 0
                        while (offset < shortPcm.size) {
                            if (cancelled.get() || !isActive) return@speak false
                            val n = track.write(shortPcm, offset, shortPcm.size - offset)
                            if (n <= 0) return@speak false
                            offset += n
                            samplesWritten.addAndGet(n.toLong())
                        }
                        !cancelled.get() && isActive
                    }
                } catch (e: IllegalStateException) {
                    if (e.message?.contains("nothing to synthesize", ignoreCase = true) != true) throw e
                } finally {
                    synthesisDone.set(true)
                    onSynthesisDone()
                }
                highlightJob.join()
            }
        } catch (e: CancellationException) {
            cancelled.set(true)
            throw e
        } finally {
            if (activeAudioTrack === track) activeAudioTrack = null
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private suspend fun previewNeural(model: NeuralTtsModel, text: String): Boolean {
        val audio = runCatching { synthesize(model, text) }.getOrNull() ?: return false
        val pcm = samplesToPcm(audio.samples)
        if (pcm.isEmpty()) return false
        val track = createTrack(audio) ?: return false
        val rate = if (model == NeuralTtsModel.PHONON_31M || model == NeuralTtsModel.NEUTTS_MINI_1) {
            ServerConfig.ttsRate.coerceIn(0.5f, 2f)
        } else {
            1f
        }
        previewTrack = track
        try {
            track.write(pcm, 0, pcm.size)
            if (rate != 1f) {
                runCatching {
                    val params = track.playbackParams
                    params.speed = rate
                    params.pitch = 1f
                    track.playbackParams = params
                }
            }
            track.play()
            delay((pcm.size * 1000L / audio.sampleRate / rate).toLong().coerceAtLeast(1L))
            return true
        } finally {
            if (previewTrack === track) previewTrack = null
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private fun wordRanges(text: String): List<Pair<Int, Int>> =
        Regex("\\S+").findAll(text).map { it.range.first to it.range.last + 1 }.toList()

    companion object {
        fun splitSentences(text: String): List<Pair<Int, String>> {
            val out = mutableListOf<Pair<Int, String>>()
            val regex = Regex("""\S[^.!?\n]*(?:[.!?]+["')\]]*\s*|\n+|$)""")
            for (match in regex.findAll(text)) {
                val raw = match.value
                val leading = raw.takeWhile { it.isWhitespace() }.length
                val trimmed = raw.trim()
                if (trimmed.isNotEmpty() && trimmed.any { it.isLetterOrDigit() }) {
                    out += (match.range.first + leading) to trimmed
                }
            }
            return out
        }
    }
}
