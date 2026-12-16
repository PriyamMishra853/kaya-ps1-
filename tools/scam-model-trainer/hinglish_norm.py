"""Python mirror of Android HinglishNormalizer + leakage-free skeletonization & ASR noise."""

from __future__ import annotations

import hashlib
import random
import re
from typing import List

DEVANAGARI_DIGITS = {
    "०": "0", "१": "1", "२": "2", "३": "3", "४": "4",
    "५": "5", "६": "6", "७": "7", "८": "8", "९": "9",
}

VOWELS = {
    "अ": "a", "आ": "aa", "इ": "i", "ई": "ee",
    "उ": "u", "ऊ": "oo", "ऋ": "ri",
    "ए": "e", "ऐ": "ai", "ओ": "o", "औ": "au",
    "ऑ": "o", "ऍ": "e",
}

MATRAS = {
    "ा": "aa", "ि": "i", "ी": "ee",
    "ु": "u", "ू": "oo", "ृ": "ri",
    "े": "e", "ै": "ai", "ो": "o", "ौ": "au",
    "ॉ": "o", "ॅ": "e",
}

CONSONANTS = {
    "क": "k", "ख": "kh", "ग": "g", "घ": "gh", "ङ": "ng",
    "च": "ch", "छ": "chh", "ज": "j", "झ": "jh", "ञ": "ny",
    "ट": "t", "ठ": "th", "ड": "d", "ढ": "dh", "ण": "n",
    "त": "t", "थ": "th", "द": "d", "ध": "dh", "न": "n",
    "प": "p", "फ": "ph", "ब": "b", "भ": "bh", "म": "m",
    "य": "y", "र": "r", "ल": "l", "व": "v",
    "श": "sh", "ष": "sh", "स": "s", "ह": "h", "ळ": "l",
}

NUKTA_MAP = {
    "क": "q", "ख": "kh", "ग": "gh", "ज": "z",
    "ड": "r", "ढ": "rh", "फ": "f", "य": "y",
}

SPECIAL_MARKS = {"ं": "n", "ँ": "n", "ः": "h", "ॐ": "om"}

VIRAMA = "्"
NUKTA = "़"

ARTIFACT_REGEX = re.compile(r"\[[^\]]*\]|\([^)]*\)")
NUMBER_COMMA_REGEX = re.compile(r"(\d),(\d)")
PUNCT_CLEAN_REGEX = re.compile(r"[^\w\s/+]", flags=re.UNICODE)
MULTI_SPACE_REGEX = re.compile(r"\s+")

# Phonetic & ASR-drift canonicalization (mirrored in Android HinglishNormalizer.kt)
PHONETIC_REWRITES = [
    (re.compile(r"\bo[\s.\-]*t[\s.\-]*p\b"), "otp"),
    (re.compile(r"\b(?:oh\s+tee\s+pee|otpee|oteepee|o\s+tipi|oteepi|autipi|otipi|o\s+d\s+p|o\s+t\s+b|odp|otb)\b"), "otp"),
    (re.compile(r"\bu[\s.\-]*p[\s.\-]*i\b"), "upi"),
    (re.compile(r"\b(?:you\s+pee\s+eye|yoopeeai|yupiai|yupeeai|yoopeeaaee)\b"), "upi"),
    (re.compile(r"\bp[\s.\-]*i[\s.\-]*n\b"), "pin"),
    (re.compile(r"\b(?:pee\s+eye\s+en)\b"), "pin"),
    (re.compile(r"\bk[\s.\-]*y[\s.\-]*c\b"), "kyc"),
    (re.compile(r"\b(?:kay\s+why\s+see|kevaishi|kevaisi|kewaishi|kewaisi|kevaaeesee)\b"), "kyc"),
    (re.compile(r"\bc[\s.\-]*v[\s.\-]*v\b"), "cvv"),
    (re.compile(r"\bc[\s.\-]*b[\s.\-]*i\b"), "cbi"),
    (re.compile(r"\b(?:see\s+bee\s+eye|seebeeai|sibiayi|seebiayi|seebeeaaee)\b"), "cbi"),
    (re.compile(r"\bt[\s.\-]*r[\s.\-]*a[\s.\-]*i\b"), "trai"),
    (re.compile(r"\b(?:tea\s+are\s+ay\s+eye|tiraai|traai|teeaaraaee)\b"), "trai"),
    (re.compile(r"\btry\b(?=\s+(?:telecom|verification|vigilance|sim|number|department|desk|authority))"), "trai"),
    (re.compile(r"\b(?:esabeeaaee|es\s+bee\s+aai|es\s+b\s+i)\b"), "sbi"),
    (re.compile(r"\b(?:echadeeephasee|ech\s+dee\s+ef\s+see)\b"), "hdfc"),
    (re.compile(r"\b(?:aaeeseeaaeeseeaaee|eye\s+see\s+eye\s+see\s+eye)\b"), "icici"),
    (re.compile(r"\b(?:eteeem|e\s+tee\s+em|a\s+t\s+m)\b"), "atm"),
    (re.compile(r"\b(?:eeemaaaee|e\s+em\s+eye)\b"), "emi"),
    (re.compile(r"\b(?:any\s+desk|ani\s*desk|annie\s*desk|anee\s*desk|enidesk|eni\s+desk|ainidesk)\b"), "anydesk"),
    (re.compile(r"\b(?:team\s+viewer|teem\s*viewer|teemviuar|timviuar)\b"), "teamviewer"),
    (re.compile(r"\b(?:quick\s+support|quik\s*support|kvik\s*saport|kviksaport)\b"), "quicksupport"),
    (re.compile(r"\b(?:fed\s+ex|phedex|phedeks)\b"), "fedex"),
    (re.compile(r"\b(?:whats\s+app|vhatsapp|vaatsaap)\b"), "whatsapp"),
    (re.compile(r"\b(?:dijital\s+arest|digital\s+arest)\b"), "digital arrest"),
    (re.compile(r"\b(?:adhaar|adhar|aadhar|aadhaar|aadhaar\s+kard)\b"), "aadhaar"),
    (re.compile(r"\b(?:a/c|a\s+c)\b"), "account"),
    (re.compile(r"\b(?:khata|khaata)\b"), "khata"),
    (re.compile(r"\bbaink\b"), "bank"),
    (re.compile(r"\bkabhee\b"), "kabhi"),
    (re.compile(r"\bnaheen\b"), "nahi"),
    (re.compile(r"\b(?:maangataa|maangata)\b"), "maangta"),
    (re.compile(r"\bpaasavard\b"), "password"),
    (re.compile(r"\bblok\b"), "block"),
    (re.compile(r"\barest\b"), "arrest"),
    (re.compile(r"\b(?:vaarent|vareent|vaarant)\b"), "warrant"),
    (re.compile(r"\b(?:sekyoritee|sekyooritee)\b"), "security"),
    (re.compile(r"\b(?:dipojit|dipozeit)\b"), "deposit"),
    (re.compile(r"\bdijit\b"), "digit"),
    (re.compile(r"\b(?:eksapaayard|expyred)\b"), "expired"),
    (re.compile(r"\bparamaanentalee\b"), "permanently"),
    (re.compile(r"\b(?:polees|pulees)\b"), "police"),
    (re.compile(r"\bdipaartament\b"), "department"),
    (re.compile(r"\bkaard\b"), "card"),
    (re.compile(r"\bkredit\b"), "credit"),
    (re.compile(r"\bphon\b"), "phone"),
    (re.compile(r"\babhee\b"), "abhi"),
    (re.compile(r"\b(?:aapakaa|aapaka)\b"), "aapka"),
    (re.compile(r"\baapake\b"), "aapke"),
    (re.compile(r"\baapase\b"), "aapse"),
    (re.compile(r"\bbhee\b"), "bhi"),
    (re.compile(r"\bkarane\b"), "karne"),
    (re.compile(r"\brokane\b"), "rokne"),
    (re.compile(r"\brakhen\b"), "rakhein"),
    (re.compile(r"\blie\b"), "liye"),
    (re.compile(r"\b(?:turant|turaant|abhi\s+ke\s+abhi)\b"), "turant"),
    (re.compile(r"\b(?:bataiye|batao|bataaie|bataye)\b"), "bataiye"),
    (re.compile(r"\b(?:bhejiye|bhejo|bhej\s+do)\b"), "bhejiye"),
    # Spoken Dataset 2 typos & SMS shorthand canonicalization
    (re.compile(r"\byoyour\b"), "your"),
    (re.compile(r"\belectriccity\b"), "electricity"),
    (re.compile(r"\bb!\s*ii\b"), "bill"),
]

CONTEXTUAL_OMP_BEFORE = re.compile(
    r"\b(?:share|bataiye|batao|batana|bhejiye|bhej|send|enter|verify|confirm|digit|number|bank|kyc|account|pin|apna)\b.{0,28}\bomp\b"
)
CONTEXTUAL_OMP_AFTER = re.compile(
    r"\bomp\b.{0,28}\b(?:share|bataiye|batao|batana|bhejiye|bhej|send|enter|verify|confirm|number|pin|aaya|code)\b"
)

SMS_WRAPPER_PREFIX_RE = re.compile(
    r"^(?:urgent|final\s+reminder|action\s+required|critical\s+notice|important|notice|warning|immediate\s+action)\s*:\s*",
    flags=re.IGNORECASE,
)
SMS_WRAPPER_SUFFIX_RE = re.compile(
    r"(?:for\s+queries,\s*call\s+our\s+helpline\.?|do\s+not\s+delay\.?|thank\s+you\s+for\s+choosing\s+our\s+service\.?|"
    r"thank\s+you\s+for\s+banking\s+with\s+us\.?|we\s+appreciate\s+for\s+banking\s+with\s+us\.?|"
    r"act\s+immediately\s+to\s+avoid\s+legal\s+consequences\.?|reply\s+stop\s+to\s+unsubscribe\.?)$",
    flags=re.IGNORECASE,
)
SMS_URL_RE = re.compile(
    r"(?:https?://\S+|www\.\S+|\[(?:malicious\s+|phishing\s+)?link\]|<url>)",
    flags=re.IGNORECASE,
)


def transliterate_devanagari(text: str) -> str:
    out: List[str] = []
    i = 0
    n = len(text)
    while i < n:
        ch = text[i]
        if ch in DEVANAGARI_DIGITS:
            out.append(DEVANAGARI_DIGITS[ch])
            i += 1
        elif ch in VOWELS:
            out.append(VOWELS[ch])
            i += 1
        elif ch in SPECIAL_MARKS:
            out.append(SPECIAL_MARKS[ch])
            i += 1
        elif ch in CONSONANTS:
            consonant = CONSONANTS[ch]
            next_idx = i + 1
            if next_idx < n and text[next_idx] == NUKTA:
                consonant = NUKTA_MAP.get(ch, consonant)
                next_idx += 1
            out.append(consonant)
            if next_idx < n:
                nxt = text[next_idx]
                if nxt == VIRAMA:
                    i = next_idx + 1
                elif nxt in MATRAS:
                    out.append(MATRAS[nxt])
                    i = next_idx + 1
                else:
                    if nxt in CONSONANTS or nxt in VOWELS or nxt in SPECIAL_MARKS:
                        out.append("a")
                    i = next_idx
            else:
                i = next_idx
        elif ch in MATRAS:
            out.append(MATRAS[ch])
            i += 1
        elif ch in (VIRAMA, NUKTA):
            i += 1
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def normalize_hinglish(raw_text: str, strip_urls: bool = False) -> str:
    text = raw_text.strip()
    if strip_urls:
        text = SMS_URL_RE.sub(" ", text)
    cleaned = ARTIFACT_REGEX.sub(" ", text)
    cleaned = MULTI_SPACE_REGEX.sub(" ", cleaned).strip()
    if not cleaned:
        return ""
    trans = transliterate_devanagari(cleaned).lower()
    trans = NUMBER_COMMA_REGEX.sub(r"\1\2", trans)
    trans = trans.replace("a/c", " account ").replace("_", " ")
    trans = PUNCT_CLEAN_REGEX.sub(" ", trans)
    # Isolate '/' and '+' slightly only if standalone, keep word pieces clean
    trans = trans.replace("/", " ").replace("+", " ")
    trans = MULTI_SPACE_REGEX.sub(" ", trans).strip()
    for pat, repl in PHONETIC_REWRITES:
        trans = pat.sub(repl, trans)
    if CONTEXTUAL_OMP_BEFORE.search(trans) or CONTEXTUAL_OMP_AFTER.search(trans):
        trans = re.sub(r"\bomp\b", "otp", trans)
    return MULTI_SPACE_REGEX.sub(" ", trans).strip()


def compute_dedup_hash(norm_text: str) -> str:
    return hashlib.sha256(norm_text.encode("utf-8")).hexdigest()[:16]


def compute_template_group_id(raw_text: str) -> str:
    """Groups synthetic template variants into a single split to prevent template leakage."""
    s = raw_text.strip()
    s = SMS_WRAPPER_PREFIX_RE.sub("", s)
    s = SMS_WRAPPER_SUFFIX_RE.sub("", s).strip()
    s = SMS_URL_RE.sub(" <URL> ", s)
    s = re.sub(r"\bdear\s+(?:customer|user|consumer|candidate|sir|madam)\b,?", " ", s, flags=re.I)
    s = re.sub(r"\b(?:sbi|hdfc|icici|axis|kotak|pnb|canara|bob|yes bank|paytm|phonepe|gpay|amazon|flipkart|fedex|dhl|bluedart|india post|bses|tpddl|msedcl|bescom|tata power)\b", "<ORG>", s, flags=re.I)
    s = re.sub(r"\b(?:rs\.?|inr|rupees)\s*[\d,]+(?:\.\d+)?\b", "<AMT>", s, flags=re.I)
    s = re.sub(r"\b[xX]{3,}[a-zA-Z0-9]*\b", "<MASK>", s)
    s = re.sub(r"\b\d[\d,./:-]*\b", "<NUM>", s)
    s = normalize_hinglish(s)
    # Normalize minor article/filler variation
    s = re.sub(r"\s+", " ", s).strip()
    return "grp_" + hashlib.sha256(s.encode("utf-8")).hexdigest()[:12]


def adapt_sms_to_spoken(raw_text: str, rng: random.Random) -> str:
    """Bridges SMS templates -> live voice-call utterance phrasing."""
    s = SMS_WRAPPER_PREFIX_RE.sub("", raw_text.strip())
    s = SMS_WRAPPER_SUFFIX_RE.sub("", s).strip()
    s = re.sub(r"\[\s*(?:malicious\s+|phishing\s+)?link\s*\]", "", s, flags=re.I)
    s = re.sub(r"https?://\S+|www\.\S+", "", s, flags=re.I)
    s = re.sub(r"\bclick\s+here\s+to\b", rng.choice(["please immediately", "you have to", "abhi"]), s, flags=re.I)
    s = re.sub(r"\b(?:tracking|verification|payment)\s+link\s*:\s*", "follow our instructions now ", s, flags=re.I)
    s = re.sub(r"\bpress\s+1\b", rng.choice(["stay on the line", "speak with officer"]), s, flags=re.I)
    if rng.random() < 0.45:
        s = rng.choice(["Hello sir, ", "Namaste, ", "Listen carefully, ", "Sir dekhiye, "]) + s
    return re.sub(r"\s+", " ", s).strip()


ASR_NOISE_SWAPS = [
    ("otp", ["o t p", "oh tee pee", "otipi"]),
    ("upi", ["u p i", "you pee eye"]),
    ("kyc", ["k y c", "kevaishi"]),
    ("cbi", ["c b i", "see bee eye"]),
    ("trai", ["t r a i", "traai"]),
    ("anydesk", ["any desk", "ani desk", "enidesk"]),
    ("teamviewer", ["team viewer", "teem viewer"]),
    ("quicksupport", ["quick support", "quik support"]),
    ("fedex", ["fed ex", "phedex"]),
    ("aadhaar", ["aadhar", "adhar"]),
    ("account", ["akount", "a/c"]),
    ("digital arrest", ["digital arest", "dijital arrest"]),
    ("turant", ["abhi ke abhi", "turaant"]),
]


def inject_asr_noise(norm_or_raw: str, rng: random.Random, severity: float = 0.5) -> str:
    """Generates noisy Whisper-Hinglish ASR drift text (evaluated raw before normalizer, or post-punct drop)."""
    s = norm_or_raw.lower()
    for clean, variants in ASR_NOISE_SWAPS:
        if re.search(rf"\b{re.escape(clean)}\b", s) and rng.random() < severity:
            s = re.sub(rf"\b{re.escape(clean)}\b", rng.choice(variants), s, count=1)
    # Random filler / punctuation removal
    s = re.sub(r"[,.;:!?\"'()-]", " ", s)
    tokens = s.split()
    if len(tokens) > 5 and rng.random() < 0.35 * severity:
        # Drop 1 benign stopword to simulate Whisper truncation
        stop_idxs = [i for i, t in enumerate(tokens) if t in {"the", "a", "an", "is", "to", "hai", "ka", "ki", "ko", "mein"}]
        if stop_idxs:
            tokens.pop(rng.choice(stop_idxs))
    if rng.random() < 0.30 * severity:
        tokens.insert(0, rng.choice(["hello", "sir", "haan", "listen"]))
    return " ".join(tokens)
