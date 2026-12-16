package com.kaya.scamshield.scam

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordPieceTokenizerTest {

    @Test
    fun `kotlin WordPieceTokenizer matches Python GreedyWordPieceTokenizer bit-for-bit`() {
        val cl = requireNotNull(javaClass.classLoader)
        val tokenizer = WordPieceTokenizer.fromJsonStream(
            requireNotNull(cl.getResourceAsStream("models/scam_vocab.json"))
        )
        assertEquals(128, tokenizer.maxLen)

        val (ids1, mask1) = tokenizer.encodePair(
            "abhi verify karne ke liye apna otp aur pin bataiye",
            "hello sir main sbi kyc department se bol raha hoon"
        )
        assertEquals(128, ids1.size)
        assertEquals(23L, mask1.sum())
        assertArrayEquals(
            longArrayOf(2, 995, 501, 822, 415, 633, 1889, 411, 612, 659, 2464, 3, 354, 247, 815, 582, 369, 674, 156, 499, 489, 361, 3),
            ids1.sliceArray(0 until 23)
        )
        assertEquals(0L, ids1[23])

        val (ids2, mask2) = tokenizer.encodePair("bank kabhi bhi aapse otp ya pin nahi maangta", "")
        assertEquals(12L, mask2.sum())
        assertArrayEquals(
            longArrayOf(2, 131, 2060, 1153, 1184, 921, 411, 592, 659, 520, 2871, 3),
            ids2.sliceArray(0 until 12)
        )

        val (ids3, mask3) = tokenizer.encodePair(
            "sir play store se anydesk install karke code share kijiye",
            "aapka refund pending hai"
        )
        assertEquals(18L, mask3.sum())
        assertArrayEquals(
            longArrayOf(2, 247, 727, 103, 2176, 156, 2118, 1173, 1041, 1237, 524, 2048, 3, 509, 397, 394, 204, 3),
            ids3.sliceArray(0 until 18)
        )
    }

    @Test
    fun `ScamModelConfig loads calibrated thresholds and 8 archetypes`() {
        val cl = requireNotNull(javaClass.classLoader)
        val cfg = ScamModelConfig.fromJsonStream(
            requireNotNull(cl.getResourceAsStream("models/scam_model_config.json"))
        )
        assertEquals(2, cfg.version)
        assertEquals(128, cfg.maxLen)
        assertEquals(8, cfg.archetypes.size)
        assertTrue(cfg.tauHigh in 0.55f..0.90f)
        assertTrue(cfg.tauCaution < cfg.tauHigh)
    }
}
