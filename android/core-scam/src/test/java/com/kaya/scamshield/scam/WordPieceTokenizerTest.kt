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
            longArrayOf(2, 806, 564, 995, 244, 550, 1679, 392, 547, 689, 1320, 3, 159, 205, 511, 639, 393, 652, 134, 208, 210, 178, 3),
            ids1.sliceArray(0 until 23)
        )
        assertEquals(0L, ids1[23])

        val (ids2, mask2) = tokenizer.encodePair("bank kabhi bhi aapse otp ya pin nahi maangta", "")
        assertEquals(11L, mask2.sum())
        assertArrayEquals(
            longArrayOf(2, 142, 1222, 1129, 3027, 392, 521, 689, 504, 2147, 3),
            ids2.sliceArray(0 until 11)
        )

        val (ids3, mask3) = tokenizer.encodePair(
            "sir play store se anydesk install karke code share kijiye",
            "aapka refund pending hai"
        )
        assertEquals(17L, mask3.sum())
        assertArrayEquals(
            longArrayOf(2, 205, 1648, 1446, 134, 1433, 867, 996, 988, 459, 1739, 3, 428, 518, 470, 120, 3),
            ids3.sliceArray(0 until 17)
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
