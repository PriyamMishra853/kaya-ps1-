"""Multi-head compact Transformer for on-device Hinglish scam call classification."""

from __future__ import annotations

import torch
import torch.nn as nn


class MultiHeadScamTransformer(nn.Module):
    """Compact encoder with Dual Pooling (CLS + Masked Mean) and 3 calibrated heads.

    ONNX Graph I/O (onnxruntime-android compatible, Opset 17):
      Inputs:
        input_ids      : int64[B, L]
        attention_mask : int64[B, L]
      Outputs:
        p_scam               : float32[B, 1]
        stage_probs          : float32[B, 3]  -> [S1_IMPERSONATION, S2_PANIC_COERCION, S3_EXPLOIT_HOOK]
        scam_archetype_probs : float32[B, 8]  -> 8-class Indian fraud archetypes
    """

    def __init__(
        self,
        vocab_size: int = 8192,
        max_len: int = 128,
        d_model: int = 384,
        n_layers: int = 4,
        n_heads: int = 6,
        d_ff: int = 1280,
        dropout: float = 0.15,
        num_archetypes: int = 8,
    ) -> None:
        super().__init__()
        self.token_emb = nn.Embedding(vocab_size, d_model, padding_idx=0)
        self.pos_emb = nn.Embedding(max_len, d_model)
        self.emb_norm = nn.LayerNorm(d_model)
        self.emb_drop = nn.Dropout(dropout)

        encoder_layer = nn.TransformerEncoderLayer(
            d_model=d_model,
            nhead=n_heads,
            dim_feedforward=d_ff,
            dropout=dropout,
            activation="gelu",
            batch_first=True,
            norm_first=True,
        )
        self.encoder = nn.TransformerEncoder(encoder_layer, num_layers=n_layers)
        self.final_norm = nn.LayerNorm(d_model)

        self.pool_proj = nn.Sequential(
            nn.Linear(d_model * 2, d_model),
            nn.GELU(),
            nn.Dropout(dropout),
            nn.LayerNorm(d_model),
        )

        # Multi-task classification heads
        self.scam_head = nn.Linear(d_model, 1)
        self.stage_head = nn.Linear(d_model, 3)
        self.archetype_head = nn.Linear(d_model, num_archetypes)

        self._init_weights()

    def _init_weights(self) -> None:
        for module in self.modules():
            if isinstance(module, (nn.Linear, nn.Embedding)):
                nn.init.normal_(module.weight, mean=0.0, std=0.02)
                if isinstance(module, nn.Linear) and module.bias is not None:
                    nn.init.zeros_(module.bias)
        if self.token_emb.padding_idx is not None:
            with torch.no_grad():
                self.token_emb.weight[self.token_emb.padding_idx].zero_()

    def forward_logits(
        self,
        input_ids: torch.Tensor,
        attention_mask: torch.Tensor,
    ) -> tuple[torch.Tensor, torch.Tensor, torch.Tensor]:
        bsz, seq_len = input_ids.shape
        pos_ids = torch.arange(seq_len, device=input_ids.device, dtype=torch.long).unsqueeze(0).expand(bsz, seq_len)

        x = self.token_emb(input_ids) + self.pos_emb(pos_ids)
        x = self.emb_drop(self.emb_norm(x))

        # Torch TransformerEncoder expects True where padded
        src_key_padding_mask = (attention_mask == 0)
        h = self.encoder(x, src_key_padding_mask=src_key_padding_mask)
        h = self.final_norm(h)

        cls_vec = h[:, 0, :]
        mask_f = attention_mask.unsqueeze(-1).to(h.dtype)
        denom = mask_f.sum(dim=1).clamp(min=1.0)
        mean_vec = (h * mask_f).sum(dim=1) / denom

        pooled = self.pool_proj(torch.cat([cls_vec, mean_vec], dim=-1))
        scam_logit = self.scam_head(pooled)
        stage_logits = self.stage_head(pooled)
        archetype_logits = self.archetype_head(pooled)
        return scam_logit, stage_logits, archetype_logits

    def forward(
        self,
        input_ids: torch.Tensor,
        attention_mask: torch.Tensor,
    ) -> tuple[torch.Tensor, torch.Tensor, torch.Tensor]:
        scam_logit, stage_logits, archetype_logits = self.forward_logits(input_ids, attention_mask)
        return scam_logit, stage_logits, archetype_logits


class OnnxCalibratedWrapper(nn.Module):
    """Wraps trained transformer with fitted temperature scaling for ONNX export."""

    def __init__(self, core: MultiHeadScamTransformer, scam_temp: float = 1.0, stage_temp: float = 1.0) -> None:
        super().__init__()
        self.core = core
        self.register_buffer("scam_temp", torch.tensor([float(scam_temp)], dtype=torch.float32))
        self.register_buffer("stage_temp", torch.tensor([float(stage_temp)], dtype=torch.float32))

    def forward(
        self,
        input_ids: torch.Tensor,
        attention_mask: torch.Tensor,
    ) -> tuple[torch.Tensor, torch.Tensor, torch.Tensor]:
        scam_logit, stage_logits, archetype_logits = self.core.forward_logits(input_ids, attention_mask)
        p_scam = torch.sigmoid(scam_logit / self.scam_temp)
        stage_probs = torch.sigmoid(stage_logits / self.stage_temp)
        scam_archetype_probs = torch.softmax(archetype_logits, dim=-1)
        return p_scam, stage_probs, scam_archetype_probs
