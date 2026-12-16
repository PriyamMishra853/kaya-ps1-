package com.kaya.scamshield.scam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Tier1FuzzyMatcherTest {

    private lateinit var matcher: Tier1FuzzyMatcher

    @Before
    fun setUp() {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("rules/scam_ontology_v1.json"))
        val ontology = ScamOntologyLoader.load(stream)
        matcher = Tier1FuzzyMatcher(ontology)
    }

    @Test
    fun `matches fuzzy ASR misspellings like anydsk and digital arest`() {
        val res = matcher.match("play store se anydsk install karke digital arrest verify karein")
        assertTrue("Expected high exploit score for fuzzy anydsk, got ${res.exploitScore}", res.exploitScore >= 0.70f)
        assertTrue("Expected high panic score for digital arrest, got ${res.panicScore}", res.panicScore >= 0.80f)
    }

    @Test
    fun `defensive bank advisory suppresses otp exploit trigger`() {
        val res = matcher.match("dhanyavaad bank kabhi bhi aapse otp ya pin nahi maangta")
        assertEquals(0f, res.exploitScore, 0.001f)
        assertTrue("Expected high benign score, got ${res.benignScore}", res.benignScore >= 0.80f)
    }
}
