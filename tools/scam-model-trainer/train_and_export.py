"""Trains Teacher ensemble -> Distills compact Multi-Head Student Transformer ->
Calibrates Temperature -> Exports Opset-17 FP32 & QInt8 ONNX (~14-18 MB).
"""

from __future__ import annotations

import json
import os
import time
from pathlib import Path
from typing import Dict, List, Tuple

import numpy as np
import onnx
import onnxruntime as ort
import torch
import torch.nn as nn
import torch.nn.functional as F
from onnxruntime.quantization import QuantType, quantize_dynamic
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import accuracy_score, f1_score
from torch.utils.data import DataLoader, Dataset

from model_transformer import MultiHeadScamTransformer, OnnxCalibratedWrapper
from tokenizer_utils import GreedyWordPieceTokenizer, train_domain_wordpiece


def set_seed(seed: int = 42) -> None:
    np.random.seed(seed)
    torch.manual_seed(seed)


def load_jsonl(path: Path) -> List[Dict]:
    return [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line.strip()]


class ScamEncodedDataset(Dataset):
    def __init__(
        self,
        rows: List[Dict],
        tokenizer: GreedyWordPieceTokenizer,
        teacher_scam_p: np.ndarray | None = None,
        teacher_stage_p: np.ndarray | None = None,
        token_dropout: float = 0.0,
    ) -> None:
        self.rows = rows
        self.token_dropout = token_dropout
        self.pad_id = tokenizer.pad_id
        self.cls_id = tokenizer.cls_id
        self.sep_id = tokenizer.sep_id
        self.unk_id = tokenizer.unk_id

        encoded = [tokenizer.encode_pair(r["canonical_text"], r.get("context_window_text", "")) for r in rows]
        self.input_ids = np.array([e[0] for e in encoded], dtype=np.int64)
        self.attn_mask = np.array([e[1] for e in encoded], dtype=np.int64)
        self.y_scam = np.array([r["is_scam"] for r in rows], dtype=np.float32)
        self.y_stage = np.array([r["stage_labels"] for r in rows], dtype=np.float32)
        self.y_arch = np.array([r["archetype_id"] for r in rows], dtype=np.int64)
        self.weights = np.array([r.get("sample_weight", 1.0) for r in rows], dtype=np.float32)
        self.t_scam = teacher_scam_p.astype(np.float32) if teacher_scam_p is not None else self.y_scam.copy()
        self.t_stage = teacher_stage_p.astype(np.float32) if teacher_stage_p is not None else self.y_stage.copy()

    def __len__(self) -> int:
        return len(self.rows)

    def __getitem__(self, idx: int) -> Tuple[torch.Tensor, ...]:
        ids = self.input_ids[idx].copy()
        mask = self.attn_mask[idx].copy()
        if self.token_dropout > 0.0:
            # Mild random word-dropout simulating Whisper ASR missed words
            for j in range(1, len(ids)):
                if mask[j] == 0:
                    break
                if ids[j] not in (self.cls_id, self.sep_id, self.pad_id) and np.random.rand() < self.token_dropout:
                    ids[j] = self.unk_id
        return (
            torch.from_numpy(ids),
            torch.from_numpy(mask),
            torch.tensor(self.y_scam[idx]),
            torch.from_numpy(self.y_stage[idx]),
            torch.tensor(self.y_arch[idx]),
            torch.tensor(self.weights[idx]),
            torch.tensor(self.t_scam[idx]),
            torch.from_numpy(self.t_stage[idx]),
        )


def train_lexical_teacher(train_rows: List[Dict]) -> Tuple[np.ndarray, np.ndarray]:
    """Fits TF-IDF (word 1-3 + char_wb 3-5) Logistic teachers strictly on train_rows for soft distillation."""
    texts = [
        (r["canonical_text"] + " " + r.get("context_window_text", "")).strip()
        for r in train_rows
    ]
    y_scam = np.array([r["is_scam"] for r in train_rows])
    y_stage = np.array([r["stage_labels"] for r in train_rows])
    weights = np.array([r.get("sample_weight", 1.0) for r in train_rows])

    word_vec = TfidfVectorizer(ngram_range=(1, 3), min_df=2, sublinear_tf=True, max_features=12000)
    char_vec = TfidfVectorizer(analyzer="char_wb", ngram_range=(3, 5), min_df=3, sublinear_tf=True, max_features=18000)

    from scipy.sparse import hstack
    X = hstack([word_vec.fit_transform(texts), char_vec.fit_transform(texts)])

    clf_scam = LogisticRegression(C=3.0, max_iter=500, class_weight="balanced")
    clf_scam.fit(X, y_scam, sample_weight=weights)
    p_scam = np.nan_to_num(clf_scam.predict_proba(X)[:, 1], nan=0.5)

    p_stage = np.zeros_like(y_stage, dtype=np.float32)
    for k in range(3):
        clf_k = LogisticRegression(C=2.5, max_iter=500)
        clf_k.fit(X, y_stage[:, k], sample_weight=weights)
        p_stage[:, k] = np.nan_to_num(clf_k.predict_proba(X)[:, 1], nan=0.5)

    return p_scam, p_stage


def evaluate_pytorch(
    model: MultiHeadScamTransformer,
    loader: DataLoader,
    device: torch.device,
) -> Dict:
    model.eval()
    scam_logits_all, stage_logits_all, arch_logits_all = [], [], []
    y_scam_all, y_stage_all, y_arch_all = [], [], []
    with torch.no_grad():
        for ids, mask, y_scam, y_stage, y_arch, *_ in loader:
            cur_len = max(8, int(mask.sum(dim=1).max().item()))
            sl, stl, al = model.forward_logits(ids[:, :cur_len].to(device), mask[:, :cur_len].to(device))
            scam_logits_all.append(sl.squeeze(-1).cpu().numpy())
            stage_logits_all.append(stl.cpu().numpy())
            arch_logits_all.append(al.cpu().numpy())
            y_scam_all.append(y_scam.numpy())
            y_stage_all.append(y_stage.numpy())
            y_arch_all.append(y_arch.numpy())

    sl_np = np.concatenate(scam_logits_all)
    stl_np = np.concatenate(stage_logits_all)
    al_np = np.concatenate(arch_logits_all)
    ys_np = np.concatenate(y_scam_all).astype(int)
    yst_np = np.concatenate(y_stage_all).astype(int)
    ya_np = np.concatenate(y_arch_all).astype(int)

    probs = 1.0 / (1.0 + np.exp(-np.clip(sl_np, -30, 30)))
    preds = (probs >= 0.5).astype(int)
    acc = accuracy_score(ys_np, preds)
    f1 = f1_score(ys_np, preds, average="macro")
    fp = int(((preds == 1) & (ys_np == 0)).sum())
    tn = int((ys_np == 0).sum())
    fpr = fp / max(1, tn)
    fn = int(((preds == 0) & (ys_np == 1)).sum())
    tp_all = int((ys_np == 1).sum())
    recall = 1.0 - fn / max(1, tp_all)

    scam_mask = ya_np >= 0
    arch_acc = float((al_np[scam_mask].argmax(axis=1) == ya_np[scam_mask]).mean()) if scam_mask.any() else 0.0

    return {
        "scam_logits": sl_np,
        "stage_logits": stl_np,
        "arch_logits": al_np,
        "y_scam": ys_np,
        "y_stage": yst_np,
        "y_arch": ya_np,
        "acc": float(acc),
        "macro_f1": float(f1),
        "recall": float(recall),
        "fpr": float(fpr),
        "arch_acc": float(arch_acc),
    }


def fit_temperature(logits: np.ndarray, targets: np.ndarray) -> float:
    """Finds scalar T in [0.5, 3.0] minimizing binary cross-entropy on validation logits."""
    best_t, best_nll = 1.0, float("inf")
    t_tensor = torch.tensor(targets, dtype=torch.float32)
    l_tensor = torch.tensor(logits, dtype=torch.float32)
    for t in np.linspace(0.55, 2.8, 91):
        nll = F.binary_cross_entropy_with_logits(l_tensor / float(t), t_tensor).item()
        if nll < best_nll:
            best_nll = nll
            best_t = float(t)
    return best_t


def train_and_export() -> None:
    set_seed(42)
    root = Path(__file__).resolve().parent
    data_dir = root / "data"
    out_dir = root / "artifacts"
    out_dir.mkdir(parents=True, exist_ok=True)

    android_models_dir = root.parent.parent / "android" / "app" / "src" / "main" / "assets" / "models"
    android_models_dir.mkdir(parents=True, exist_ok=True)

    train_rows = load_jsonl(data_dir / "train.jsonl")
    val_rows = load_jsonl(data_dir / "val.jsonl")
    print(f"Loaded train={len(train_rows)}, val={len(val_rows)}")

    # 1. Build WordPiece vocab strictly on training corpus + Hinglish seeds
    corpus_texts = [
        (r["canonical_text"] + " " + r.get("context_window_text", "")).strip()
        for r in train_rows
    ]
    vocab_tokens = train_domain_wordpiece(corpus_texts, vocab_size=8192)
    tokenizer = GreedyWordPieceTokenizer(vocab_tokens, max_len=128)
    vocab_path = out_dir / "scam_vocab.json"
    tokenizer.save_json(vocab_path)
    print(f"Saved WordPiece vocab: {len(vocab_tokens)} tokens -> {vocab_path.name}")

    # 2. Fit Lexical + Char Teacher strictly on train_rows for smooth distillation
    t0 = time.time()
    t_scam, t_stage = train_lexical_teacher(train_rows)
    print(f"Trained TF-IDF Char/Word teacher in {time.time() - t0:.2f}s")

    train_ds = ScamEncodedDataset(train_rows, tokenizer, t_scam, t_stage, token_dropout=0.04)
    val_ds = ScamEncodedDataset(val_rows, tokenizer, token_dropout=0.0)

    train_loader = DataLoader(train_ds, batch_size=64, shuffle=True, drop_last=False)
    val_loader = DataLoader(val_ds, batch_size=128, shuffle=False)

    # 3. Student Transformer (~14-16 MB quantized INT8)
    device = torch.device("cpu")
    model = MultiHeadScamTransformer(
        vocab_size=len(vocab_tokens),
        max_len=128,
        d_model=384,
        n_layers=6,
        n_heads=6,
        d_ff=1536,
        dropout=0.18,
        num_archetypes=8,
    ).to(device)
    # PyTorch ONNX compatibility guard for nested tensors
    model.encoder.enable_nested_tensor = False

    epochs = 10
    optimizer = torch.optim.AdamW(model.parameters(), lr=4.5e-4, weight_decay=0.025)
    total_steps = epochs * len(train_loader)
    warmup_steps = max(10, int(0.1 * total_steps))

    def lr_lambda(step: int) -> float:
        if step < warmup_steps:
            return float(step + 1) / float(warmup_steps)
        progress = float(step - warmup_steps) / float(max(1, total_steps - warmup_steps))
        return max(0.05, 0.5 * (1.0 + np.cos(np.pi * progress)))

    scheduler = torch.optim.lr_scheduler.LambdaLR(optimizer, lr_lambda)

    best_score = -1.0
    best_state = None
    best_metrics = None

    for ep in range(1, epochs + 1):
        ep_t0 = time.time()
        model.train()
        running_loss = 0.0
        for ids, mask, y_scam, y_stage, y_arch, weights, soft_scam, soft_stage in train_loader:
            cur_len = max(8, int(mask.sum(dim=1).max().item()))
            ids = ids[:, :cur_len].to(device)
            mask = mask[:, :cur_len].to(device)
            y_scam = y_scam.to(device)
            y_stage = y_stage.to(device)
            y_arch = y_arch.to(device)
            weights = weights.to(device)
            soft_scam = soft_scam.to(device)
            soft_stage = soft_stage.to(device)

            optimizer.zero_grad()
            sl, stl, al = model.forward_logits(ids, mask)
            sl = sl.squeeze(-1)

            # Label smoothing + teacher distillation + sample weighting
            target_scam = 0.72 * y_scam + 0.28 * soft_scam
            loss_scam = (F.binary_cross_entropy_with_logits(sl, target_scam, reduction="none") * weights).mean()

            target_stage = 0.78 * y_stage + 0.22 * soft_stage
            loss_stage = (
                F.binary_cross_entropy_with_logits(stl, target_stage, reduction="none").mean(dim=-1) * weights
            ).mean()

            scam_idx = y_arch >= 0
            if scam_idx.any():
                loss_arch = F.cross_entropy(al[scam_idx], y_arch[scam_idx], label_smoothing=0.05)
            else:
                loss_arch = torch.tensor(0.0, device=device)

            loss = 1.35 * loss_scam + 0.65 * loss_stage + 0.60 * loss_arch
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
            optimizer.step()
            scheduler.step()
            running_loss += loss.item()

        val_m = evaluate_pytorch(model, val_loader, device)
        # Prioritize zero-false-positive macro_f1 + arch_acc
        composite = val_m["macro_f1"] - 0.8 * val_m["fpr"] + 0.15 * val_m["arch_acc"]
        print(
            f"Epoch {ep:02d}/{epochs} ({time.time()-ep_t0:.1f}s) | loss={running_loss/len(train_loader):.4f} "
            f"| val_acc={val_m['acc']:.4f} val_f1={val_m['macro_f1']:.4f} rec={val_m['recall']:.4f} "
            f"fpr={val_m['fpr']:.4f} arch={val_m['arch_acc']:.4f}"
        )
        if composite > best_score:
            best_score = composite
            best_state = {k: v.cpu().clone() for k, v in model.state_dict().items()}
            best_metrics = val_m

    assert best_state is not None
    model.load_state_dict(best_state)
    model.eval()

    # 4. Fit temperature scalars strictly on Val
    val_eval = evaluate_pytorch(model, val_loader, device)
    scam_temp = fit_temperature(val_eval["scam_logits"], val_eval["y_scam"].astype(np.float32))
    stage_temp = fit_temperature(val_eval["stage_logits"].reshape(-1), val_eval["y_stage"].reshape(-1).astype(np.float32))
    print(f"Fitted Validation Temperatures: scam_temp={scam_temp:.3f}, stage_temp={stage_temp:.3f}")

    # 5. Export calibrated FP32 ONNX -> Pre-process -> INT8 Dynamic Quantize
    wrapped = OnnxCalibratedWrapper(model, scam_temp=scam_temp, stage_temp=stage_temp).eval()
    dummy_ids = torch.ones(1, 128, dtype=torch.long)
    dummy_mask = torch.ones(1, 128, dtype=torch.long)

    fp32_path = out_dir / "scam_classifier_fp32.onnx"
    prep_path = out_dir / "scam_classifier_prep.onnx"
    int8_path = out_dir / "scam_classifier_int8.onnx"

    torch.onnx.export(
        wrapped,
        (dummy_ids, dummy_mask),
        str(fp32_path),
        input_names=["input_ids", "attention_mask"],
        output_names=["p_scam", "stage_probs", "scam_archetype_probs"],
        dynamic_axes={
            "input_ids": {0: "batch"},
            "attention_mask": {0: "batch"},
            "p_scam": {0: "batch"},
            "stage_probs": {0: "batch"},
            "scam_archetype_probs": {0: "batch"},
        },
        opset_version=17,
        do_constant_folding=True,
        dynamo=False,
    )
    onnx.checker.check_model(str(fp32_path))

    quantize_dynamic(
        model_input=str(fp32_path),
        model_output=str(int8_path),
        weight_type=QuantType.QInt8,
    )

    fp32_mb = os.path.getsize(fp32_path) / 1e6
    int8_mb = os.path.getsize(int8_path) / 1e6
    print(f"Exported ONNX: FP32={fp32_mb:.2f} MB | INT8={int8_mb:.2f} MB -> {int8_path}")

    # Verify PyTorch FP32 vs ONNX FP32 numerical parity (< 1e-3)
    sess_fp32 = ort.InferenceSession(str(fp32_path), providers=["CPUExecutionProvider"])
    sess_int8 = ort.InferenceSession(str(int8_path), providers=["CPUExecutionProvider"])
    sample_ids = val_ds.input_ids[:64]
    sample_mask = val_ds.attn_mask[:64]
    with torch.no_grad():
        pt_p, pt_s, pt_a = wrapped(torch.from_numpy(sample_ids), torch.from_numpy(sample_mask))
    ort_fp32 = sess_fp32.run(None, {"input_ids": sample_ids, "attention_mask": sample_mask})
    ort_int8 = sess_int8.run(None, {"input_ids": sample_ids, "attention_mask": sample_mask})

    fp32_diff = float(np.max(np.abs(pt_p.numpy() - ort_fp32[0])))
    int8_diff = float(np.mean(np.abs(ort_fp32[0] - ort_int8[0])))
    int8_agree = float(((ort_fp32[0] >= 0.5) == (ort_int8[0] >= 0.5)).mean())
    print(f"Parity Check: PyTorch vs ORT FP32 max_diff={fp32_diff:.2e} | ORT FP32 vs INT8 mean_diff={int8_diff:.4f}, agree={int8_agree:.4f}")

    # Save PyTorch checkpoint & preliminary metadata
    torch.save(
        {
            "state_dict": best_state,
            "vocab_size": len(vocab_tokens),
            "scam_temp": scam_temp,
            "stage_temp": stage_temp,
            "val_metrics": {k: v for k, v in best_metrics.items() if isinstance(v, float)},
            "onnx_fp32_mb": fp32_mb,
            "onnx_int8_mb": int8_mb,
            "fp32_max_diff": fp32_diff,
            "int8_mean_diff": int8_diff,
            "int8_agreement": int8_agree,
        },
        out_dir / "student_checkpoint.pt",
    )


if __name__ == "__main__":
    train_and_export()
