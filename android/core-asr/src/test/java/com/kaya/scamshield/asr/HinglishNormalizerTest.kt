package com.kaya.scamshield.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HinglishNormalizerTest {

    @Test
    fun `transliterates mixed Devanagari and English into canonical Hinglish`() {
        val raw = "आपका bank account दो घंटे में band हो जाएगा, अपना ओटीपी बताइए"
        val normalized = HinglishNormalizer.normalize(raw)

        assertTrue("Expected 'bank account' in '$normalized'", normalized.contains("bank account"))
        assertTrue("Expected 'band' in '$normalized'", normalized.contains("band"))
        assertTrue("Expected 'otp' in '$normalized'", normalized.contains("otp"))
        assertTrue("Expected 'bataiye' in '$normalized'", normalized.contains("bataiye"))
    }

    @Test
    fun `canonicalizes Whisper phonetic drift and spaced acronyms`() {
        val raw = "Sir k.y.c pending hai, oh tee pee aur u.p.i p i n share kijiye via any desk"
        val normalized = HinglishNormalizer.normalize(raw)

        assertTrue(normalized.contains("kyc"))
        assertTrue(normalized.contains("otp"))
        assertTrue(normalized.contains("upi"))
        assertTrue(normalized.contains("pin"))
        assertTrue(normalized.contains("anydesk"))
    }

    @Test
    fun `canonicalizes authority acronyms and strips Whisper artifacts`() {
        val raw = "[BLANK_AUDIO] (music) see bee eye aur tea are ay eye notice hai डिजिटल अरेस्ट"
        val normalized = HinglishNormalizer.normalize(raw)

        assertEquals("cbi aur trai notice hai digital arrest", normalized)
    }

    @Test
    fun `converts Devanagari digits and a_c shorthand`() {
        val raw = "२४ ghante mein a/c block hoga"
        val normalized = HinglishNormalizer.normalize(raw)

        assertEquals("24 ghante mein account block hoga", normalized)
    }

    @Test
    fun `canonicalizes omp to otp only when surrounded by banking or sharing cues`() {
        val scamAsr = HinglishNormalizer.normalize("Sir apna omp share bataiye account verify karna hai")
        assertTrue("Expected contextual 'omp' -> 'otp' in '$scamAsr'", scamAsr.contains("otp"))

        val unrelated = HinglishNormalizer.normalize("Company ka omp event cancel ho gaya")
        assertTrue("Unrelated 'omp' should not become 'otp' in '$unrelated'", !unrelated.contains("otp"))
    }

    @Test
    fun `normalizes Devanagari banking acronyms advisories and contextual try-trai drift`() {
        val devAdvisory = HinglishNormalizer.normalize("याद रखें एचडीएफसी बैंक कभी भी आपसे ओटीपी एटीएम पिन या पासवर्ड नहीं मांगता")
        assertTrue(devAdvisory.contains("hdfc"))
        assertTrue(devAdvisory.contains("bank"))
        assertTrue(devAdvisory.contains("kabhi bhi"))
        assertTrue(devAdvisory.contains("otp"))
        assertTrue(devAdvisory.contains("atm"))
        assertTrue(devAdvisory.contains("password"))
        assertTrue(devAdvisory.contains("nahi maangta"))

        val telecomDrift = HinglishNormalizer.normalize("Sir main try telecom verification desk se bol raha hoon, 15,000 bhejo")
        assertTrue("Expected 'trai telecom' in '$telecomDrift'", telecomDrift.contains("trai telecom"))
        assertTrue("Expected '15000' in '$telecomDrift'", telecomDrift.contains("15000"))

        val literalTry = HinglishNormalizer.normalize("Please try again later")
        assertTrue("Literal 'try' must remain unchanged in '$literalTry'", literalTry.contains("try again"))
    }

    @Test
    fun `strips Whisper silence hallucination fillers cleanly`() {
        listOf("Thank you.", "Thanks for watching", "[BLANK_AUDIO] you", "*sad music*", "(applause)", "...", "okay.").forEach { artifact ->
            assertEquals("Artifact '$artifact' should strip cleanly", "", HinglishNormalizer.stripAsrArtifacts(artifact))
        }
    }

    @Test
    fun `canonicalizes Hindi script scam phrases emitted when speech model set to Hindi or Auto`() {
        val raw = "पुलिस सीबीआई डिजिटल अरेस्ट आपका अकाउंट सस्पेंड होगा एनीडेस्क डाउनलोड करके ओटीपी शेयर कीजिए"
        val normalized = HinglishNormalizer.normalize(raw)

        assertTrue(normalized.contains("police"))
        assertTrue(normalized.contains("cbi"))
        assertTrue(normalized.contains("digital arrest"))
        assertTrue(normalized.contains("account"))
        assertTrue(normalized.contains("suspend"))
        assertTrue(normalized.contains("anydesk"))
        assertTrue(normalized.contains("otp"))
        assertTrue(normalized.contains("share"))
    }
}
