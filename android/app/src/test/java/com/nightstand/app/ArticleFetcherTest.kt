package com.nightstand.app

import com.nightstand.app.data.ArticleBlock
import com.nightstand.app.data.ArticleFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleFetcherTest {
    @Test
    fun plainTextIsNotDuplicated() {
        val blocks = ArticleFetcher.fallbackBlocks("I've been working on nightstand lately.")
        val runs = (blocks.single() as ArticleBlock.Paragraph).runs
        assertEquals("I've been working on nightstand lately.", runs.joinToString("") { it.text })
    }

    @Test
    fun inlineMathStillSplitsWithoutDuplicatingText() {
        val blocks = ArticleFetcher.fallbackBlocks("Energy \$E=mc^2\$ conservation.")
        val runs = (blocks.single() as ArticleBlock.Paragraph).runs
        assertEquals(3, runs.size)
        assertEquals("Energy ", runs[0].text)
        assertEquals("E=mc^2", runs[1].text)
        assertTrue(runs[1].math)
        assertEquals(" conservation.", runs[2].text)
    }
}
