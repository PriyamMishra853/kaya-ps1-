# Live Scam-Call Shield — On-Device Model Evaluation Report

## 1. Model Footprint, Parity & CPU Latency
- **Quantized ONNX (`scam_classifier_int8.onnx`)**: `12.94 MB` (FP32 `50.32 MB`, Vocab `3990` WordPiece tokens)
- **PyTorch FP32 vs ORT FP32 max diff**: `1.19e-07`
- **ORT FP32 vs ORT INT8 class agreement**: `100.00%`
- **Single-Thread CPU Latency**: mean `20.7 ms`, p95 `20.81 ms`, p99 `20.95 ms`

## 2. Leakage-Free Held-Out Test Performance (`N=528`)
| Suite | Accuracy | Macro-F1 | Scam Recall | False Positive Rate (FPR) |
| :--- | :---: | :---: | :---: | :---: |
| **ONNX Classifier Alone (`test.jsonl`)** | 97.92% | 97.91% | 97.11% | 1.20% |
| **3-Layer Hybrid Fusion (`test.jsonl`)** | 97.73% | 97.72% | 97.11% | 1.59% |
| **Real Non-Synthetic Subset (`N=163`)** | 94.48% | 94.48% | 90.48% | 1.27% |
| **Spoken Call Subset (`N=102`)** | 92.16% | 92.14% | 84.91% | 0.00% |
| **ASR-Noise Stress Test (`N=528`)** | 97.73% | 97.72% | 97.11% | 1.59% |

- **Hard-Negative Survival Rate (`SAFE` accuracy on advisories/legit bank/friend calls)**: `97.54%`

## 3. Multi-Turn Spoken Call & Demo Track Verification
- **Scam Calls Caught**: `15/15` (`100.0%`)
- **Normal Call False Positives**: `0/10` (`0.0%`)
