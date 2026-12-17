package com.kaya.scamshield.asr

/**
 * Normalizes mixed Devanagari + Romanized Hinglish ASR output into a canonical
 * lowercase Roman token stream while handling Whisper phonetic/acronym drift.
 */
object HinglishNormalizer {

    private val DEVANAGARI_DIGITS = mapOf(
        '०' to '0', '१' to '1', '२' to '2', '३' to '3', '४' to '4',
        '५' to '5', '६' to '6', '७' to '7', '८' to '8', '९' to '9'
    )

    private val VOWELS = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee",
        'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri",
        'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au",
        'ऑ' to "o", 'ऍ' to "e"
    )

    private val MATRAS = mapOf(
        'ा' to "aa", 'ि' to "i", 'ी' to "ee",
        'ु' to "u", 'ू' to "oo", 'ृ' to "ri",
        'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au",
        'ॉ' to "o", 'ॅ' to "e"
    )

    private val CONSONANTS = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ng",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "ny",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v",
        'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h", 'ळ' to "l"
    )

    private val NUKTA_MAP = mapOf(
        'क' to "q", 'ख' to "kh", 'ग' to "gh", 'ज' to "z",
        'ड' to "r", 'ढ' to "rh", 'फ' to "f", 'य' to "y"
    )

    private val SPECIAL_MARKS = mapOf(
        'ं' to "n", 'ँ' to "n", 'ः' to "h", 'ॐ' to "om"
    )

    private const val VIRAMA = '्'
    private const val NUKTA = '़'

    private val ARTIFACT_REGEX = Regex("""\[[^\]]*\]|\([^)]*\)|\*[^*]*\*|♪[^♪]*♪""")
    private val NUMBER_COMMA_REGEX = Regex("""(\d),(\d)""")
    private val PUNCT_CLEAN_REGEX = Regex("""[^\p{L}\p{N}\s/+]""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    // Canonicalize ASR phonetic drift & spaced acronyms common in Indian Hinglish speech
    private val PHONETIC_REWRITES: List<Pair<Regex, String>> = listOf(
        Regex("""\bo[\s.\-]*t[\s.\-]*p\b""") to "otp",
        Regex("""\b(?:oh\s+tee\s+pee|otpee|oteepee|o\s+tipi|oteepi|autipi|otipi|o\s+d\s+p|o\s+t\s+b|odp|otb)\b""") to "otp",
        Regex("""\bu[\s.\-]*p[\s.\-]*i\b""") to "upi",
        Regex("""\b(?:you\s+pee\s+eye|yoopeeai|yupiai|yupeeai|yoopeeaaee|yoo\s+pee\s+aaee)\b""") to "upi",
        Regex("""\bp[\s.\-]*i[\s.\-]*n\b""") to "pin",
        Regex("""\b(?:pee\s+eye\s+en)\b""") to "pin",
        Regex("""\bk[\s.\-]*y[\s.\-]*c\b""") to "kyc",
        Regex("""\b(?:kay\s+why\s+see|kevaishi|kevaisi|kewaishi|kewaisi|kevaaeesee|ke\s+vaaee\s+see)\b""") to "kyc",
        Regex("""\bc[\s.\-]*v[\s.\-]*v\b""") to "cvv",
        Regex("""\bc[\s.\-]*b[\s.\-]*i\b""") to "cbi",
        Regex("""\b(?:see\s+bee\s+eye|seebeeai|sibiayi|seebiayi|seebeeaaee|see\s+bee\s+aaee)\b""") to "cbi",
        Regex("""\bt[\s.\-]*r[\s.\-]*a[\s.\-]*i\b""") to "trai",
        Regex("""\b(?:tea\s+are\s+ay\s+eye|tiraai|traai|teeaaraaee)\b""") to "trai",
        Regex("""\btry\b(?=\s+(?:telecom|verification|vigilance|sim|number|department|desk|authority))""") to "trai",
        Regex("""\b(?:esabeeaaee|es\s+bee\s+aai|es\s+b\s+i|es\s+bee\s+aaee)\b""") to "sbi",
        Regex("""\b(?:echadeeephasee|echadeefasee|ech\s+dee\s+ef\s+see)\b""") to "hdfc",
        Regex("""\b(?:aaeeseeaaeeseeaaee|eye\s+see\s+eye\s+see\s+eye)\b""") to "icici",
        Regex("""\b(?:aarabeeaaee|aar\s+bee\s+aaee)\b""") to "rbi",
        Regex("""\b(?:eteeem|e\s+tee\s+em|a\s+t\s+m)\b""") to "atm",
        Regex("""\b(?:eeemaaaee|e\s+em\s+eye)\b""") to "emi",
        Regex("""\b(?:any\s+desk|ani\s*desk|annie\s*desk|anee\s*desk|enidesk|eni\s+desk|ainidesk|eneedesk|enee\s+desk)\b""") to "anydesk",
        Regex("""\b(?:team\s+viewer|teem\s*viewer|teemviuar|timviuar|teemvyooar|teemvyuar)\b""") to "teamviewer",
        Regex("""\b(?:quick\s+support|quik\s*support|kvik\s*saport|kviksaport)\b""") to "quicksupport",
        Regex("""\b(?:fed\s+ex|phedex|phedeks)\b""") to "fedex",
        Regex("""\b(?:whats\s+app|vhatsapp|vaatsaap)\b""") to "whatsapp",
        Regex("""\b(?:dijital\s+arest|digital\s+arest|dijital\s+arrest)\b""") to "digital arrest",
        Regex("""\b(?:adhaar|adhar|aadhar|aadhaar|aadhaar\s+kard)\b""") to "aadhaar",
        Regex("""\b(?:a/c|a\s+c|akaaunt|akaunt)\b""") to "account",
        Regex("""\b(?:khata|khaata)\b""") to "khata",
        Regex("""\bbaink\b""") to "bank",
        Regex("""\b(?:saspend|saspended)\b""") to "suspend",
        Regex("""\b(?:paarsal|paarsel)\b""") to "parcel",
        Regex("""\b(?:kastam|kastams)\b""") to "customs",
        Regex("""\bdrags\b""") to "drugs",
        Regex("""\bmanee\s+londring\b""") to "money laundering",
        Regex("""\blotaree\b""") to "lottery",
        Regex("""\b(?:veriphaaee|vereephaaee|verifaai|veriphaai)\b""") to "verify",
        Regex("""\b(?:sheyar|sheayar)\b""") to "share",
        Regex("""\b(?:traansaphar|traansfar|transfar)\b""") to "transfer",
        Regex("""\bkanekshan\b""") to "connection",
        Regex("""\bbijalee\b""") to "bijli",
        Regex("""\bilektrisitee\b""") to "electricity",
        Regex("""\b(?:lon|loan)\b""") to "loan",
        Regex("""\b(?:bil)\b""") to "bill",
        Regex("""\bkabhee\b""") to "kabhi",
        Regex("""\bnaheen\b""") to "nahi",
        Regex("""\b(?:maangataa|maangata)\b""") to "maangta",
        Regex("""\bpaasavard\b""") to "password",
        Regex("""\bblok\b""") to "block",
        Regex("""\barest\b""") to "arrest",
        Regex("""\b(?:vaarent|vareent|vaarant)\b""") to "warrant",
        Regex("""\b(?:sekyoritee|sekyooritee)\b""") to "security",
        Regex("""\b(?:dipojit|dipozeit)\b""") to "deposit",
        Regex("""\bdijit\b""") to "digit",
        Regex("""\b(?:eksapaayard|expyred)\b""") to "expired",
        Regex("""\bparamaanentalee\b""") to "permanently",
        Regex("""\b(?:polees|pulees|pulis)\b""") to "police",
        Regex("""\bdipaartament\b""") to "department",
        Regex("""\bkaard\b""") to "card",
        Regex("""\bkredit\b""") to "credit",
        Regex("""\bphon\b""") to "phone",
        Regex("""\babhee\b""") to "abhi",
        Regex("""\b(?:aapakaa|aapaka)\b""") to "aapka",
        Regex("""\baapake\b""") to "aapke",
        Regex("""\baapase\b""") to "aapse",
        Regex("""\bbhee\b""") to "bhi",
        Regex("""\bkarane\b""") to "karne",
        Regex("""\brokane\b""") to "rokne",
        Regex("""\brakhen\b""") to "rakhein",
        Regex("""\blie\b""") to "liye",
        Regex("""\b(?:turant|turaant|abhi\s+ke\s+abhi)\b""") to "turant",
        Regex("""\b(?:bataiye|batao|bataaie|bataye)\b""") to "bataiye",
        Regex("""\b(?:bhejiye|bhejo|bhej\s+do)\b""") to "bhejiye"
    )

    // Contextual Whisper drift: only map "omp" -> "otp" when flanked by banking/sharing cues
    private val CONTEXTUAL_OMP_BEFORE = Regex(
        """\b(?:share|bataiye|batao|batana|bhejiye|bhej|send|enter|verify|confirm|digit|number|bank|kyc|account|pin|apna)\b.{0,28}\bomp\b"""
    )
    private val CONTEXTUAL_OMP_AFTER = Regex(
        """\bomp\b.{0,28}\b(?:share|bataiye|batao|batana|bhejiye|bhej|send|enter|verify|confirm|number|pin|aaya|code)\b"""
    )

    private val HALLUCINATED_FILLER_REGEX = Regex(
        """^(?:(?:thank\s+you(?:\s+very\s+much)?|thanks\s+for\s+watching|you|the|bye+|okay)[.\s,!?-]*|[.\s,!?-]+)$""",
        RegexOption.IGNORE_CASE
    )

    fun stripAsrArtifacts(raw: String): String {
        val cleaned = ARTIFACT_REGEX.replace(raw, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        return if (HALLUCINATED_FILLER_REGEX.matches(cleaned)) "" else cleaned
    }

    fun normalize(rawText: String): String {
        val cleaned = stripAsrArtifacts(rawText)
        if (cleaned.isEmpty()) return ""

        val transliterated = transliterateDevanagari(cleaned)
        var lower = transliterated.lowercase()
            .let { NUMBER_COMMA_REGEX.replace(it, "$1$2") }
            .replace("a/c", " account ")
            .let { PUNCT_CLEAN_REGEX.replace(it, " ") }
            .let { MULTI_SPACE_REGEX.replace(it, " ").trim() }

        for ((pattern, replacement) in PHONETIC_REWRITES) {
            lower = pattern.replace(lower, replacement)
        }
        if (CONTEXTUAL_OMP_BEFORE.containsMatchIn(lower) || CONTEXTUAL_OMP_AFTER.containsMatchIn(lower)) {
            lower = Regex("""\bomp\b""").replace(lower, "otp")
        }
        return MULTI_SPACE_REGEX.replace(lower, " ").trim()
    }

    /**
     * Transliterates Devanagari (U+0900..U+097F) words into readable Romanized Hinglish,
     * passing existing Latin words and digits through unchanged.
     */
    fun transliterateDevanagari(input: String): String {
        val sb = StringBuilder(input.length + 16)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                ch in DEVANAGARI_DIGITS -> {
                    sb.append(DEVANAGARI_DIGITS.getValue(ch))
                    i++
                }
                ch in VOWELS -> {
                    sb.append(VOWELS.getValue(ch))
                    i++
                }
                ch in SPECIAL_MARKS -> {
                    sb.append(SPECIAL_MARKS.getValue(ch))
                    i++
                }
                ch in CONSONANTS -> {
                    val hasNukta = (i + 1 < input.length && input[i + 1] == NUKTA)
                    val base = if (hasNukta && ch in NUKTA_MAP) {
                        NUKTA_MAP.getValue(ch)
                    } else {
                        CONSONANTS.getValue(ch)
                    }
                    sb.append(base)
                    i += if (hasNukta) 2 else 1

                    if (i < input.length && input[i] == VIRAMA) {
                        // Virama suppresses inherent 'a'
                        i++
                    } else if (i < input.length && input[i] in MATRAS) {
                        sb.append(MATRAS.getValue(input[i]))
                        i++
                    } else {
                        // Add inherent 'a' unless at end of Devanagari word
                        val nextIsDevanagariLetter = i < input.length && isDevanagariCoreLetter(input[i])
                        if (nextIsDevanagariLetter) {
                            sb.append('a')
                        }
                    }
                }
                ch in MATRAS -> {
                    sb.append(MATRAS.getValue(ch))
                    i++
                }
                ch == VIRAMA || ch == NUKTA -> {
                    i++
                }
                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun isDevanagariCoreLetter(ch: Char): Boolean {
        return ch in CONSONANTS || ch in VOWELS || ch == 'ं' || ch == 'ँ' || ch == 'ः'
    }
}
