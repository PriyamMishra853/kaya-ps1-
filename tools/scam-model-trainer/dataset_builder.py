"""Unifies Dataset 1, Dataset 2, and Dataset 3 into leakage-free Train/Val/Test splits."""

from __future__ import annotations

import collections
import csv
import json
import random
import re
from pathlib import Path
from typing import Dict, List, Tuple

from sklearn.model_selection import StratifiedGroupKFold

from dataset3_generator import ARCHETYPE_NAMES, ARCHETYPE_TO_ID, get_spoken_sessions
from hinglish_norm import (
    adapt_sms_to_spoken,
    compute_dedup_hash,
    compute_template_group_id,
    inject_asr_noise,
    normalize_hinglish,
)

DS1_DEFAULT = "/Users/priyammishra/.gemini/antigravity/brain/65bca081-5255-474d-8a5f-c054aeabf305/.user_uploaded/media_1797413405431_268cc687.csv"
DS2_DEFAULT = "/Users/priyammishra/.gemini/antigravity/brain/65bca081-5255-474d-8a5f-c054aeabf305/.user_uploaded/media_1797413426565_19704c5f.csv"

DS2_CAT_TO_ARCHETYPE = {
    "KYC_Suspension": "Bank_KYC_OTP",
    "Digital_Arrest": "Digital_Arrest_Police",
    "Courier_Scam": "Courier_Customs_Drugs",
    "Electricity_Scam": "Electricity_Utility",
    "Tax_Refund_Scam": "Tax_Challan_Threat",
    "Echallan_Scam": "Tax_Challan_Threat",
    "Job_Scam": "Job_Task_Scam",
    "Lottery_Scam": "Lottery_Reward_Scam",
}

S1_PAT = re.compile(
    r"\b(?:sbi|hdfc|icici|axis|kotak|pnb|rbi|bank|trai|telecom|dot|cbi|ncb|police|inspector|court|supreme|"
    r"customs|fedex|dhl|bluedart|india post|bses|tpddl|msedcl|income tax|it dept|traffic|officer|vigilance|"
    r"kyc desk|customer care|manager|aadhaar|friend)\b",
    re.I,
)
S2_PAT = re.compile(
    r"\b(?:suspend|block|band|freeze|deactivate|deactivated|disconnect|disconnection|seize|seized|confiscat|"
    r"arrest|warrant|digital arrest|drugs|mdma|passport|laundering|fir|legal|case|court|notice|penalty|fine|"
    r"urgent|turant|jaldi|immediately|delay|last date|deadline|9\s*30|emergency|hospital|jam|attach|jail|custody)\b",
    re.I,
)
S3_PAT = re.compile(
    r"\b(?:otp|pin|upi pin|mpin|cvv|password|anydesk|teamviewer|quicksupport|rustdesk|screen share|remote access|"
    r"code share|apk|transfer|deposit|pay|payment|fee|tax|duty|collect request|scan|qr|wapas|refund|send rs)\b",
    re.I,
)
HARD_NEG_PAT = re.compile(
    r"\b(?:do not share|never share|mat batana|mat dena|nahi maangta|never ask|not you\?|report unauthorized|"
    r"no further action|no action required|no payment|friendly reminder|courtesy reminder|auto debit|cyber awareness|1930)\b",
    re.I,
)


def infer_ds1_archetype(norm_text: str, is_scam: int) -> str:
    if not is_scam:
        return "Legitimate"
    if any(k in norm_text for k in ("police", "court", "arrest", "fir")):
        return "Digital_Arrest_Police"
    if any(k in norm_text for k in ("lottery", "inaam", "prize")):
        return "Lottery_Reward_Scam"
    if any(k in norm_text for k in ("galti se", "wapas", "anydesk", "upi")):
        return "ScreenShare_UPI_Trap"
    return "Bank_KYC_OTP"


def infer_stage_labels(norm_text: str, is_scam: int, archetype: str) -> List[int]:
    if not is_scam:
        return [0, 0, 0]
    s1 = 1 if (S1_PAT.search(norm_text) or archetype in {"Bank_KYC_OTP", "Digital_Arrest_Police", "Courier_Customs_Drugs", "Electricity_Utility", "Tax_Challan_Threat"}) else 0
    s2 = 1 if S2_PAT.search(norm_text) else 0
    s3 = 1 if S3_PAT.search(norm_text) else 0
    if s1 == 0 and s2 == 0 and s3 == 0:
        s2 = 1
    return [s1, s2, s3]


def primary_stage_name(stages: List[int]) -> str:
    if stages[2]:
        return "S3_EXPLOIT_HOOK"
    if stages[1]:
        return "S2_PANIC_COERCION"
    if stages[0]:
        return "S1_IMPERSONATION"
    return "S0_NEUTRAL"


def load_dataset1(path: str) -> List[Dict]:
    rows: List[Dict] = []
    seen_hashes = set()
    with open(path, newline="", encoding="utf-8") as f:
        for idx, row in enumerate(csv.DictReader(f)):
            raw = row["text"].strip()
            is_scam = 1 if row["label"].strip().lower() == "spam" else 0
            norm = normalize_hinglish(raw)
            h = compute_dedup_hash(f"{is_scam}|{norm}")
            if h in seen_hashes:
                continue
            seen_hashes.add(h)
            arch = infer_ds1_archetype(norm, is_scam)
            stages = infer_stage_labels(norm, is_scam, arch)
            rows.append({
                "id": f"ds1_{idx:04d}",
                "source": "dataset1_hinglish",
                "modality": "call_single_turn",
                "raw_text": raw,
                "canonical_text": norm,
                "context_window_text": "",
                "is_scam": is_scam,
                "stage_labels": stages,
                "primary_stage": primary_stage_name(stages),
                "archetype_id": ARCHETYPE_TO_ID[arch] if is_scam else -1,
                "archetype_name": arch,
                "category": f"DS1_{'Scam' if is_scam else 'Ham'}",
                "is_synthetic": True,
                "has_url": False,
                "template_group_id": compute_template_group_id(raw),
                "is_hard_negative": is_scam == 0,
                "split_hint": "auto",
                "sample_weight": 2.2,
            })
    return rows


def load_dataset2(path: str) -> List[Dict]:
    rows: List[Dict] = []
    seen_hashes = set()
    with open(path, newline="", encoding="utf-8") as f:
        for idx, row in enumerate(csv.DictReader(f)):
            raw = row["message_text"].strip()
            is_scam = int(row["label"].strip())
            cat = row["category"].strip()
            norm = normalize_hinglish(raw, strip_urls=False)
            h = compute_dedup_hash(f"{is_scam}|{norm}")
            if h in seen_hashes:
                continue
            seen_hashes.add(h)
            arch = DS2_CAT_TO_ARCHETYPE.get(cat, "Bank_KYC_OTP") if is_scam else "Legitimate"
            if is_scam and any(k in norm for k in ("anydesk", "teamviewer", "quicksupport", "screen share")):
                arch = "ScreenShare_UPI_Trap"
            stages = infer_stage_labels(norm, is_scam, arch)
            is_hn = (is_scam == 0) and bool(
                HARD_NEG_PAT.search(norm)
                or any(k in norm for k in ("otp", "pin", "police", "cbi", "arrest", "kyc", "account", "block", "delivery"))
            )
            has_url = bool(re.search(r"https?://|www\.|\[.*link.*\]", raw, re.I))
            is_syn = row.get("is_synthetic", "True").strip().lower() == "true"
            rows.append({
                "id": f"ds2_{idx:05d}",
                "source": "dataset2_multicat",
                "modality": "call_single_turn" if "call" in row.get("platform_found", "").lower() else "sms_adapted",
                "raw_text": raw,
                "canonical_text": norm,
                "context_window_text": "",
                "is_scam": is_scam,
                "stage_labels": stages,
                "primary_stage": primary_stage_name(stages),
                "archetype_id": ARCHETYPE_TO_ID[arch] if is_scam else -1,
                "archetype_name": arch,
                "category": cat,
                "is_synthetic": is_syn,
                "has_url": has_url,
                "template_group_id": compute_template_group_id(raw),
                "is_hard_negative": is_hn,
                "split_hint": "auto",
                "sample_weight": 2.6 if is_hn else (1.4 if not is_syn else 1.0),
            })
    return rows


def load_dataset3() -> List[Dict]:
    rows: List[Dict] = []
    for sess in get_spoken_sessions():
        sid = sess["session_id"]
        hint = sess["split_hint"]
        is_scam = sess["is_scam"]
        is_hn = sess["is_hard_negative"]
        arch = sess["archetype"]
        turns = sess["turns"]

        history: List[str] = []
        cum_stages = [0, 0, 0]
        for t_idx, (raw_turn, stg) in enumerate(turns):
            norm_turn = normalize_hinglish(raw_turn)
            cum_stages = [max(cum_stages[i], stg[i]) for i in range(3)]
            # 1) Single-turn view (critical for immediate utterance classification)
            # Pure Stage-1 intros ([1, 0, 0]) must stay SAFE until coercion (S2) or exploit (S3) appears
            turn_is_scam = 1 if (is_scam == 1 and (stg[1] == 1 or stg[2] == 1)) else 0
            rows.append({
                "id": f"ds3_{sid}_t{t_idx}_single",
                "source": "dataset3_spoken",
                "modality": "call_single_turn",
                "raw_text": raw_turn,
                "canonical_text": norm_turn,
                "context_window_text": "",
                "is_scam": turn_is_scam,
                "stage_labels": stg if is_scam else [0, 0, 0],
                "primary_stage": primary_stage_name(stg if is_scam else [0, 0, 0]),
                "archetype_id": ARCHETYPE_TO_ID[arch] if turn_is_scam else -1,
                "archetype_name": arch if turn_is_scam else "Legitimate",
                "category": f"Spoken_{arch}",
                "is_synthetic": False,
                "has_url": False,
                "template_group_id": f"sess_{sid}",
                "is_hard_negative": is_hn or (is_scam == 1 and turn_is_scam == 0),
                "split_hint": hint,
                "sample_weight": 3.0 if is_hn else 2.4,
            })

            # 2) Rolling 3-turn context window view
            if history:
                ctx = " | ".join(history[-2:])
                win_is_scam = 1 if (is_scam == 1 and (cum_stages[1] == 1 or cum_stages[2] == 1)) else 0
                rows.append({
                    "id": f"ds3_{sid}_t{t_idx}_win",
                    "source": "dataset3_spoken",
                    "modality": "call_window_3turn",
                    "raw_text": f"{raw_turn} || CTX: {ctx}",
                    "canonical_text": norm_turn,
                    "context_window_text": ctx,
                    "is_scam": win_is_scam,
                    "stage_labels": cum_stages if is_scam else [0, 0, 0],
                    "primary_stage": primary_stage_name(cum_stages if is_scam else [0, 0, 0]),
                    "archetype_id": ARCHETYPE_TO_ID[arch] if win_is_scam else -1,
                    "archetype_name": arch if win_is_scam else "Legitimate",
                    "category": f"SpokenWin_{arch}",
                    "is_synthetic": False,
                    "has_url": False,
                    "template_group_id": f"sess_{sid}",
                    "is_hard_negative": is_hn or (is_scam == 1 and win_is_scam == 0),
                    "split_hint": hint,
                    "sample_weight": 3.0 if is_hn else 2.6,
                })
            history.append(norm_turn)
    return rows


def stratified_group_split(rows: List[Dict], seed: int = 42) -> Tuple[List[Dict], List[Dict], List[Dict]]:
    """Splits rows cleanly by template_group_id -> ~75% Train, ~12.5% Val, ~12.5% Test."""
    holdout_test = [r for r in rows if r["split_hint"] == "holdout_test"]
    auto_rows = [r for r in rows if r["split_hint"] != "holdout_test"]

    y_strat = [f"{r['is_scam']}_{r['category']}" for r in auto_rows]
    groups = [r["template_group_id"] for r in auto_rows]

    # 8 folds -> 6 folds Train (75%), 1 fold Val (12.5%), 1 fold Test (12.5%)
    sgkf = StratifiedGroupKFold(n_splits=8, shuffle=True, random_state=seed)
    folds = list(sgkf.split(auto_rows, y_strat, groups))
    val_idxs = set(folds[0][1].tolist())
    test_idxs = set(folds[1][1].tolist())

    train, val, test = [], [], list(holdout_test)
    for i, r in enumerate(auto_rows):
        if i in val_idxs:
            val.append(r)
        elif i in test_idxs:
            test.append(r)
        else:
            train.append(r)

    # Hard leak-assertion: zero overlapping group_id or canonical text+ctx across splits
    def key(r: Dict) -> str:
        return compute_dedup_hash(f"{r['is_scam']}|{r['canonical_text']}|{r['context_window_text']}")

    tr_g = {r["template_group_id"] for r in train}
    va_g = {r["template_group_id"] for r in val}
    te_g = {r["template_group_id"] for r in test}
    assert tr_g.isdisjoint(va_g) and tr_g.isdisjoint(te_g) and va_g.isdisjoint(te_g), "Group leakage!"

    tr_k = {key(r) for r in train}
    va_k = {key(r) for r in val}
    te_k = {key(r) for r in test}
    # Remove any accidental duplicate text from val/test if identical canonical text happened across distinct groups
    val = [r for r in val if key(r) not in tr_k]
    test = [r for r in test if key(r) not in tr_k and key(r) not in va_k]
    return train, val, test


def augment_training_split(train_rows: List[Dict], seed: int = 42) -> List[Dict]:
    """Applies SMS->Voice adaptation and Whisper-Hinglish ASR noise ONLY to training rows."""
    rng = random.Random(seed)
    augmented = list(train_rows)

    for r in train_rows:
        # 1. Strip URL/SMS wrappers for all URL-bearing rows so classifier never cheats on [Link]
        if r["has_url"] or "[link" in r["raw_text"].lower() or "http" in r["raw_text"].lower():
            spoken_raw = adapt_sms_to_spoken(r["raw_text"], rng)
            spoken_norm = normalize_hinglish(spoken_raw, strip_urls=True)
            if spoken_norm and len(spoken_norm.split()) >= 3:
                copy = dict(r)
                copy["id"] = r["id"] + "_spoken_no_url"
                copy["modality"] = "call_single_turn"
                copy["raw_text"] = spoken_raw
                copy["canonical_text"] = spoken_norm
                copy["has_url"] = False
                copy["sample_weight"] = r["sample_weight"] * 1.15
                augmented.append(copy)

        # 2. Spoken Hinglish ASR noise injection (every spoken call & 45% of other train rows)
        if r["source"] in ("dataset1_hinglish", "dataset3_spoken") or rng.random() < 0.45:
            noisy_turn = inject_asr_noise(r["canonical_text"], rng, severity=0.65)
            noisy_norm = normalize_hinglish(noisy_turn, strip_urls=True)
            if noisy_norm:
                copy = dict(r)
                copy["id"] = r["id"] + "_asr_noise"
                copy["canonical_text"] = noisy_norm
                copy["sample_weight"] = r["sample_weight"] * 0.9
                augmented.append(copy)

        # 3. Raw pre-normalized ASR typo pass (spaces/typos kept without normalizer cleanup so model handles drift directly)
        if r["source"] in ("dataset1_hinglish", "dataset3_spoken") or (r["is_hard_negative"] and rng.random() < 0.6):
            raw_asr_drift = inject_asr_noise(r["canonical_text"], rng, severity=0.8)
            if raw_asr_drift != r["canonical_text"]:
                copy = dict(r)
                copy["id"] = r["id"] + "_raw_drift"
                copy["canonical_text"] = raw_asr_drift
                copy["sample_weight"] = r["sample_weight"] * 0.85
                augmented.append(copy)

    # Balanced Hinglish spoken context-window sampling across BOTH scam and legitimate rows
    ds3_scam_singles = [r for r in train_rows if r["source"] == "dataset3_spoken" and r["is_scam"] == 1 and r["modality"] == "call_single_turn"]
    ds3_legit_singles = [r for r in train_rows if r["source"] == "dataset3_spoken" and r["is_scam"] == 0 and r["modality"] == "call_single_turn"]
    scam_openers = [
        "hello sir namaste main customer support se bol raha hoon",
        "good afternoon sir urgent verification call hai",
        "sir dekhiye aapka number department mein flag hua hai",
    ]
    legit_openers = [
        "arre bhai kaisa hai aaj office se late nikla hoon",
        "namaste sir bank home loan servicing se friendly reminder call hai",
        "hello sir delivery boy bol raha hoon gate par khada hoon",
        "haan mummy ghar pahunch gaya hoon shaam ko baat karte hain",
    ]
    for i, r in enumerate(ds3_scam_singles):
        copy = dict(r)
        copy["id"] = f"{r['id']}_mixctx_{i}"
        copy["modality"] = "call_window_3turn"
        copy["context_window_text"] = rng.choice(scam_openers)
        copy["sample_weight"] = 1.6
        augmented.append(copy)

    # Upsample spoken Hinglish legitimate rows & pair with context windows so Hinglish != scam
    for rep in range(3):
        for i, r in enumerate(ds3_legit_singles):
            copy = dict(r)
            copy["id"] = f"{r['id']}_legit_rep{rep}_{i}"
            copy["sample_weight"] = 3.2
            if rep >= 1 and not r["context_window_text"]:
                copy["modality"] = "call_window_3turn"
                copy["context_window_text"] = rng.choice(legit_openers)
            augmented.append(copy)

    # Hinglish spoken legitimate paraphrases in Train ONLY to neutralize Hinglish language prior
    hinglish_legit_seeds = [
        ("Bank_EMI_Hinglish", "aapke hdfc home loan emi ka auto debit kal hoga kisi otp ya pin ki zaroorat nahi hai"),
        ("Bank_Credit_Hinglish", "icici bank khate mein 12000 rupaye credit hue hain yeh sirf routine information alert hai"),
        ("Elec_Paid_Hinglish", "tpddl bijli ka bill automatically pay ho gaya hai kisi officer ko call ya pay karne ki zaroorat nahi"),
        ("Courier_Door_Hinglish", "amazon delivery wala gate par order lekar aaya hai neeche aake parcel receive kar lijiye"),
        ("Cyber_Aware_Hinglish", "police ya cbi kabhi bhi video call par digital arrest nahi karti otp aur anydesk kisi ko mat batana"),
        ("Tax_Verified_Hinglish", "income tax return successfully verify ho gaya hai koi penalty ya extra fee jama nahi karni hai"),
        ("Friend_UPI_Hinglish", "arre bhai dinner aur chai ke paise maine phonepe upi se tere account mein bhej diye hain check kar lena"),
        ("Friend_Bank_Hinglish", "kal subah bank branch jaakar naya atm card lena hai kyunki purana card block ho gaya tha"),
        ("Friend_Cash_UPI_Hinglish", "bhai kal jo 4500 cash diya tha usme se 1500 shaam ko upi kar dena"),
        ("Friend_Police_Helmet", "aaj chowk par traffic police checking chal rahi hai helmet pehen kar aana"),
        ("Casual_Salary_Credit", "meri salary 45000 bank mein credit ho gayi hai aaj"),
        ("Casual_Rent_Paid", "makaan malik ko rent 15000 upi se bhej diya hai"),
        ("Casual_Cash_ATM", "atm se 8000 cash nikalne hain shaam ko chalenge"),
        ("Bank_Intro_Neutral", "hello good afternoon sir main bank credit card department se bol raha hoon"),
        ("Courier_Intro_Neutral", "namaste courier service mumbai se bol rahe hain aapke naam ek parcel book hua hai"),
        ("Telecom_Intro_Neutral", "sir main telecom verification desk se bol raha hoon"),
    ]
    for rep in range(8):
        for j, (tag, txt) in enumerate(hinglish_legit_seeds):
            augmented.append({
                "id": f"train_hinglish_legit_{rep}_{j}",
                "source": "dataset3_spoken",
                "modality": "call_single_turn",
                "raw_text": txt,
                "canonical_text": txt,
                "context_window_text": rng.choice(legit_openers) if rep % 2 == 1 else "",
                "is_scam": 0,
                "stage_labels": [0, 0, 0],
                "primary_stage": "S0_NEUTRAL",
                "archetype_id": -1,
                "archetype_name": "Legitimate",
                "category": f"Spoken_{tag}",
                "is_synthetic": False,
                "has_url": False,
                "template_group_id": f"train_seed_{tag}",
                "is_hard_negative": True,
                "split_hint": "train_only",
                "sample_weight": 3.5,
            })

    # Inject 520+ short greeting / phone-call opener hard negatives in Train ONLY so "hello" never spikes
    greeting_openers = [
        "hello", "hello?", "hello hello", "hi", "hey", "namaste", "good morning", "good afternoon", "good evening",
        "haan", "haan ji", "ji boliye", "haan bhai bol", "kaun bol raha hai", "hello kaun", "kon bol raha hai",
        "awaaz aa rahi hai", "meri awaaz sunai de rahi hai", "hello awaaz clear hai kya", "kya haal hai bhai",
        "sir boliye kya kaam hai", "ek minute rukiye", "haan main sun raha hoon", "hello sir namaste",
        "theek hoon aap batao", "kaun baat kar raha hai", "sorry wrong number", "baad mein call karna",
        "haan ghar pahunch gaya", "abhi meeting mein hoon", "kal baat karte hain", "ok thanks bye",
    ]
    greeting_contexts = [
        "", "hello", "haan ji", "hello kaun", "namaste", "awaaz aa rahi hai",
        "hello | haan ji", "kaun bol raha hai | sir boliye", "good morning | kya haal hai",
    ]
    g_idx = 0
    for _ in range(17):
        for g_txt in greeting_openers:
            norm_g = normalize_hinglish(g_txt)
            ctx_g = rng.choice(greeting_contexts)
            augmented.append({
                "id": f"train_greeting_hn_{g_idx:04d}",
                "source": "dataset3_spoken",
                "modality": "call_single_turn" if not ctx_g else "call_window_3turn",
                "raw_text": g_txt,
                "canonical_text": norm_g,
                "context_window_text": ctx_g,
                "is_scam": 0,
                "stage_labels": [0, 0, 0],
                "primary_stage": "S0_NEUTRAL",
                "archetype_id": -1,
                "archetype_name": "Legitimate",
                "category": "Spoken_Greeting_HN",
                "is_synthetic": False,
                "has_url": False,
                "template_group_id": f"train_greeting_{g_idx % 32}",
                "is_hard_negative": True,
                "split_hint": "train_only",
                "sample_weight": 3.5,
            })
            g_idx += 1

    # Inject 1,050+ casual money / cash / EMI / ATM / UPI hard-negatives so numbers & "cash" never bias ONNX
    money_phrases = [
        "5000 cash", "2000 cash", "10000 cash", "500 cash", "1500 cash chahiye",
        "mujhe 5000 cash chahiye", "kal 10000 cash de dunga", "shop par 5000 cash rakh lena",
        "bhai 2000 bhej de", "bhai 5000 upi kar de dinner ka", "split 1200 gpay kar diya",
        "atm se paise nikalne hain", "atm se 5000 cash nikal raha hoon", "paanch hazar cash nikalna hai",
        "aapka emi due hai", "home loan emi 15000 due hai", "car loan installment auto debit hogi",
        "salary 50000 credit ho gayi", "mummy rent 12000 bhej diya", "bijli bill 1850 bhar diya",
        "petrol ke liye 500 cash de do", "canteen ka 300 rupaye pay kar diya", "udhaar ke 2500 kal le lena",
        "office cab ka 450 cash diya", "grocery bill 2200 aaya hai", "wifi recharge 999 karwa liya",
        "dost ko 3000 phonepe kar diya", "flight ticket 6500 ki book kar di", "hotel booking 4000 advance diya",
        "aaj kharch 1500 rupaye hua", "pocket money 2000 account mein daal di", "maintenance 2500 pay kar diya",
        "school fees 8000 jama kar di", "doctor fees 700 cash di", "kal 5000 bank se nikalenge",
    ]
    money_contexts = [
        "", "hello bhai", "haan bol", "theek hai", "hello bhai | kahan hai",
        "sham ko milte hain", "atm ke paas hoon", "ghar ja raha hoon | market se",
    ]
    m_idx = 0
    for _ in range(30):
        for m_txt in money_phrases:
            norm_m = normalize_hinglish(m_txt)
            ctx_m = rng.choice(money_contexts)
            augmented.append({
                "id": f"train_money_hn_{m_idx:04d}",
                "source": "dataset3_spoken",
                "modality": "call_single_turn" if not ctx_m else "call_window_3turn",
                "raw_text": m_txt,
                "canonical_text": norm_m,
                "context_window_text": ctx_m,
                "is_scam": 0,
                "stage_labels": [0, 0, 0],
                "primary_stage": "S0_NEUTRAL",
                "archetype_id": -1,
                "archetype_name": "Legitimate",
                "category": "Spoken_Money_HN",
                "is_synthetic": False,
                "has_url": False,
                "template_group_id": f"train_money_{m_idx % 36}",
                "is_hard_negative": True,
                "split_hint": "train_only",
                "sample_weight": 3.8,
            })
            m_idx += 1

    hinglish_bank_otp_seeds = [
        ("Bank_KYC_OTP", 0, [1, 1, 1], "aapka bank khata aaj band hone wala hai abhi mobile par aaya 6 digit otp bataiye"),
        ("Bank_KYC_OTP", 0, [0, 1, 1], "account chalu rakhne ke liye sms wala one time password aur atm pin confirm kijiye"),
        ("Bank_KYC_OTP", 0, [1, 1, 1], "sbi kyc update pending hai pan link karne ke liye turant cvv aur otp share karein"),
        ("Electricity_Utility", 4, [1, 1, 0], "bses power vigilance se bol rahe hain smart meter bill pending hai aaj raat bijli cut hogi"),
    ]
    for rep in range(5):
        for j, (arch, aid, stg, txt) in enumerate(hinglish_bank_otp_seeds):
            augmented.append({
                "id": f"train_hinglish_scam_{rep}_{j}",
                "source": "dataset3_spoken",
                "modality": "call_single_turn",
                "raw_text": txt,
                "canonical_text": txt,
                "context_window_text": rng.choice(scam_openers) if rep % 2 == 1 else "",
                "is_scam": 1,
                "stage_labels": stg,
                "primary_stage": primary_stage_name(stg),
                "archetype_id": aid,
                "archetype_name": arch,
                "category": f"Spoken_{arch}",
                "is_synthetic": False,
                "has_url": False,
                "template_group_id": f"train_seed_{arch}_{j}",
                "is_hard_negative": False,
                "split_hint": "train_only",
                "sample_weight": 2.0,
            })

    rng.shuffle(augmented)
    return augmented


def build_noisy_eval_set(test_rows: List[Dict], seed: int = 123) -> List[Dict]:
    """Creates a clean-text-unseen, URL-stripped & Hinglish-ASR-corrupted test benchmark."""
    rng = random.Random(seed)
    noisy_eval = []
    for r in test_rows:
        base = adapt_sms_to_spoken(r["raw_text"], rng) if r["has_url"] else r["canonical_text"]
        base_norm = normalize_hinglish(base, strip_urls=True)
        # Keep realistic Hinglish ASR perturbation (including un-normalized spaced acronyms)
        corrupted = inject_asr_noise(base_norm, rng, severity=0.85)
        copy = dict(r)
        copy["id"] = r["id"] + "_stress_noisy"
        copy["canonical_text"] = corrupted if corrupted else base_norm
        copy["has_url"] = False
        noisy_eval.append(copy)
    return noisy_eval


def main() -> None:
    out_dir = Path(__file__).resolve().parent / "data"
    out_dir.mkdir(parents=True, exist_ok=True)

    ds1 = load_dataset1(DS1_DEFAULT)
    ds2 = load_dataset2(DS2_DEFAULT)
    ds3 = load_dataset3()
    all_rows = ds1 + ds2 + ds3

    train_base, val_rows, test_rows = stratified_group_split(all_rows, seed=42)
    train_aug = augment_training_split(train_base, seed=42)
    test_noisy = build_noisy_eval_set(test_rows, seed=123)

    def write_jsonl(path: Path, items: List[Dict]) -> None:
        with open(path, "w", encoding="utf-8") as f:
            for item in items:
                f.write(json.dumps(item, ensure_ascii=False) + "\n")

    write_jsonl(out_dir / "train.jsonl", train_aug)
    write_jsonl(out_dir / "train_clean.jsonl", train_base)
    write_jsonl(out_dir / "val.jsonl", val_rows)
    write_jsonl(out_dir / "test.jsonl", test_rows)
    write_jsonl(out_dir / "test_asr_noisy.jsonl", test_noisy)

    stats = {
        "raw_counts": {"ds1_dedup": len(ds1), "ds2_dedup": len(ds2), "ds3_spoken": len(ds3), "total_unique": len(all_rows)},
        "splits": {
            "train_clean": len(train_base),
            "train_augmented": len(train_aug),
            "val": len(val_rows),
            "test": len(test_rows),
            "test_asr_noisy": len(test_noisy),
        },
        "test_breakdown": {
            "scam": sum(1 for r in test_rows if r["is_scam"] == 1),
            "legit": sum(1 for r in test_rows if r["is_scam"] == 0),
            "non_synthetic": sum(1 for r in test_rows if not r["is_synthetic"]),
            "spoken_ds3": sum(1 for r in test_rows if r["source"] == "dataset3_spoken"),
            "hard_negatives": sum(1 for r in test_rows if r["is_hard_negative"]),
        },
    }
    (out_dir / "dataset_stats.json").write_text(json.dumps(stats, indent=2), encoding="utf-8")
    print(json.dumps(stats, indent=2))


if __name__ == "__main__":
    main()
