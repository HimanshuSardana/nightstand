package com.nightstand.app

import com.nightstand.app.data.TtsManager
import org.junit.Assert.assertEquals
import org.junit.Test

class TtsSentenceTest {
    @Test
    fun splitsWithOffsets() {
        val text = "First sentence here.  Second one! Is it? Yes.\nNew line"
        val parts = TtsManager.splitSentences(text)
        assertEquals(5, parts.size)
        assertEquals("First sentence here.", parts[0].second)
        assertEquals(0, parts[0].first)
        assertEquals("Second one!", parts[1].second)
        assertEquals(text.indexOf("Second"), parts[1].first)
        for ((offset, sentence) in parts) {
            assertEquals(sentence, text.substring(offset, offset + sentence.length))
        }
    }

    @Test
    fun emptyTextYieldsNothing() {
        assertEquals(0, TtsManager.splitSentences("   \n ").size)
    }
}
