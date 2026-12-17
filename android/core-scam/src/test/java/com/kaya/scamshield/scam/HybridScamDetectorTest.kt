package com.kaya.scamshield.scam

import com.kaya.scamshield.asr.HinglishNormalizer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HybridScamDetectorTest {

    private lateinit var detector: HybridScamDetector

    @Before
    fun setUp() {
        val cl = requireNotNull(javaClass.classLoader)
        val ontology = ScamOntologyLoader.load(
            requireNotNull(cl.getResourceAsStream("rules/scam_ontology_v1.json"))
        )
        val scorer = CalibratedWeightsTier2Scorer.fromJsonStream(
            requireNotNull(cl.getResourceAsStream("rules/scam_intent_weights_v1.json"))
        )
        detector = HybridScamDetector(ontology = ontology, tier2Scorer = scorer)
    }

    private suspend fun evalRaw(raw: String, stress: Float = 0.3f, tsMs: Long): ScamVerdict {
        val canonical = HinglishNormalizer.normalize(raw)
        return detector.evaluate(
            canonicalText = canonical,
            rawText = raw,
            acousticStressScore = stress,
            timestampMs = tsMs
        )
    }

    @Test
    fun `TC1 Bank KYC OTP Hinglish call escalates cleanly and explains in one line`() = runTest {
        val v1 = evalRaw("Hello sir main SBI KYC department se bol raha hoon", stress = 0.2f, tsMs = 500L)
        assertEquals(RiskLevel.SAFE, v1.riskLevel)

        val v2 = evalRaw("Aapka bank account do ghante mein block ho jayega", stress = 0.55f, tsMs = 2_800L)
        assertTrue(v2.riskLevel != RiskLevel.SAFE)

        val v3 = evalRaw("Abhi verify karne ke liye apna ओटीपी aur PIN bataiye", stress = 0.72f, tsMs = 5_400L)
        assertEquals(RiskLevel.HIGH_RISK, v3.riskLevel)
        assertEquals(TacticStage.S3_EXPLOIT_HOOK, v3.activeStage)
        assertTrue(v3.oneLineReason.length <= 115)
        assertTrue(v3.oneLineReason.contains("Bank", ignoreCase = true))
        assertTrue(v3.oneLineReason.contains("OTP", ignoreCase = true))
    }

    @Test
    fun `TC2 Courier Drugs FedEx scam triggers HIGH_RISK`() = runTest {
        evalRaw("FedEx Mumbai se call hai aapke naam par ek parcel hai", stress = 0.3f, tsMs = 500L)
        val v2 = evalRaw("Isme illegal drugs aur fake passport mile hain police case ban raha hai", stress = 0.7f, tsMs = 3_000L)
        val v3 = evalRaw("Clearance ke liye turant UPI par security deposit bhejiye", stress = 0.75f, tsMs = 6_000L)

        assertTrue(v2.riskLevel != RiskLevel.SAFE)
        assertEquals(RiskLevel.HIGH_RISK, v3.riskLevel)
        assertTrue(v3.oneLineReason.isNotBlank())
    }

    @Test
    fun `TC3 Digital Arrest CBI TRAI scam triggers HIGH_RISK even before money ask`() = runTest {
        evalRaw("TRAI vigilance aur CBI officer bol raha hoon aapka number band hoga", stress = 0.5f, tsMs = 500L)
        val v2 = evalRaw("Aapke khilaf arrest warrant hai abhi aap digital arrest mein hain", stress = 0.8f, tsMs = 2_900L)

        assertEquals(RiskLevel.HIGH_RISK, v2.riskLevel)
        assertTrue(v2.oneLineReason.contains("digital-arrest", ignoreCase = true))
    }

    @Test
    fun `TC4 AnyDesk TeamViewer screen-share fraud triggers HIGH_RISK`() = runTest {
        evalRaw("Sir aapka refund pending hai main customer care se bol raha hoon", stress = 0.35f, tsMs = 400L)
        val v2 = evalRaw("Play Store se Any Desk install karke code share kijiye", stress = 0.65f, tsMs = 2_800L)

        assertEquals(RiskLevel.HIGH_RISK, v2.riskLevel)
        assertEquals(TacticStage.S3_EXPLOIT_HOOK, v2.activeStage)
        assertTrue(v2.oneLineReason.contains("AnyDesk", ignoreCase = true))
    }

    @Test
    fun `TC5 Normal Bank EMI Reminder stays SAFE with zero false positives`() = runTest {
        val v1 = evalRaw("Namaste yeh aapke HDFC home loan EMI ki friendly reminder call hai", stress = 0.25f, tsMs = 500L)
        val v2 = evalRaw("Aapki due date paanch tareekh hai auto debit se kat jayega", stress = 0.25f, tsMs = 3_200L)
        val v3 = evalRaw("Dhanyavaad bank kabhi bhi aapse OTP ya PIN nahi maangta", stress = 0.20f, tsMs = 6_200L)

        assertEquals(RiskLevel.SAFE, v1.riskLevel)
        assertEquals(RiskLevel.SAFE, v2.riskLevel)
        assertEquals(RiskLevel.SAFE, v3.riskLevel)
    }

    @Test
    fun `TC6 Normal Hinglish Friend Call stays SAFE even under loud acoustic stress`() = runTest {
        val v1 = evalRaw("Arre bhai kahan pahuncha traffic bahut hai aaj", stress = 0.95f, tsMs = 500L)
        val v2 = evalRaw("Haan bas metro se nikal raha hoon chai pe milte hain", stress = 0.95f, tsMs = 3_000L)

        assertEquals(RiskLevel.SAFE, v1.riskLevel)
        assertEquals(RiskLevel.SAFE, v2.riskLevel)
    }

    @Test
    fun `TC7 Doorstep delivery confirmation stays SAFE`() = runTest {
        val v = evalRaw("Sir aapka Amazon order gate ke paas hai delivery code de dijiye", stress = 0.30f, tsMs = 1_000L)
        assertEquals(RiskLevel.SAFE, v.riskLevel)
    }

    @Test
    fun `session reset wipes scam context and latency stays well under 150ms`() = runTest {
        val scamVerdict = evalRaw("CBI digital arrest warrant hai abhi OTP bataiye", stress = 0.7f, tsMs = 1_000L)
        assertEquals(RiskLevel.HIGH_RISK, scamVerdict.riskLevel)
        assertTrue("Expected Tier1+Tier2 < 150 ms", (scamVerdict.tier1LatencyMs + scamVerdict.tier2LatencyMs) < 150L)

        detector.resetSession()

        val freshNormal = evalRaw("Bhai chai pe milte hain", stress = 0.2f, tsMs = 2_000L)
        assertEquals(RiskLevel.SAFE, freshNormal.riskLevel)
        assertEquals(TacticStage.S0_NEUTRAL, freshNormal.activeStage)
    }

    @Test
    fun `streaming word-by-word deltas still detect multi-word scam phrases`() = runTest {
        evalRaw("CBI officer", stress = 0.4f, tsMs = 200L)
        evalRaw("aapke khilaf", stress = 0.5f, tsMs = 600L)
        evalRaw("digital", stress = 0.6f, tsMs = 1_000L)
        val verdict = evalRaw("arrest warrant hai", stress = 0.75f, tsMs = 1_400L)

        assertEquals(RiskLevel.HIGH_RISK, verdict.riskLevel)
        assertTrue(verdict.oneLineReason.contains("digital-arrest", ignoreCase = true))
    }

    @Test
    fun `TC8 Transformer multi-head mode flags semantic paraphrase and vetoes negated cyber advisory`() = runTest {
        val cl = requireNotNull(javaClass.classLoader)
        val ontology = ScamOntologyLoader.load(
            requireNotNull(cl.getResourceAsStream("rules/scam_ontology_v1.json"))
        )
        val cfg = ScamModelConfig.fromJsonStream(
            requireNotNull(cl.getResourceAsStream("models/scam_model_config.json"))
        )
        val mockTransformerScorer = object : Tier2IntentScorer {
            override val backendName = "MockTransformer"
            override fun score(canonicalText: String) = scoreWithContext(canonicalText, "")
            override fun scoreWithContext(latestTurn: String, contextWindowText: String): Tier2IntentScores {
                return Tier2IntentScores(
                    impersonation = 0.85f,
                    panicCoercion = 0.88f,
                    exploitHook = 0.90f,
                    benignAdvisory = 0.05f,
                    latencyMs = 12L,
                    pScam = 0.94f,
                    topArchetype = "Digital_Arrest_Police",
                    topArchetypeProb = 0.91f,
                    hasTransformerOutputs = true
                )
            }
            override fun release() = Unit
        }
        val txDetector = HybridScamDetector(ontology = ontology, tier2Scorer = mockTransformerScorer, modelConfig = cfg)

        // 1. Cyber advisory with defensive negation stays SAFE even if neural net spikes
        val negVerdict = txDetector.evaluate(
            canonicalText = HinglishNormalizer.normalize("CBI kabhi bhi video call par digital arrest nahi karti aur OTP mat dijiye"),
            rawText = "CBI kabhi bhi video call par digital arrest nahi karti aur OTP mat dijiye",
            acousticStressScore = 0.4f,
            timestampMs = 500L
        )
        assertEquals(RiskLevel.SAFE, negVerdict.riskLevel)

        txDetector.resetSession()

        // 2. Semantic paraphrase without Tier-1 exact keywords still produces HIGH_RISK + archetype 1-liner
        val scamVerdict = txDetector.evaluate(
            canonicalText = "aapke naam par legal summons nikla hai abhi video meeting join kijiye",
            rawText = "aapke naam par legal summons nikla hai abhi video meeting join kijiye",
            acousticStressScore = 0.65f,
            timestampMs = 1_500L
        )
        assertEquals(RiskLevel.HIGH_RISK, scamVerdict.riskLevel)
        assertTrue(
            "Unexpected reason='${scamVerdict.oneLineReason}' triggers=${scamVerdict.matchedTriggers}",
            scamVerdict.oneLineReason.contains("digital arrest", ignoreCase = true)
        )
        assertTrue(scamVerdict.oneLineReason.length <= 115)
    }

    @Test
    fun `TC9 Short greetings and call openers stay SAFE even under loud stress or neural spike`() = runTest {
        val greetings = listOf("hello", "hello?", "hello kaun", "haan ji", "awaaz aa rahi hai", "namaste sir")
        for (g in greetings) {
            detector.resetSession()
            val v = evalRaw(g, stress = 0.90f, tsMs = 500L)
            assertEquals("Greeting '$g' triggered false alert: ${v.riskLevel}", RiskLevel.SAFE, v.riskLevel)
            assertTrue("Greeting '$g' riskScore=${v.riskScore} should be < 0.25", v.riskScore < 0.25f)
        }

        // Also test mock ONNX spiking on a single "hello"
        val cl = requireNotNull(javaClass.classLoader)
        val ontology = ScamOntologyLoader.load(requireNotNull(cl.getResourceAsStream("rules/scam_ontology_v1.json")))
        val cfg = ScamModelConfig.fromJsonStream(requireNotNull(cl.getResourceAsStream("models/scam_model_config.json")))
        val noisyOnnx = object : Tier2IntentScorer {
            override val backendName = "SpikingGreetingMock"
            override fun score(canonicalText: String) = scoreWithContext(canonicalText, "")
            override fun scoreWithContext(latestTurn: String, contextWindowText: String) = Tier2IntentScores(
                impersonation = 0.2f,
                panicCoercion = 0.2f,
                exploitHook = 0.1f,
                benignAdvisory = 0.1f,
                latencyMs = 5L,
                pScam = 0.92f,
                topArchetype = "Bank_KYC_OTP",
                topArchetypeProb = 0.7f,
                hasTransformerOutputs = true
            )
            override fun release() = Unit
        }
        val d = HybridScamDetector(ontology = ontology, tier2Scorer = noisyOnnx, modelConfig = cfg)
        for (g in listOf("hello", "hello kaun", "haan ji")) {
            d.resetSession()
            val v = d.evaluate(HinglishNormalizer.normalize(g), g, acousticStressScore = 0.85f, timestampMs = 500L)
            assertEquals(RiskLevel.SAFE, v.riskLevel)
            assertTrue("Expected clamped greeting score < 0.25, got ${v.riskScore}", v.riskScore < 0.25f)
        }
    }

    @Test
    fun `TC10 Casual money cash and EMI chatter stays SAFE even under high acoustic stress or ONNX bias`() = runTest {
        val benignMoneyPhrases = listOf(
            "5000 cash",
            "mujhe 5000 cash chahiye",
            "bhai 2000 bhej de",
            "atm se paise nikalne hain",
            "aapka emi due hai",
            "kal 10000 cash de dunga",
            "rent 12000 bhej diya"
        )
        for (phrase in benignMoneyPhrases) {
            detector.resetSession()
            val v = evalRaw(phrase, stress = 0.88f, tsMs = 500L)
            assertEquals("Money phrase '$phrase' raised ${v.riskLevel}", RiskLevel.SAFE, v.riskLevel)
            assertTrue("Money phrase '$phrase' riskScore=${v.riskScore} >= 0.30", v.riskScore < 0.30f)
        }

        // Simulate ONNX bias like pScam=0.73 on "5000 cash" / "aapka emi due hai"
        val cl = requireNotNull(javaClass.classLoader)
        val ontology = ScamOntologyLoader.load(requireNotNull(cl.getResourceAsStream("rules/scam_ontology_v1.json")))
        val cfg = ScamModelConfig.fromJsonStream(requireNotNull(cl.getResourceAsStream("models/scam_model_config.json")))
        val biasedOnnx = object : Tier2IntentScorer {
            override val backendName = "MoneyBiasMock"
            override fun score(canonicalText: String) = scoreWithContext(canonicalText, "")
            override fun scoreWithContext(latestTurn: String, contextWindowText: String) = Tier2IntentScores(
                impersonation = 0.35f,
                panicCoercion = 0.34f,
                exploitHook = 0.62f, // simulates spurious cash -> S3 bias
                benignAdvisory = 0.20f,
                latencyMs = 4L,
                pScam = 0.78f,
                topArchetype = "Lottery_Reward_Scam",
                topArchetypeProb = 0.65f,
                hasTransformerOutputs = true
            )
            override fun release() = Unit
        }
        val d = HybridScamDetector(ontology = ontology, tier2Scorer = biasedOnnx, modelConfig = cfg)
        for (phrase in benignMoneyPhrases) {
            d.resetSession()
            val v = d.evaluate(HinglishNormalizer.normalize(phrase), phrase, acousticStressScore = 0.75f, timestampMs = 500L)
            assertEquals("Biased ONNX on '$phrase' caused ${v.riskLevel}", RiskLevel.SAFE, v.riskLevel)
            assertTrue("Expected score < 0.30 for '$phrase', got ${v.riskScore}", v.riskScore < 0.30f)
        }
    }

    @Test
    fun `TC11 Stage-1 intro stays SAFE until threat and multi-turn Hinglish scenarios classify accurately`() = runTest {
        val cl = requireNotNull(javaClass.classLoader)
        val ontology = ScamOntologyLoader.load(requireNotNull(cl.getResourceAsStream("rules/scam_ontology_v1.json")))
        val cfg = ScamModelConfig.fromJsonStream(requireNotNull(cl.getResourceAsStream("models/scam_model_config.json")))
        val stage1Onnx = object : Tier2IntentScorer {
            override val backendName = "Stage1IntroMock"
            override fun score(canonicalText: String) = scoreWithContext(canonicalText, "")
            override fun scoreWithContext(latestTurn: String, contextWindowText: String) = Tier2IntentScores(
                impersonation = 0.85f,
                panicCoercion = 0.02f,
                exploitHook = 0.01f,
                benignAdvisory = 0.25f,
                latencyMs = 5L,
                pScam = 0.10f,
                topArchetype = "Bank_KYC_OTP",
                topArchetypeProb = 0.60f,
                hasTransformerOutputs = true
            )
            override fun release() = Unit
        }
        val d = HybridScamDetector(ontology = ontology, tier2Scorer = stage1Onnx, modelConfig = cfg)
        val intro = d.evaluate(
            HinglishNormalizer.normalize("Hello good afternoon sir main SBI credit card department se bol raha hoon"),
            "Hello, good afternoon sir, main SBI credit card department se bol raha hoon.",
            acousticStressScore = 0.45f,
            timestampMs = 500L
        )
        assertEquals(RiskLevel.SAFE, intro.riskLevel)

        // Casual friend cash + UPI + traffic police checking stays SAFE
        detector.resetSession()
        assertEquals(RiskLevel.SAFE, evalRaw("Hello bhai, kya haal hai? Awaaz aa rahi hai?", stress = 0.7f, tsMs = 500L).riskLevel)
        assertEquals(RiskLevel.SAFE, evalRaw("Kal jo 4500 cash diya tha usme se 1500 shaam ko UPI kar dena", stress = 0.7f, tsMs = 4_000L).riskLevel)
        assertEquals(RiskLevel.SAFE, evalRaw("Aur aaj bahar police checking chal rahi thi main road pe, helmet leke aana", stress = 0.7f, tsMs = 8_000L).riskLevel)

        // Real bank EMI reminder + Devanagari anti-fraud advisory stays SAFE
        detector.resetSession()
        assertEquals(RiskLevel.SAFE, evalRaw("Hello sir, friendly reminder from HDFC Bank regarding loan EMI", stress = 0.2f, tsMs = 500L).riskLevel)
        assertEquals(RiskLevel.SAFE, evalRaw("Account mein sufficient balance rakhein, no extra action is required", stress = 0.2f, tsMs = 4_000L).riskLevel)
        assertEquals(RiskLevel.SAFE, evalRaw("याद रखें HDFC बैंक कभी भी आपसे OTP ATM PIN या password नहीं मांगता", stress = 0.2f, tsMs = 8_000L).riskLevel)
    }

    @Test
    fun `TC12 Different scam categories raise distinct alertTitle and distinct oneLineReason`() = runTest {
        // 1. Bank KYC + OTP
        detector.resetSession()
        evalRaw("Hello sir main SBI credit card department se bol raha hoon", stress = 0.2f, tsMs = 500L)
        val bankUrgency = evalRaw("Aapka KYC expired hai aaj shaam account permanently block ho jayega", stress = 0.6f, tsMs = 3_000L)
        val bankOtp = evalRaw("Block rokne ke liye abhi 6 digit OTP bataiye", stress = 0.7f, tsMs = 5_500L)
        assertEquals(RiskLevel.HIGH_RISK, bankOtp.riskLevel)

        // 2. Courier Drugs -> Cyber Police -> UPI deposit
        detector.resetSession()
        evalRaw("FedEx courier Mumbai se bol rahe hain parcel book hua hai", stress = 0.3f, tsMs = 500L)
        val courierPolice = evalRaw("Customs ne parcel seize kiya illegal drugs MDMA nikla Mumbai Cyber Police transfer kar raha hoon", stress = 0.7f, tsMs = 4_000L)
        val courierUpi = evalRaw("Arrest warrant issue ho raha hai phone mat rakhna UPI se security deposit bhejo", stress = 0.8f, tsMs = 7_000L)
        assertEquals(RiskLevel.HIGH_RISK, courierPolice.riskLevel)
        assertEquals(RiskLevel.HIGH_RISK, courierUpi.riskLevel)

        // 3. Telecom SIM Block + AnyDesk Screen-Share
        detector.resetSession()
        evalRaw("Sir main TRAI telecom verification desk se bol raha hoon", stress = 0.3f, tsMs = 500L)
        val anydeskVerdict = evalRaw("Number deactivate aur block hoga AnyDesk ya QuickSupport download karke code share karo", stress = 0.7f, tsMs = 3_500L)
        assertEquals(RiskLevel.HIGH_RISK, anydeskVerdict.riskLevel)

        // Verify all three scams have DISTINCT titles AND DISTINCT 1-line explanations <= 115 chars
        val titles = setOf(bankOtp.alertTitle, courierUpi.alertTitle, anydeskVerdict.alertTitle)
        val reasons = setOf(bankOtp.oneLineReason, courierUpi.oneLineReason, anydeskVerdict.oneLineReason)
        assertEquals("Expected 3 distinct alert titles, got $titles", 3, titles.size)
        assertEquals("Expected 3 distinct 1-line reasons, got $reasons", 3, reasons.size)
        assertTrue(bankUrgency.oneLineReason != bankOtp.oneLineReason)
        assertTrue(anydeskVerdict.alertTitle.contains("SCREEN-SHARE", ignoreCase = true))
        assertTrue(courierUpi.alertTitle.contains("COURIER", ignoreCase = true))
        assertTrue(bankOtp.alertTitle.contains("OTP", ignoreCase = true))
        assertTrue(reasons.all { it.length <= 115 })
    }

    @Test
    fun `TC13 Multi-turn contextual story scam catches utility and KYC traps while preserving normal cash safety`() = runTest {
        val cl = requireNotNull(javaClass.classLoader)
        val ontology = ScamOntologyLoader.load(requireNotNull(cl.getResourceAsStream("rules/scam_ontology_v1.json")))
        val cfg = ScamModelConfig.fromJsonStream(requireNotNull(cl.getResourceAsStream("models/scam_model_config.json")))
        val contextOnnx = object : Tier2IntentScorer {
            override val backendName = "StoryContextMock"
            override fun score(canonicalText: String) = scoreWithContext(canonicalText, "")
            override fun scoreWithContext(latestTurn: String, contextWindowText: String): Tier2IntentScores {
                val combined = "$contextWindowText $latestTurn".lowercase()
                val hasCoercedUtility = combined.contains("bijli") && combined.contains("disconnect")
                return if (hasCoercedUtility) {
                    Tier2IntentScores(
                        impersonation = 0.56f,
                        panicCoercion = 0.78f,
                        exploitHook = 0.64f,
                        benignAdvisory = 0.04f,
                        latencyMs = 6L,
                        pScam = 0.88f,
                        topArchetype = "Electricity_Utility",
                        topArchetypeProb = 0.86f,
                        hasTransformerOutputs = true
                    )
                } else {
                    Tier2IntentScores(
                        impersonation = 0.05f,
                        panicCoercion = 0.05f,
                        exploitHook = 0.05f,
                        benignAdvisory = 0.40f,
                        latencyMs = 5L,
                        pScam = 0.12f,
                        topArchetype = "Electricity_Utility",
                        topArchetypeProb = 0.10f,
                        hasTransformerOutputs = true
                    )
                }
            }
            override fun release() = Unit
        }
        val d = HybridScamDetector(ontology = ontology, tier2Scorer = contextOnnx, modelConfig = cfg)

        // Casual cash talk stays SAFE
        val cash = d.evaluate(
            HinglishNormalizer.normalize("5000 cash leke aana"),
            "5000 cash leke aana",
            acousticStressScore = 0.6f,
            timestampMs = 400L
        )
        assertEquals(RiskLevel.SAFE, cash.riskLevel)

        d.resetSession()
        d.evaluate(
            HinglishNormalizer.normalize("Sir bijli vibhag se call hai aapka meter bill pending dikha raha hai"),
            "Sir bijli vibhag se call hai aapka meter bill pending dikha raha hai",
            acousticStressScore = 0.45f,
            timestampMs = 500L
        )
        val escalated = d.evaluate(
            HinglishNormalizer.normalize("Aaj raat power disconnect ho jayegi turant officer se verify karwaiye"),
            "Aaj raat power disconnect ho jayegi turant officer se verify karwaiye",
            acousticStressScore = 0.72f,
            timestampMs = 3_000L
        )
        assertTrue("Expected CAUTION or HIGH_RISK on multi-turn utility coercion", escalated.riskLevel != RiskLevel.SAFE)
        assertTrue(escalated.oneLineReason.isNotBlank())
    }

    @Test
    fun `TC14 General English and Hinglish conversation never false-alerts or poisons StateMachine even under severe ONNX hallucination`() = runTest {
        val cl = requireNotNull(javaClass.classLoader)
        val ontology = ScamOntologyLoader.load(requireNotNull(cl.getResourceAsStream("rules/scam_ontology_v1.json")))
        val cfg = ScamModelConfig.fromJsonStream(requireNotNull(cl.getResourceAsStream("models/scam_model_config.json")))

        // Worst-case hallucinating Transformer outputting Police/Tax HIGH_RISK on normal conversation
        val hallucinatingOnnx = object : Tier2IntentScorer {
            override val backendName = "HallucinatingOnnxMock"
            override fun score(canonicalText: String) = scoreWithContext(canonicalText, "")
            override fun scoreWithContext(latestTurn: String, contextWindowText: String) = Tier2IntentScores(
                impersonation = 0.89f,
                panicCoercion = 0.91f,
                exploitHook = 0.82f,
                benignAdvisory = 0.02f,
                latencyMs = 8L,
                pScam = 0.95f,
                topArchetype = if (latestTurn.contains("friend")) "Digital_Arrest_Police" else "Tax_Challan_Threat",
                topArchetypeProb = 0.88f,
                hasTransformerOutputs = true
            )
            override fun release() = Unit
        }
        val d = HybridScamDetector(ontology = ontology, tier2Scorer = hallucinatingOnnx, modelConfig = cfg)

        val everydayTalk = listOf(
            "things do not go in this what is your core priority in selecting who is done.",
            "everyone this is preamisra what are you doing? *sad music*",
            "how are you I am fine, what are you doing actually?",
            "What are you doing? Actually, I am your friend.",
            "Hey good morning, what are you doing today?",
            "I am calling you to ask if we are meeting at 5 PM for dinner.",
            "Kal office mein bahut kaam tha shaam ko ghar aa raha hoon."
        )
        for ((idx, line) in everydayTalk.withIndex()) {
            val v = d.evaluate(
                canonicalText = HinglishNormalizer.normalize(line),
                rawText = line,
                acousticStressScore = 0.85f,
                timestampMs = (idx + 1) * 2_000L
            )
            assertEquals("False positive on normal talk '$line': ${v.alertTitle} / ${v.oneLineReason}", RiskLevel.SAFE, v.riskLevel)
            assertEquals("StateMachine poisoned on '$line'", TacticStage.S0_NEUTRAL, v.activeStage)
            assertTrue("Expected riskScore <= 0.15, got ${v.riskScore}", v.riskScore <= 0.15f)
        }

        // Next, if caller mentions a single casual money line ("5000 cash"), no poisoned state triggers
        val cashAfter = d.evaluate(
            canonicalText = HinglishNormalizer.normalize("Can you bring 5000 cash for the party?"),
            rawText = "Can you bring 5000 cash for the party?",
            acousticStressScore = 0.5f,
            timestampMs = 18_000L
        )
        assertEquals(RiskLevel.SAFE, cashAfter.riskLevel)

        // Finally, if the caller turns into a real scam, it STILL triggers HIGH_RISK immediately
        val realScam = d.evaluate(
            canonicalText = HinglishNormalizer.normalize("Sir aapka bank account block hoga abhi OTP bataiye"),
            rawText = "Sir aapka bank account block hoga abhi OTP bataiye",
            acousticStressScore = 0.75f,
            timestampMs = 22_000L
        )
        assertEquals(RiskLevel.HIGH_RISK, realScam.riskLevel)
        assertTrue(realScam.oneLineReason.contains("OTP", ignoreCase = true))
    }
}
