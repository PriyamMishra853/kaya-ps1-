package com.kaya.scamshield.asr

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptOverlapDeduperTest {

    @Test
    fun `merges overlapping rolling chunks without repeating boundary words`() {
        val deduper = TranscriptOverlapDeduper()

        val (_, d1) = deduper.appendAndExtractDelta(
            "Hello sir aapka bank",
            HinglishNormalizer.normalize("Hello sir aapka bank")
        )
        val (_, d2) = deduper.appendAndExtractDelta(
            "aapka bank account block hoga",
            HinglishNormalizer.normalize("aapka bank account block hoga")
        )
        val (_, d3) = deduper.appendAndExtractDelta(
            "account block hoga abhi OTP bataiye",
            HinglishNormalizer.normalize("account block hoga abhi OTP bataiye")
        )

        assertEquals("hello sir aapka bank", d1)
        assertEquals("account block hoga", d2)
        assertEquals("abhi otp bataiye", d3)
    }

    @Test
    fun `suppresses exact duplicate chunks and tolerates single-char boundary drift`() {
        val deduper = TranscriptOverlapDeduper()
        deduper.appendAndExtractDelta("aapka account band hoga", "aapka account band hoga")

        val (_, dup) = deduper.appendAndExtractDelta("aapka account band hoga", "aapka account band hoga")
        assertEquals("", dup)

        // Slight ASR spelling drift on boundary word ("acount" vs "account")
        val (_, fuzzy) = deduper.appendAndExtractDelta(
            "acount band hoga otp share karein",
            "acount band hoga otp share karein"
        )
        assertEquals("otp share karein", fuzzy)
    }
}
