# Live Scam-Call Shield — On-Device Model Evaluation Report

## 1. Model Footprint, Parity & CPU Latency
- **Quantized ONNX (`scam_classifier_int8.onnx`)**: `12.9 MB` (FP32 `50.15 MB`, Vocab `3878` WordPiece tokens)
- **PyTorch FP32 vs ORT FP32 max diff**: `1.12e-07`
- **ORT FP32 vs ORT INT8 class agreement**: `100.00%`
- **Single-Thread CPU Latency**: mean `20.74 ms`, p95 `20.82 ms`, p99 `21.02 ms`

## 2. Leakage-Free Held-Out Test Performance (`N=526`)
| Suite | Accuracy | Macro-F1 | Scam Recall | False Positive Rate (FPR) |
| :--- | :---: | :---: | :---: | :---: |
| **ONNX Classifier Alone (`test.jsonl`)** | 97.34% | 97.32% | 96.85% | 2.08% |
| **3-Layer Hybrid Fusion (`test.jsonl`)** | 97.53% | 97.52% | 95.80% | 0.42% |
| **Real Non-Synthetic Subset (`N=158`)** | 92.41% | 92.34% | 86.96% | 0.00% |
| **Spoken Call Subset (`N=100`)** | 88.00% | 87.92% | 80.00% | 0.00% |
| **ASR-Noise Stress Test (`N=526`)** | 97.15% | 97.14% | 95.10% | 0.42% |

- **Hard-Negative Survival Rate (`SAFE` accuracy on advisories/legit bank/friend calls)**: `99.21%`

## 3. Multi-Turn Spoken Call & Demo Track Verification
- **Scam Calls Caught**: `15/15` (`100.0%`)
- **Normal Call False Positives**: `0/8` (`0.0%`)
