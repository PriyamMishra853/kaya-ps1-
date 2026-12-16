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
            longArrayOf(2, 851, 511, 840, 428, 645, 1898, 424, 622, 672, 1495, 3, 194, 216, 729, 595, 375, 691, 160, 277, 331, 321, 3),
            ids1.sliceArray(0 until 23)
        )
        assertEquals(0L, ids1[23])

        val (ids2, mask2) = tokenizer.encodePair("bank kabhi bhi aapse otp ya pin nahi maangta", "")
        assertEquals(12L, mask2.sum())
        assertArrayEquals(
            longArrayOf(2, 134, 2068, 1170, 1005, 468, 424, 677, 672, 533, 2893, 3),
            ids2.sliceArray(0 until 12)
        )

        val (ids3, mask3) = tokenizer.encodePair(
            "sir play store se anydesk install karke code share kijiye",
            "aapka refund pending hai"
        )
        assertEquals(18L, mask3.sum())
        assertArrayEquals(
            longArrayOf(2, 216, 748, 103, 2204, 160, 2144, 1188, 1055, 1251, 538, 2071, 3, 520, 409, 406, 149, 3),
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
