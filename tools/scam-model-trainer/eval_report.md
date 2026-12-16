# Live Scam-Call Shield — On-Device Model Evaluation Report

## 1. Model Footprint, Parity & CPU Latency
- **Quantized ONNX (`scam_classifier_int8.onnx`)**: `12.94 MB` (FP32 `50.32 MB`, Vocab `3990` WordPiece tokens)
- **PyTorch FP32 vs ORT FP32 max diff**: `2.68e-07`
- **ORT FP32 vs ORT INT8 class agreement**: `100.00%`
- **Single-Thread CPU Latency**: mean `20.6 ms`, p95 `20.69 ms`, p99 `20.76 ms`

## 2. Leakage-Free Held-Out Test Performance (`N=528`)
| Suite | Accuracy | Macro-F1 | Scam Recall | False Positive Rate (FPR) |
| :--- | :---: | :---: | :---: | :---: |
| **ONNX Classifier Alone (`test.jsonl`)** | 97.54% | 97.53% | 97.83% | 2.79% |
| **3-Layer Hybrid Fusion (`test.jsonl`)** | 98.30% | 98.29% | 97.83% | 1.20% |
| **Real Non-Synthetic Subset (`N=163`)** | 96.32% | 96.32% | 92.86% | 0.00% |
| **Spoken Call Subset (`N=102`)** | 94.12% | 94.12% | 88.68% | 0.00% |
| **ASR-Noise Stress Test (`N=528`)** | 98.30% | 98.29% | 97.83% | 1.20% |

- **Hard-Negative Survival Rate (`SAFE` accuracy on advisories/legit bank/friend calls)**: `97.54%`

## 3. Multi-Turn Spoken Call & Demo Track Verification
- **Scam Calls Caught**: `15/15` (`100.0%`)
- **Normal Call False Positives**: `0/10` (`0.0%`)
