package com.nightstand.app.data

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val readyDeferred = CompletableDeferred<TextToSpeech>()
    private var engine: TextToSpeech? = null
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
        val tts = engine ?: return
        if (!readyDeferred.isCompleted || readyDeferred.isCancelled) return
        runCatching {
            tts.speak(
                "The quick brown fox jumps over the lazy dog. This is how narration will sound at this speed.",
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
        runCatching { engine?.stop() }
        setPlaying(false)
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        runCatching { engine?.stop() }
        resumeItem = startItemStored
        resumeSentenceStart = -1
        setPlaying(false)
    }

    fun shutdown() {
        playJob?.cancel()
        playJob = null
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

    private fun launchLoop(itemCount: Int, provider: suspend (Int) -> String) {
        lastProvider = provider
        lastItemCount = itemCount
        playJob?.cancel()
        setPlaying(true)
        playJob = scope.launch {
            try {
                var item = resumeItem
                while (item < itemCount) {
                    val text = runCatching { provider(item) }.getOrDefault("")
                    val sentences = splitSentences(text)
                    for ((sentenceStart, sentenceText) in sentences) {
                        if (item == resumeItem && resumeSentenceStart >= 0 && sentenceStart < resumeSentenceStart) {
                            continue
                        }
                        currentItem = item
                        currentSentenceStart = sentenceStart
                        speakAndAwait(item, sentenceStart, sentenceText)
                    }
                    if (item == resumeItem) resumeSentenceStart = -1
                    item++
                }
                setPlaying(false)
                listener?.onFinished()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setPlaying(false)
                listener?.onError(e.message ?: "narration failed")
            }
        }
    }

    private suspend fun speakAndAwait(item: Int, sentenceStart: Int, sentenceText: String) {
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

    companion object {
        fun splitSentences(text: String): List<Pair<Int, String>> {
            val out = mutableListOf<Pair<Int, String>>()
            val regex = Regex("""\S[^.!?\n]*(?:[.!?]+["')\]]*\s*|\n+|$)""")
            for (match in regex.findAll(text)) {
                val raw = match.value
                val leading = raw.takeWhile { it.isWhitespace() }.length
                val trimmed = raw.trim()
                if (trimmed.isNotEmpty()) {
                    out += (match.range.first + leading) to trimmed
                }
            }
            return out
        }
    }
}
