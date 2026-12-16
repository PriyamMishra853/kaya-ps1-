"""Deterministic WordPiece vocabulary builder & encoder matching Kotlin runtime bit-for-bit."""

from __future__ import annotations

import json
import string
from pathlib import Path
from typing import Dict, List, Tuple

from tokenizers import Tokenizer, models, normalizers, pre_tokenizers, trainers

SPECIAL_TOKENS = ["[PAD]", "[UNK]", "[CLS]", "[SEP]", "[MASK]"]
PAD_ID = 0
UNK_ID = 1
CLS_ID = 2
SEP_ID = 3
MASK_ID = 4


def train_domain_wordpiece(texts: List[str], vocab_size: int = 8192) -> List[str]:
    """Trains a compact WordPiece vocabulary strictly on training texts."""
    tok = Tokenizer(models.WordPiece(unk_token="[UNK]"))
    tok.normalizer = normalizers.Lowercase()
    tok.pre_tokenizer = pre_tokenizers.WhitespaceSplit()

    initial_alpha = list(string.ascii_lowercase + string.digits)
    trainer = trainers.WordPieceTrainer(
        vocab_size=vocab_size,
        min_frequency=2,
        special_tokens=SPECIAL_TOKENS,
        continuing_subword_prefix="##",
        initial_alphabet=initial_alpha,
    )
    tok.train_from_iterator(texts, trainer=trainer)
    vocab = tok.get_vocab()

    # Build index-ordered token list guaranteeing SPECIAL_TOKENS occupy IDs 0..4
    inv = {idx: piece for piece, idx in vocab.items()}
    ordered: List[str] = list(SPECIAL_TOKENS)
    seen = set(SPECIAL_TOKENS)
    for idx in range(len(inv)):
        piece = inv.get(idx)
        if piece and piece not in seen:
            ordered.append(piece)
            seen.add(piece)

    # Ensure single chars & ##chars are always available as subword fallback
    for ch in initial_alpha:
        if ch not in seen:
            ordered.append(ch)
            seen.add(ch)
        cont = f"##{ch}"
        if cont not in seen:
            ordered.append(cont)
            seen.add(cont)

    return ordered[:vocab_size] if len(ordered) >= vocab_size else ordered


class GreedyWordPieceTokenizer:
    """Exact greedy longest-match-first WordPiece encoder mirrored in Kotlin."""

    def __init__(self, tokens: List[str], max_len: int = 128) -> None:
        self.tokens = tokens
        self.vocab: Dict[str, int] = {t: i for i, t in enumerate(tokens)}
        self.max_len = max_len
        self.pad_id = self.vocab.get("[PAD]", 0)
        self.unk_id = self.vocab.get("[UNK]", 1)
        self.cls_id = self.vocab.get("[CLS]", 2)
        self.sep_id = self.vocab.get("[SEP]", 3)

    def _tokenize_word(self, word: str) -> List[int]:
        if not word:
            return []
        if len(word) > 64:
            return [self.unk_id]
        if word in self.vocab:
            return [self.vocab[word]]

        sub_ids: List[int] = []
        start = 0
        n = len(word)
        while start < n:
            end = n
            cur_id = None
            while start < end:
                piece = word[start:end] if start == 0 else "##" + word[start:end]
                if piece in self.vocab:
                    cur_id = self.vocab[piece]
                    break
                end -= 1
            if cur_id is None:
                return [self.unk_id]
            sub_ids.append(cur_id)
            start = end
        return sub_ids

    def encode_text(self, text: str) -> List[int]:
        ids: List[int] = []
        for word in text.lower().split():
            ids.extend(self._tokenize_word(word))
        return ids

    def encode_pair(
        self,
        latest_turn: str,
        context_window_text: str = "",
        max_len: int | None = None,
    ) -> Tuple[List[int], List[int]]:
        limit = max_len or self.max_len
        a_ids = self.encode_text(latest_turn)
        b_ids = self.encode_text(context_window_text) if context_window_text else []

        # Budget: [CLS] + latest_turn + [SEP] + context_window + [SEP]
        max_a = min(len(a_ids), 64 if b_ids else limit - 2)
        a_ids = a_ids[:max_a]
        rem = limit - 3 - len(a_ids) if b_ids else 0
        if b_ids and rem > 0:
            # Keep the MOST RECENT context tail if truncated
            b_ids = b_ids[-rem:]
            seq = [self.cls_id] + a_ids + [self.sep_id] + b_ids + [self.sep_id]
        else:
            seq = [self.cls_id] + a_ids[: (limit - 2)] + [self.sep_id]

        attn = [1] * len(seq)
        pad_len = limit - len(seq)
        if pad_len > 0:
            seq.extend([self.pad_id] * pad_len)
            attn.extend([0] * pad_len)
        return seq[:limit], attn[:limit]

    def save_json(self, path: Path) -> None:
        payload = {
            "version": 1,
            "max_len": self.max_len,
            "vocab_size": len(self.tokens),
            "pad_id": self.pad_id,
            "unk_id": self.unk_id,
            "cls_id": self.cls_id,
            "sep_id": self.sep_id,
            "tokens": self.tokens,
        }
        path.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")

    @classmethod
    def from_json(cls, path: Path) -> "GreedyWordPieceTokenizer":
        payload = json.loads(path.read_text(encoding="utf-8"))
        return cls(tokens=payload["tokens"], max_len=int(payload.get("max_len", 128)))
