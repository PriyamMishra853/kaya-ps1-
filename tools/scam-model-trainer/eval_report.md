# Live Scam-Call Shield — On-Device Model Evaluation Report

## 1. Model Footprint, Parity & CPU Latency
- **Quantized ONNX (`scam_classifier_int8.onnx`)**: `12.89 MB` (FP32 `50.13 MB`, Vocab `3865` WordPiece tokens)
- **PyTorch FP32 vs ORT FP32 max diff**: `1.79e-07`
- **ORT FP32 vs ORT INT8 class agreement**: `100.00%`
- **Single-Thread CPU Latency**: mean `20.65 ms`, p95 `20.81 ms`, p99 `20.96 ms`

## 2. Leakage-Free Held-Out Test Performance (`N=521`)
| Suite | Accuracy | Macro-F1 | Scam Recall | False Positive Rate (FPR) |
| :--- | :---: | :---: | :---: | :---: |
| **ONNX Classifier Alone (`test.jsonl`)** | 96.74% | 96.70% | 97.20% | 3.83% |
| **3-Layer Hybrid Fusion (`test.jsonl`)** | 98.46% | 98.45% | 97.55% | 0.43% |
| **Real Non-Synthetic Subset (`N=153`)** | 95.42% | 95.31% | 92.39% | 0.00% |
| **Spoken Call Subset (`N=95`)** | 92.63% | 92.36% | 88.33% | 0.00% |
| **ASR-Noise Stress Test (`N=521`)** | 97.89% | 97.87% | 96.50% | 0.43% |

- **Hard-Negative Survival Rate (`SAFE` accuracy on advisories/legit bank/friend calls)**: `99.17%`

## 3. Multi-Turn Spoken Call & Demo Track Verification
- **Scam Calls Caught**: `15/15` (`100.0%`)
- **Normal Call False Positives**: `0/7` (`0.0%`)
