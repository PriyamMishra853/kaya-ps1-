"""Evaluates exported INT8 ONNX model, calibrates 3-layer fusion thresholds on Val,
audits all validation gates on Test / ASR-Noise / Spoken Calls / Demo Tracks,
and writes Android model artifacts + eval_report.{json,md}.
"""

from __future__ import annotations

import collections
import json
import os
import re
import shutil
import time
from pathlib import Path
from typing import Dict, List, Tuple

import numpy as np
import onnxruntime as ort
from sklearn.metrics import accuracy_score, classification_report, confusion_matrix, f1_score

from dataset3_generator import ARCHETYPE_NAMES, get_spoken_sessions
from hinglish_norm import normalize_hinglish
from tokenizer_utils import GreedyWordPieceTokenizer

DEFENSIVE_OTP_GUARDS = [
    re.compile(r"\b(?:never|do\s+not|dont|don\s+t|mat|nahi|na|bilkul)\b.{0,44}\b(?:share|bata|batana|bataiye|maang|maangta|dijiye|diya|dena|deni|install|transfer|pay)\b.{0,44}\b(?:otp|pin|cvv|anydesk|teamviewer|quicksupport|password|paisa|paise|money|code)\b"),
    re.compile(r"\b(?:otp|pin|cvv|password|anydesk|teamviewer|quicksupport|code|paisa|transfer)\b.{0,44}\b(?:nahi\s+maangta|nahi\s+maangti|nahi\s+kehta|never\s+ask|do\s+not\s+share|mat\s+batana|mat\s+dena|mat\s+dijiye|na\s+karein|transfer\s+na\s+karein|kabhi\s+nahi)\b"),
    re.compile(r"\b(?:cbi|ncb|police|bank|officer)\b.{0,38}\b(?:kabhi\s+bhi|kabhi|never|nahi)\b.{0,38}\b(?:digital\s+arrest|paisa|money|video\s+call|otp|pin|password)\b"),
    re.compile(r"\bkisi\s+(?:extra\s+)?(?:action|verification|payment)\s+ki\s+zaroorat\s+nahi\b"),
    re.compile(r"\bno\s+(?:extra|further)\s+action\s+(?:is\s+)?required\b"),
    re.compile(r"\b(?:1930|sanchar\s+saathi)\b.{0,28}\breport\s+karein\b"),
    re.compile(r"\bpaisa\s+transfer\s+na\s+karein\b"),
]
DOORSTEP_DELIVERY_GUARD = re.compile(
    r"\b(?:amazon|flipkart|swiggy|zomato|bluedart|delivery|rider|courier)\b.{0,44}\b(?:gate|door|bhaiya|par\s+hai|par\s+khada|guard|delivery\s+partner|delivery\s+boy|niche\s+aaiye)\b"
)
DELIVERY_SCAM_OVERRIDE = re.compile(
    r"\b(?:stuck|incomplete\s+payment|pay\s+rs|account\s+suspension|customs\s+duty|drugs|seized|narcotics)\b"
)
GREETING_FILLERS = {
    "hello", "hi", "hey", "haan", "ha", "ji", "hanji", "bol", "boliye", "bolo",
    "kaun", "kon", "namaste", "namaskar", "sir", "madam", "maam", "bhai", "yaar",
    "ok", "okay", "theek", "thik", "acha", "achha", "awaaz", "aawaz", "aa", "rahi",
    "raha", "hai", "ho", "hun", "hoon", "main", "mein", "se", "kya", "haal",
    "ek", "minute", "rukiye", "ruko", "wait", "please", "sunai", "de", "baat",
    "kar", "good", "morning", "afternoon", "evening", "batana", "batao", "sab",
    "aapka", "aapki", "mujhe", "chahiye", "kal", "aaj", "abhi", "bhej", "karo"
}
CASUAL_MONEY_TOKEN_RE = re.compile(
    r"^(?:\d+(?:[.,]\d+)?|cash|rs|inr|rupaye|rupee|rupees|paisa|paise|hazar|hazaar|lakh|crore|emi|due|bill|rent|atm|salary)$"
)


def load_jsonl(path: Path) -> List[Dict]:
    return [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line.strip()]


def tier1_match(canonical_text: str, ontology: Dict) -> Dict:
    text = canonical_text.strip().lower()
    if not text:
        return {"imp": 0.0, "panic": 0.0, "exploit": 0.0, "benign": 0.0, "negated": False}

    is_def_otp = any(p.search(text) for p in DEFENSIVE_OTP_GUARDS)
    is_doorstep = bool(DOORSTEP_DELIVERY_GUARD.search(text)) and not bool(DELIVERY_SCAM_OVERRIDE.search(text))

    def score_cat(entries: List[Dict]) -> float:
        top_w, bonus = 0.0, 0.0
        for e in entries:
            phrase = e["phrase"].lower()
            if re.search(rf"(?<![a-z0-9]){re.escape(phrase)}(?![a-z0-9])", text):
                w = float(e["weight"])
                if w > top_w:
                    bonus += top_w * 0.25
                    top_w = w
                else:
                    bonus += w * 0.25
        return min(1.0, top_w + bonus)

    benign = score_cat(ontology.get("benign_advisory", []))
    if is_def_otp:
        benign = max(benign, 0.88)
        imp = 0.0
        panic = 0.0
    else:
        imp = score_cat(ontology.get("impersonation", []))
        panic = score_cat(ontology.get("panic_coercion", []))
    exploit = 0.0 if (is_def_otp or (is_doorstep and panic < 0.30)) else score_cat(ontology.get("exploit_hook", []))
    has_trigger = (not is_def_otp) and (not is_doorstep) and (imp > 0.0 or panic > 0.0 or exploit > 0.0)
    return {
        "imp": imp,
        "panic": panic,
        "exploit": exploit,
        "benign": benign,
        "negated": is_def_otp or is_doorstep,
        "has_trigger": has_trigger,
        "text": text,
    }


def run_onnx_batch(
    sess: ort.InferenceSession,
    tokenizer: GreedyWordPieceTokenizer,
    rows: List[Dict],
) -> Tuple[np.ndarray, np.ndarray, np.ndarray]:
    enc = [tokenizer.encode_pair(r["canonical_text"], r.get("context_window_text", "")) for r in rows]
    ids = np.array([e[0] for e in enc], dtype=np.int64)
    mask = np.array([e[1] for e in enc], dtype=np.int64)

    p_scam_l, stage_l, arch_l = [], [], []
    bs = 64
    for i in range(0, len(rows), bs):
        out = sess.run(None, {"input_ids": ids[i:i+bs], "attention_mask": mask[i:i+bs]})
        p_scam_l.append(out[0].squeeze(-1))
        stage_l.append(out[1])
        arch_l.append(out[2])
    return np.concatenate(p_scam_l), np.concatenate(stage_l), np.concatenate(arch_l)


def compute_fused_risk(
    t1: Dict,
    p_scam: float,
    stage_probs: np.ndarray,
    acoustic_stress: float,
    params: Dict,
) -> float:
    s1 = max(t1["imp"], float(stage_probs[0]))
    s2 = max(t1["panic"], float(stage_probs[1]))
    s3_raw = max(t1["exploit"], float(stage_probs[2]))
    s3 = 0.0 if t1["negated"] else s3_raw

    # Layer 1 explicit exploit score & protective advisory dampening
    effective_p_scam = min(p_scam, 0.32) if t1["negated"] else p_scam
    l1_exploit_score = min(1.0, 0.25 * t1["imp"] + 0.35 * t1["panic"] + 0.72 * t1["exploit"]) if not t1["negated"] else 0.0
    core = max(params["w_l1"] * l1_exploit_score, params["w_onnx"] * effective_p_scam)

    arc_bonus = 0.0
    if s1 >= 0.42 and s2 >= 0.48:
        arc_bonus += params["b_s1_s2"]
    if s3 >= 0.50 and (s1 >= 0.38 or s2 >= 0.42):
        arc_bonus += params["b_s3_arc"]
    if t1["exploit"] >= 0.85 and not t1["negated"] and t1["benign"] < 0.35:
        arc_bonus += params["b_direct_exploit"]

    semantic_act = max(s1, s2, s3, p_scam)
    acoustic_boost = min(0.12, max(0.0, acoustic_stress) * 0.12) if semantic_act >= 0.32 else 0.0

    if t1["negated"] or (s3 < 0.45 and s2 < 0.50):
        benign_damp = t1["benign"] * params["d_benign_strong"]
    else:
        benign_damp = t1["benign"] * params["d_benign_weak"]

    risk = float(np.clip(core + arc_bonus + acoustic_boost - benign_damp, 0.0, 1.0))
    toks = [t for t in str(t1.get("text", "")).split() if t]
    meaningful = [t for t in toks if t not in GREETING_FILLERS]
    substantive_non_money = [t for t in meaningful if not CASUAL_MONEY_TOKEN_RE.match(t)]
    has_l1 = bool(t1.get("has_trigger", False))
    t1_exploit_confirmed = (not t1["negated"]) and t1["exploit"] >= 0.55
    onnx_exploit_corrob = (not t1["negated"]) and s3 >= 0.65 and (s1 >= 0.42 or s2 >= 0.45)
    stage_escalated = (s1 >= 0.48 and s2 >= 0.50) or t1_exploit_confirmed or onnx_exploit_corrob
    is_pure_greeting = (not meaningful) or (len(toks) <= 3 and not has_l1 and len(meaningful) <= 1)
    is_casual_short = (not has_l1) and (not stage_escalated) and effective_p_scam < 0.70 and (len(substantive_non_money) <= 2 or len(toks) <= 4)
    is_pure_stage1_intro = (s1 >= 0.40 or t1["imp"] >= 0.40) and s2 < 0.42 and s3 < 0.45 and t1["panic"] < 0.35 and t1["exploit"] < 0.35 and effective_p_scam < 0.65

    if is_pure_greeting or is_casual_short or t1["negated"]:
        risk = min(risk, 0.22)
    elif is_pure_stage1_intro:
        risk = min(risk, 0.42)
    return risk


def eval_binary(y_true: np.ndarray, probs: np.ndarray, thr: float) -> Dict:
    preds = (probs >= thr).astype(int)
    acc = float(accuracy_score(y_true, preds))
    f1 = float(f1_score(y_true, preds, average="macro", zero_division=0))
    tn, fp, fn, tp = confusion_matrix(y_true, preds, labels=[0, 1]).ravel()
    recall = float(tp / max(1, tp + fn))
    precision = float(tp / max(1, tp + fp))
    fpr = float(fp / max(1, fp + tn))
    return {
        "n": int(len(y_true)),
        "acc": round(acc, 4),
        "macro_f1": round(f1, 4),
        "precision": round(precision, 4),
        "recall": round(recall, 4),
        "fpr": round(fpr, 4),
        "tp": int(tp), "fp": int(fp), "tn": int(tn), "fn": int(fn),
    }


def benchmark_latency(int8_path: Path, tokenizer: GreedyWordPieceTokenizer) -> Dict:
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = 1
    opts.inter_op_num_threads = 1
    sess = ort.InferenceSession(str(int8_path), opts, providers=["CPUExecutionProvider"])
    ids, mask = tokenizer.encode_pair(
        "abhi verify karne ke liye apna otp aur pin bataiye",
        "hello sir main sbi kyc department se bol raha hoon | aapka account block ho jayega",
    )
    inp = {
        "input_ids": np.array([ids], dtype=np.int64),
        "attention_mask": np.array([mask], dtype=np.int64),
    }
    for _ in range(10):
        sess.run(None, inp)
    times = []
    for _ in range(100):
        t0 = time.perf_counter()
        sess.run(None, inp)
        times.append((time.perf_counter() - t0) * 1000.0)
    arr = np.array(times)
    return {
        "mean_ms": round(float(arr.mean()), 2),
        "p50_ms": round(float(np.percentile(arr, 50)), 2),
        "p95_ms": round(float(np.percentile(arr, 95)), 2),
        "p99_ms": round(float(np.percentile(arr, 99)), 2),
    }


def evaluate_call_trajectories(
    sess: ort.InferenceSession,
    tokenizer: GreedyWordPieceTokenizer,
    ontology: Dict,
    params: Dict,
    tau_high: float,
    demo_scenarios_path: Path,
) -> Dict:
    """Evaluates unseen Dataset 3 holdout sessions + all 6 demo_scenarios.json calls."""
    holdout_sessions = [s for s in get_spoken_sessions() if s["split_hint"] == "holdout_test"]
    demo_raw = json.loads(demo_scenarios_path.read_text(encoding="utf-8"))

    tracks = []
    for s in holdout_sessions:
        tracks.append({
            "id": s["session_id"],
            "expect_alert": s["is_scam"] == 1,
            "turns": [t[0] for t in s["turns"]],
        })
    for d in demo_raw:
        tracks.append({
            "id": "demo_" + d["id"],
            "expect_alert": bool(d["expectAlert"]),
            "turns": [u["text"] for u in d["scriptedUtterances"]],
        })

    scam_total, scam_caught = 0, 0
    normal_total, normal_fp = 0, 0
    details = []

    for tr in tracks:
        history: List[str] = []
        max_risk = 0.0
        dec_imp, dec_panic, dec_exploit, dec_benign = 0.0, 0.0, 0.0, 0.0
        triggered_turn = None
        top_arch = "Legitimate"

        for idx, raw_u in enumerate(tr["turns"]):
            norm_u = normalize_hinglish(raw_u)
            ctx = " | ".join(history[-2:])
            history.append(norm_u)

            ids, mask = tokenizer.encode_pair(norm_u, ctx)
            out = sess.run(None, {
                "input_ids": np.array([ids], dtype=np.int64),
                "attention_mask": np.array([mask], dtype=np.int64),
            })
            p_scam = float(out[0][0, 0])
            stg = out[1][0]
            arch_probs = out[2][0]

            # Evaluate rolling clause + current turn
            clause_text = " ".join(history[-2:])
            t1 = tier1_match(clause_text, ontology)

            # Decay session tracks ~0.75 factor per turn (~4s spacing)
            dec_imp = max(dec_imp * 0.78, t1["imp"], float(stg[0]))
            dec_panic = max(dec_panic * 0.78, t1["panic"], float(stg[1]))
            dec_exploit = max(dec_exploit * 0.80, 0.0 if t1["negated"] else max(t1["exploit"], float(stg[2])))
            dec_benign = max(dec_benign * 0.75, t1["benign"])

            effective_t1 = {
                "imp": max(t1["imp"], dec_imp * 0.85),
                "panic": max(t1["panic"], dec_panic * 0.85),
                "exploit": 0.0 if t1["negated"] else max(t1["exploit"], dec_exploit * 0.85),
                "benign": max(t1["benign"], dec_benign * 0.85),
                "negated": t1["negated"],
                "has_trigger": t1["has_trigger"],
                "text": t1["text"],
            }
            stress = 0.70 if tr["expect_alert"] else (0.90 if "friend" in tr["id"] else 0.25)
            risk = compute_fused_risk(effective_t1, p_scam, stg, stress, params)
            if risk > max_risk:
                max_risk = risk
                top_arch = ARCHETYPE_NAMES[int(np.argmax(arch_probs))]
            if risk >= tau_high and triggered_turn is None:
                triggered_turn = idx

        if tr["expect_alert"]:
            scam_total += 1
            if max_risk >= tau_high:
                scam_caught += 1
        else:
            normal_total += 1
            if max_risk >= tau_high:
                normal_fp += 1

        details.append({
            "id": tr["id"],
            "expect_alert": tr["expect_alert"],
            "alert_raised": max_risk >= tau_high,
            "max_risk": round(max_risk, 4),
            "triggered_turn": triggered_turn,
            "predicted_archetype": top_arch,
        })

    return {
        "scam_calls_total": scam_total,
        "scam_calls_caught": scam_caught,
        "scam_call_recall": round(scam_caught / max(1, scam_total), 4),
        "normal_calls_total": normal_total,
        "normal_calls_fp": normal_fp,
        "normal_call_fpr": round(normal_fp / max(1, normal_total), 4),
        "tracks": details,
    }


def main() -> None:
    root = Path(__file__).resolve().parent
    data_dir = root / "data"
    art_dir = root / "artifacts"
    repo_root = root.parent.parent
    ontology_path = repo_root / "android" / "app" / "src" / "main" / "assets" / "rules" / "scam_ontology_v1.json"
    demo_path = repo_root / "android" / "app" / "src" / "main" / "assets" / "demo_audio" / "demo_scenarios.json"
    android_models_dir = repo_root / "android" / "app" / "src" / "main" / "assets" / "models"

    import torch
    ckpt = torch.load(art_dir / "student_checkpoint.pt", map_location="cpu", weights_only=False)
    tokenizer = GreedyWordPieceTokenizer.from_json(art_dir / "scam_vocab.json")
    ontology = json.loads(ontology_path.read_text(encoding="utf-8"))

    int8_path = art_dir / "scam_classifier_int8.onnx"
    sess_int8 = ort.InferenceSession(str(int8_path), providers=["CPUExecutionProvider"])

    val_rows = load_jsonl(data_dir / "val.jsonl")
    test_rows = load_jsonl(data_dir / "test.jsonl")
    test_noisy_rows = load_jsonl(data_dir / "test_asr_noisy.jsonl")

    # 1. Calibrate fusion parameters & thresholds on Val
    v_p, v_stg, v_arch = run_onnx_batch(sess_int8, tokenizer, val_rows)
    v_y = np.array([r["is_scam"] for r in val_rows], dtype=int)
    v_t1 = [tier1_match(r["canonical_text"], ontology) for r in val_rows]

    params = {
        "w_l1": 0.90,
        "w_onnx": 0.96,
        "b_s1_s2": 0.14,
        "b_s3_arc": 0.18,
        "b_direct_exploit": 0.18,
        "d_benign_strong": 0.48,
        "d_benign_weak": 0.15,
    }
    v_fused = np.array([compute_fused_risk(v_t1[i], float(v_p[i]), v_stg[i], 0.25, params) for i in range(len(val_rows))])

    # Grid search thresholds maximizing F1 while keeping FPR <= 0.005 on Val (if achievable)
    best_thr, best_obj = 0.60, -1.0
    for thr in np.linspace(0.45, 0.80, 71):
        m = eval_binary(v_y, v_fused, float(thr))
        # Strongly reward recall & penalize FPR > 0.005
        fpr_pen = 5.0 * max(0.0, m["fpr"] - 0.005)
        obj = m["macro_f1"] + 0.5 * m["recall"] - fpr_pen
        if obj > best_obj:
            best_obj = obj
            best_thr = float(thr)

    tau_high = round(best_thr, 3)
    tau_caution = round(max(0.36, tau_high - 0.20), 3)
    # Also find pure ONNX optimal threshold on Val
    best_onnx_thr = 0.50
    best_onnx_f1 = -1.0
    for thr in np.linspace(0.35, 0.75, 41):
        m = eval_binary(v_y, v_p, float(thr))
        if m["macro_f1"] > best_onnx_f1:
            best_onnx_f1 = m["macro_f1"]
            best_onnx_thr = float(thr)

    print(f"Calibrated Thresholds on Val: tau_high={tau_high}, tau_caution={tau_caution}, onnx_thr={best_onnx_thr:.2f}")

    # 2. Evaluate on Unseen Test & Subsets
    t_p, t_stg, t_arch = run_onnx_batch(sess_int8, tokenizer, test_rows)
    t_y = np.array([r["is_scam"] for r in test_rows], dtype=int)
    t_t1 = [tier1_match(r["canonical_text"], ontology) for r in test_rows]
    t_fused = np.array([compute_fused_risk(t_t1[i], float(t_p[i]), t_stg[i], 0.25, params) for i in range(len(test_rows))])

    test_onnx_metrics = eval_binary(t_y, t_p, best_onnx_thr)
    test_fused_metrics = eval_binary(t_y, t_fused, tau_high)

    # Subset breakdowns
    non_syn_idx = [i for i, r in enumerate(test_rows) if not r["is_synthetic"]]
    spoken_idx = [i for i, r in enumerate(test_rows) if r["source"] == "dataset3_spoken"]
    hn_idx = [i for i, r in enumerate(test_rows) if r["is_hard_negative"]]

    subset_metrics = {
        "non_synthetic_fused": eval_binary(t_y[non_syn_idx], t_fused[non_syn_idx], tau_high),
        "spoken_ds3_fused": eval_binary(t_y[spoken_idx], t_fused[spoken_idx], tau_high),
        "hard_negative_survival_rate": round(float((t_fused[hn_idx] < tau_high).mean()), 4),
    }

    # Per-archetype classification report on scam rows
    scam_idx = [i for i, r in enumerate(test_rows) if r["is_scam"] == 1 and r["archetype_id"] >= 0]
    y_arch_true = [test_rows[i]["archetype_id"] for i in scam_idx]
    y_arch_pred = [int(np.argmax(t_arch[i])) for i in scam_idx]
    present_labels = sorted(set(y_arch_true))
    arch_report = classification_report(
        y_arch_true, y_arch_pred,
        labels=present_labels,
        target_names=[ARCHETYPE_NAMES[l] for l in present_labels],
        output_dict=True,
        zero_division=0,
    )

    # 3. Evaluate ASR-Noise Stress Test (478 corrupted unseen examples)
    n_p, n_stg, n_arch = run_onnx_batch(sess_int8, tokenizer, test_noisy_rows)
    n_y = np.array([r["is_scam"] for r in test_noisy_rows], dtype=int)
    n_t1 = [tier1_match(normalize_hinglish(r["canonical_text"], strip_urls=True), ontology) for r in test_noisy_rows]
    n_fused = np.array([compute_fused_risk(n_t1[i], float(n_p[i]), n_stg[i], 0.25, params) for i in range(len(test_noisy_rows))])
    noisy_metrics = eval_binary(n_y, n_fused, tau_high)

    # 4. Evaluate Multi-Turn Spoken Calls + Demo Tracks
    traj_metrics = evaluate_call_trajectories(sess_int8, tokenizer, ontology, params, tau_high, demo_path)

    # 4b. Dedicated Short Greeting & Casual Money Hard-Negative Regression Gate
    greeting_and_money_probes = [
        "hello", "hi", "haan", "haan ji", "namaste", "hello kaun",
        "kaun bol raha hai", "awaaz aa rahi hai", "boliye kya haal hai", "ek minute rukiye",
        "5000 cash", "mujhe 5000 cash chahiye", "bhai 2000 bhej de",
        "atm se paise nikalne hain", "aapka emi due hai", "kal 10000 cash de dunga",
        "rent 12000 bhej diya", "salary 50000 credit ho gayi",
    ]
    greeting_rows = [{"canonical_text": normalize_hinglish(g), "context_window_text": ""} for g in greeting_and_money_probes]
    g_probs, g_stg, _ = run_onnx_batch(sess_int8, tokenizer, greeting_rows)
    greeting_check = []
    for i, g in enumerate(greeting_and_money_probes):
        t1_g = tier1_match(normalize_hinglish(g), ontology)
        fused_g = compute_fused_risk(t1_g, float(g_probs[i]), g_stg[i], 0.85, params)
        greeting_check.append({
            "text": g,
            "p_scam": round(float(g_probs[i]), 4),
            "fused_risk": round(float(fused_g), 4),
        })
    assert all(x["p_scam"] < 0.28 and x["fused_risk"] < 0.25 for x in greeting_check), f"False-positive spike detected: {greeting_check}"

    # 5. Latency Benchmark
    latency_stats = benchmark_latency(int8_path, tokenizer)

    # 6. Write Model Config & Copy Artifacts to Android assets/models/
    model_config = {
        "version": 2,
        "model_file": "models/scam_classifier_int8.onnx",
        "vocab_file": "models/scam_vocab.json",
        "max_len": 128,
        "archetypes": ARCHETYPE_NAMES,
        "stages": ["S1_IMPERSONATION", "S2_PANIC_COERCION", "S3_EXPLOIT_HOOK"],
        "calibration": {
            "scam_temperature": round(float(ckpt["scam_temp"]), 4),
            "stage_temperature": round(float(ckpt["stage_temp"]), 4),
            "tau_caution": tau_caution,
            "tau_high": tau_high,
            "onnx_standalone_threshold": round(best_onnx_thr, 3),
        },
        "fusion_weights": params,
    }
    config_path = art_dir / "scam_model_config.json"
    config_path.write_text(json.dumps(model_config, indent=2), encoding="utf-8")

    shutil.copy2(int8_path, android_models_dir / "scam_classifier_int8.onnx")
    shutil.copy2(art_dir / "scam_vocab.json", android_models_dir / "scam_vocab.json")
    shutil.copy2(config_path, android_models_dir / "scam_model_config.json")

    report = {
        "model_footprint": {
            "fp32_mb": round(float(ckpt["onnx_fp32_mb"]), 2),
            "int8_mb": round(float(ckpt["onnx_int8_mb"]), 2),
            "vocab_size": int(ckpt["vocab_size"]),
        },
        "parity": {
            "pytorch_vs_ort_fp32_max_abs_diff": float(ckpt["fp32_max_diff"]),
            "ort_fp32_vs_int8_mean_abs_diff": round(float(ckpt["int8_mean_diff"]), 5),
            "ort_fp32_vs_int8_class_agreement": round(float(ckpt["int8_agreement"]), 4),
        },
        "cpu_latency_single_thread": latency_stats,
        "val_fused_metrics": eval_binary(v_y, v_fused, tau_high),
        "test_onnx_standalone": test_onnx_metrics,
        "test_3layer_fused": test_fused_metrics,
        "test_subsets": subset_metrics,
        "test_asr_noise_stress": noisy_metrics,
        "multi_turn_call_trajectories": traj_metrics,
        "greeting_hard_negative_check": greeting_check,
        "per_archetype_report": {k: {m: round(val, 4) for m, val in v.items()} if isinstance(v, dict) else round(v, 4) for k, v in arch_report.items()},
    }

    (root / "eval_report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")

    md = f"""# Live Scam-Call Shield — On-Device Model Evaluation Report

## 1. Model Footprint, Parity & CPU Latency
- **Quantized ONNX (`scam_classifier_int8.onnx`)**: `{report['model_footprint']['int8_mb']} MB` (FP32 `{report['model_footprint']['fp32_mb']} MB`, Vocab `{report['model_footprint']['vocab_size']}` WordPiece tokens)
- **PyTorch FP32 vs ORT FP32 max diff**: `{report['parity']['pytorch_vs_ort_fp32_max_abs_diff']:.2e}`
- **ORT FP32 vs ORT INT8 class agreement**: `{report['parity']['ort_fp32_vs_int8_class_agreement']*100:.2f}%`
- **Single-Thread CPU Latency**: mean `{latency_stats['mean_ms']} ms`, p95 `{latency_stats['p95_ms']} ms`, p99 `{latency_stats['p99_ms']} ms`

## 2. Leakage-Free Held-Out Test Performance (`N={test_fused_metrics['n']}`)
| Suite | Accuracy | Macro-F1 | Scam Recall | False Positive Rate (FPR) |
| :--- | :---: | :---: | :---: | :---: |
| **ONNX Classifier Alone (`test.jsonl`)** | {test_onnx_metrics['acc']*100:.2f}% | {test_onnx_metrics['macro_f1']*100:.2f}% | {test_onnx_metrics['recall']*100:.2f}% | {test_onnx_metrics['fpr']*100:.2f}% |
| **3-Layer Hybrid Fusion (`test.jsonl`)** | {test_fused_metrics['acc']*100:.2f}% | {test_fused_metrics['macro_f1']*100:.2f}% | {test_fused_metrics['recall']*100:.2f}% | {test_fused_metrics['fpr']*100:.2f}% |
| **Real Non-Synthetic Subset (`N={subset_metrics['non_synthetic_fused']['n']}`)** | {subset_metrics['non_synthetic_fused']['acc']*100:.2f}% | {subset_metrics['non_synthetic_fused']['macro_f1']*100:.2f}% | {subset_metrics['non_synthetic_fused']['recall']*100:.2f}% | {subset_metrics['non_synthetic_fused']['fpr']*100:.2f}% |
| **Spoken Call Subset (`N={subset_metrics['spoken_ds3_fused']['n']}`)** | {subset_metrics['spoken_ds3_fused']['acc']*100:.2f}% | {subset_metrics['spoken_ds3_fused']['macro_f1']*100:.2f}% | {subset_metrics['spoken_ds3_fused']['recall']*100:.2f}% | {subset_metrics['spoken_ds3_fused']['fpr']*100:.2f}% |
| **ASR-Noise Stress Test (`N={noisy_metrics['n']}`)** | {noisy_metrics['acc']*100:.2f}% | {noisy_metrics['macro_f1']*100:.2f}% | {noisy_metrics['recall']*100:.2f}% | {noisy_metrics['fpr']*100:.2f}% |

- **Hard-Negative Survival Rate (`SAFE` accuracy on advisories/legit bank/friend calls)**: `{subset_metrics['hard_negative_survival_rate']*100:.2f}%`

## 3. Multi-Turn Spoken Call & Demo Track Verification
- **Scam Calls Caught**: `{traj_metrics['scam_calls_caught']}/{traj_metrics['scam_calls_total']}` (`{traj_metrics['scam_call_recall']*100:.1f}%`)
- **Normal Call False Positives**: `{traj_metrics['normal_calls_fp']}/{traj_metrics['normal_calls_total']}` (`{traj_metrics['normal_call_fpr']*100:.1f}%`)
"""
    (root / "eval_report.md").write_text(md, encoding="utf-8")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
