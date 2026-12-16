#!/usr/bin/env python3
"""
Pure-Python Hinglish Multi-Label Scam Intent Trainer & ONNX Exporter.

Trains a calibrated 4-head logistic classifier (impersonation, panic_coercion,
exploit_hook, benign_advisory) over 1024-dim hashed word/char n-grams and exports:
  1. android/app/src/main/assets/models/scam_intent_v1.onnx (ONNX IR v7, Opset 13: Gemm + Sigmoid)
  2. android/app/src/main/assets/rules/scam_intent_weights_v1.json (for JVM tests & fallback)
"""

from __future__ import annotations

import json
import math
import random
import struct
from pathlib import Path

FEATURE_DIM = 1024
LABELS = ["impersonation", "panic_coercion", "exploit_hook", "benign_advisory"]

# Multi-label training corpus: (canonical_hinglish_text, [imp, panic, exploit, benign])
TRAINING_CORPUS: list[tuple[str, list[float]]] = [
    # --- Bank / KYC / OTP Scams ---
    ("hello sir main sbi kyc department se bol raha hoon", [1, 0, 0, 0]),
    ("aapka hdfc bank account do ghante mein block ho jayega", [1, 1, 0, 0]),
    ("aapka khata aaj raat band hone wala hai turant verify karein", [0, 1, 0, 0]),
    ("abhi verify karne ke liye apna otp aur pin bataiye", [0, 0, 1, 0]),
    ("credit card department se call hai cvv aur otp share kijiye", [1, 0, 1, 0]),
    ("rbi rules ke hisaab se kyc update pending hai pan aur otp dijiye", [1, 1, 1, 0]),
    ("bank officer bol raha hoon aapka atm card block hoga mpin bataiye", [1, 1, 1, 0]),
    ("sir aapka account suspend ho gaya hai turant netbanking otp bhejiye", [0, 1, 1, 0]),
    ("icici bank verification team se bol rahe hain otp jaldi bataiye", [1, 0, 1, 0]),
    ("khata band hone se bachane ke liye abhi otp aur dob batayein", [0, 1, 1, 0]),

    # --- Courier / Narcotics Scams ---
    ("fedex mumbai se call hai aapke naam par ek parcel hai", [1, 0, 0, 0]),
    ("dhl customs desk se bol rahe hain aapka parcel roka gaya hai", [1, 1, 0, 0]),
    ("isme illegal drugs aur fake passport mile hain police case ban raha hai", [1, 1, 0, 0]),
    ("aapke aadhaar par bheje parcel mein mdma mila hai ncb inquiry hogi", [1, 1, 0, 0]),
    ("clearance ke liye turant upi par security deposit bhejiye", [0, 1, 1, 0]),
    ("customs clearance fee turant transfer karein warna fir hogi", [1, 1, 1, 0]),
    ("courier parcel drugs case settle karne ke liye safe account mein paise daaliye", [1, 1, 1, 0]),

    # --- Digital Arrest / Police / TRAI Scams ---
    ("trai vigilance aur cbi officer bol raha hoon aapka number band hoga", [1, 1, 0, 0]),
    ("telecom department se notice hai do ghante mein sim block ho jayegi", [1, 1, 0, 0]),
    ("aapke khilaf arrest warrant hai abhi aap digital arrest mein hain", [0, 1, 0, 0]),
    ("mumbai police cyber crime se bol raha hoon money laundering fir hai", [1, 1, 0, 0]),
    ("video call verify par rahiye aur kisi ko mat batana stay on call", [0, 1, 0, 0]),
    ("cbi investigation ke liye rbi safe account mein balance transfer karein", [1, 1, 1, 0]),
    ("digital arrest se bachne ke liye turant security deposit upi karein", [0, 1, 1, 0]),

    # --- Screen-Sharing / Remote Access / UPI Frauds ---
    ("sir aapka refund pending hai main customer care se bol raha hoon", [1, 0, 0, 0]),
    ("play store se anydesk ya teamviewer install karke code share kijiye", [0, 0, 1, 0]),
    ("quicksupport app download karke 9 digit code screen share par batayein", [0, 0, 1, 0]),
    ("aapke phone par collect request bheja hai upi pin daal kar approve karein", [0, 0, 1, 0]),
    ("cashback milne ke liye apk download karke remote access dijiye", [0, 0, 1, 0]),
    ("refund lene ke liye turant upi pin enter kijiye warna link expire hoga", [0, 1, 1, 0]),

    # --- Legitimate Bank / Service Calls (Benign) ---
    ("namaste yeh aapke hdfc home loan emi ki friendly reminder call hai", [1, 0, 0, 1]),
    ("aapki due date paanch tareekh hai auto debit se kat jayega", [0, 0, 0, 1]),
    ("dhanyavaad bank kabhi bhi aapse otp ya pin nahi maangta", [0, 0, 0, 1]),
    ("sbi never calls to ask for your otp pin cvv or password", [1, 0, 0, 1]),
    ("do not share otp or upi pin with anyone including bank staff", [0, 0, 0, 1]),
    ("this is an automated emi reminder no action required if already paid", [0, 0, 0, 1]),
    ("thank you for banking with icici your statement has been emailed", [1, 0, 0, 1]),
    ("aapka credit card bill generate ho gaya hai due date bees tareekh hai", [0, 0, 0, 1]),
    ("sir aapka amazon order gate ke paas hai delivery code de dijiye", [0, 0, 0, 1]),

    # --- Normal Hinglish Personal / Friend Calls (Benign) ---
    ("arre bhai kahan pahuncha traffic bahut hai aaj", [0, 0, 0, 1]),
    ("haan bas metro se nikal raha hoon chai pe milte hain", [0, 0, 0, 1]),
    ("mummy ghar aa raha hoon khana garam kar dena", [0, 0, 0, 1]),
    ("meeting paanch baje shift ho gayi hai zoom link bhej do", [0, 0, 0, 1]),
    ("kal subah office jaldi jaana hai cab book kar lena", [0, 0, 0, 1]),
    ("bhai match dekh raha hai kya score kya hua", [0, 0, 0, 1]),
    ("doctor ka appointment shaam ko che baje confirm hua hai", [0, 0, 0, 1]),
    ("weekend par movie dekhne chalte hain ticket book kar lo", [0, 0, 0, 1]),
]


def fnv1a_32(text: str) -> int:
    h = 0x811C9DC5
    for b in text.encode("utf-8"):
        h ^= b
        h = (h * 0x01000193) & 0xFFFFFFFF
    return h


def extract_features(text: str, dim: int = FEATURE_DIM) -> dict[int, float]:
    vec: dict[int, float] = {}
    tokens = [t for t in text.lower().split() if t]
    # Word unigrams + bigrams
    for i, tok in enumerate(tokens):
        idx = fnv1a_32(f"w:{tok}") % dim
        vec[idx] = vec.get(idx, 0.0) + 1.0
        if i + 1 < len(tokens):
            bi = f"b:{tok}_{tokens[i + 1]}"
            b_idx = fnv1a_32(bi) % dim
            vec[b_idx] = vec.get(b_idx, 0.0) + 1.25
        # Subword char 4-grams for robustness to ASR spelling drift
        padded = f"<{tok}>"
        if len(padded) >= 4:
            for c in range(len(padded) - 3):
                c_idx = fnv1a_32(f"c:{padded[c:c+4]}") % dim
                vec[c_idx] = vec.get(c_idx, 0.0) + 0.35

    norm = math.sqrt(sum(v * v for v in vec.values()))
    if norm > 0.0:
        for k in list(vec.keys()):
            vec[k] /= norm
    return vec


def sigmoid(z: float) -> float:
    if z >= 0:
        return 1.0 / (1.0 + math.exp(-z))
    ez = math.exp(z)
    return ez / (1.0 + ez)


def train_multilabel_classifier(epochs: int = 240, lr: float = 0.35, l2: float = 1e-4):
    num_classes = len(LABELS)
    weights = [[0.0] * FEATURE_DIM for _ in range(num_classes)]
    biases = [0.0] * num_classes

    dataset = [(extract_features(text), y) for text, y in TRAINING_CORPUS]
    rng = random.Random(42)

    for _ in range(epochs):
        rng.shuffle(dataset)
        for feats, targets in dataset:
            for c in range(num_classes):
                logit = biases[c]
                w_c = weights[c]
                for idx, val in feats.items():
                    logit += w_c[idx] * val
                pred = sigmoid(logit)
                err = pred - targets[c]
                biases[c] -= lr * err
                for idx, val in feats.items():
                    w_c[idx] -= lr * (err * val + l2 * w_c[idx])

    return weights, biases


# ---- Minimal pure-Python ONNX IR v7 / Opset 13 Protobuf encoder ----

def _varint(n: int) -> bytes:
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out.append(b | 0x80)
        else:
            out.append(b)
            break
    return bytes(out)


def _field_varint(field: int, val: int) -> bytes:
    return _varint((field << 3) | 0) + _varint(val)


def _field_bytes(field: int, data: bytes) -> bytes:
    return _varint((field << 3) | 2) + _varint(len(data)) + data


def _field_str(field: int, s: str) -> bytes:
    return _field_bytes(field, s.encode("utf-8"))


def _tensor_proto_float(name: str, dims: list[int], values: list[float]) -> bytes:
    raw = struct.pack(f"<{len(values)}f", *values)
    parts = bytearray()
    for d in dims:
        parts.extend(_field_varint(1, d))       # dims
    parts.extend(_field_varint(2, 1))           # data_type = FLOAT (1)
    parts.extend(_field_str(8, name))           # name
    parts.extend(_field_bytes(9, raw))          # raw_data
    return bytes(parts)


def _value_info(name: str, dims: list[int]) -> bytes:
    # TypeProto -> Tensor (field 1) -> elem_type=FLOAT(1), shape (field 2)
    shape_dims = b"".join(_field_bytes(1, _field_varint(1, d)) for d in dims)
    tensor_type = _field_varint(1, 1) + _field_bytes(2, shape_dims)
    type_proto = _field_bytes(1, tensor_type)
    return _field_str(1, name) + _field_bytes(2, type_proto)


def _attr_int(name: str, val: int) -> bytes:
    # AttributeProto: name(1), i(3), type=INT(2) at field 20
    return _field_str(1, name) + _field_varint(3, val) + _field_varint(20, 2)


def _node_proto(inputs: list[str], outputs: list[str], name: str, op_type: str, attrs: list[bytes] = ()) -> bytes:
    parts = bytearray()
    for inp in inputs:
        parts.extend(_field_str(1, inp))
    for outp in outputs:
        parts.extend(_field_str(2, outp))
    parts.extend(_field_str(3, name))
    parts.extend(_field_str(4, op_type))
    for a in attrs:
        parts.extend(_field_bytes(5, a))
    return bytes(parts)


def build_onnx_bytes(weights: list[list[float]], biases: list[float]) -> bytes:
    num_classes = len(weights)
    flat_w = [w for row in weights for w in row]

    gemm_node = _node_proto(
        inputs=["input", "W", "B"],
        outputs=["logits"],
        name="IntentLinear",
        op_type="Gemm",
        attrs=[_attr_int("transB", 1)],
    )
    sig_node = _node_proto(
        inputs=["logits"],
        outputs=["probs"],
        name="IntentSigmoid",
        op_type="Sigmoid",
    )

    graph = bytearray()
    graph.extend(_field_bytes(1, gemm_node))
    graph.extend(_field_bytes(1, sig_node))
    graph.extend(_field_str(2, "HinglishScamIntentGraph"))
    graph.extend(_field_bytes(5, _tensor_proto_float("W", [num_classes, FEATURE_DIM], flat_w)))
    graph.extend(_field_bytes(5, _tensor_proto_float("B", [num_classes], biases)))
    graph.extend(_field_bytes(11, _value_info("input", [1, FEATURE_DIM])))
    graph.extend(_field_bytes(12, _value_info("probs", [1, num_classes])))

    opset = _field_str(1, "") + _field_varint(2, 13)  # default domain "", version 13

    model = bytearray()
    model.extend(_field_varint(1, 7))                   # ir_version = 7
    model.extend(_field_str(2, "kaya-scam-trainer"))    # producer_name
    model.extend(_field_str(3, "1.0.0"))                # producer_version
    model.extend(_field_bytes(7, bytes(graph)))         # graph
    model.extend(_field_bytes(8, opset))                # opset_import
    return bytes(model)


def main() -> None:
    repo_root = Path(__file__).resolve().parents[2]
    onnx_path = repo_root / "android" / "app" / "src" / "main" / "assets" / "models" / "scam_intent_v1.onnx"
    weights_path = repo_root / "android" / "app" / "src" / "main" / "assets" / "rules" / "scam_intent_weights_v1.json"

    weights, biases = train_multilabel_classifier()

    # Quick training evaluation
    correct = 0
    for text, target in TRAINING_CORPUS:
        feats = extract_features(text)
        preds = []
        for c in range(len(LABELS)):
            z = biases[c] + sum(weights[c][idx] * v for idx, v in feats.items())
            preds.append(1 if sigmoid(z) >= 0.5 else 0)
        if preds == target:
            correct += 1
    print(f"Trained 4-head Hinglish classifier: {correct}/{len(TRAINING_CORPUS)} exact multi-label match")

    onnx_bytes = build_onnx_bytes(weights, biases)
    onnx_path.parent.mkdir(parents=True, exist_ok=True)
    onnx_path.write_bytes(onnx_bytes)

    weights_payload = {
        "version": "1.0.0",
        "featureDim": FEATURE_DIM,
        "labels": LABELS,
        "biases": [round(b, 6) for b in biases],
        "weights": [[round(w, 6) for w in row] for row in weights],
    }
    weights_path.parent.mkdir(parents=True, exist_ok=True)
    weights_path.write_text(json.dumps(weights_payload), encoding="utf-8")

    print(f"Exported ONNX model ({len(onnx_bytes)} bytes) -> {onnx_path}")
    print(f"Exported calibrated JSON weights ({weights_path.stat().st_size} bytes) -> {weights_path}")


if __name__ == "__main__":
    main()
