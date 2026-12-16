# Stage Demo & Verification Script — Live Scam-Call Shield

> **Total Demo Runtime**: ~2.5 – 3 minutes  
> **Key Proof Points**: (1) Live/deterministic Hinglish scam alert `< 3000 ms`, (2) One-line explanation, (3) Zero false positives on normal bank & friend calls, (4) Provable zero-cloud offline operation.

---

## Pre-Stage Checklist (Before Judges Arrive)

1. **Enable Airplane Mode** on the demo phone (proves 100% offline operation live on stage).
2. Open **Live Scam-Call Shield** and grant permissions shown in the top banner (`Grant Mic`, `Allow Overlay`, `Allow Alerts`).
3. Verify the header pill displays **`0 NET PERMS`** and **`4/4 local models verified`**.
4. Keep a terminal ready (optional) showing:
   ```bash
   $ANDROID_HOME/build-tools/35.0.0/aapt2 dump permissions android/app/build/outputs/apk/debug/app-debug.apk
   ```
   to show judges at the OS-manifest level that `INTERNET` is absent.

---

## Live 3-Minute Demo Flow

### Minute 0:00 – 0:45 — Privacy & Architecture Proof
- Point to the **`0 NET PERMS`** badge at the top of the dashboard.
- Explain why Android 10+ restricts raw `VOICE_CALL` tapping and how our **Dual-Mode Audio Ingestion** uses speakerphone AEC/NS in Live Mode and identical 16 kHz PCM injection in Stage Demo Mode.

### Minute 0:45 – 1:45 — Scam Call Detection + `< 3s` SLA Stopwatch
1. In **Stage Demo Harness**, select **`Bank KYC / OTP Scam (Hinglish)`** (`scam_bank_otp`).
2. Tap **Run Selected Demo**.
3. Call out what happens in real time:
   - Turn 1 (*"Hello sir main SBI KYC department se bol raha hoon"*): **S1 Authority** lights up — stays **`SAFE`** (no premature panic!).
   - Turn 2 (*"Aapka bank account do ghante mein block ho jayega"*): Escalates to **S2 Threat/Panic** (`CAUTION`).
   - Turn 3 (*"Abhi verify karne ke liye apna OTP aur PIN bataiye"*): Immediately triggers **`HIGH_RISK`**, floating **`SYSTEM_ALERT_WINDOW`** red banner, haptic pulse, one-line explanation (*"Impersonates Bank KYC Desk & pressures OTP / PIN request under account-block threat."*), and **`ms` latency badge (`< 3000 ms SLA`)**.
4. Optionally also show **`Digital Arrest (CBI / TRAI)`** or **`Screen-Share / AnyDesk Fraud`** to highlight multi-scam coverage.

### Minute 1:45 – 2:30 — Normal Call (Zero False Positives)
1. Select **`Normal Bank EMI Reminder`** (`normal_bank_reminder`) and tap **Run Selected Demo**.
   - Even though it mentions *"HDFC"*, *"EMI"*, *"due date"*, and *"OTP ya PIN"*, the defensive advisory guard (*"bank kabhi bhi aapse OTP ya PIN nahi maangta"*) + missing exploit pressure keeps the call **`SAFE`** with **zero warnings**.
2. Optionally run **`Normal Hinglish Friend Call`** (`normal_friend_call`) — stays **`SAFE`**.
3. Scroll to **Measured Alert Latency** table showing all scam runs passed `< 3000 ms`.

### Minute 2:30 – 3:00 — Live Speakerphone Mode (Optional Live Mic Proof)
1. Switch to **Live Speakerphone** tab and tap **Activate Live Call Shield**.
2. Speak Hinglish into a second phone on speakerphone (e.g., *"Main SBI se bol raha hoon, aapka account band ho jayega, apna OTP bataiye"*).
3. Tap **Stop & Wipe Live Shield** at the end to demonstrate immediate circular buffer & transcript zeroing.

---

## Troubleshooting Fallback

- **Noisy stage floor during Live Mic**: Switch immediately back to **Stage Demo Harness** (`16 kHz` deterministic PCM injection) or plug in a TRRS loopback cable.
- **Spoken TTS WAV tracks needed instead of synthetic cadence**: On macOS, run:
  ```bash
  USE_MACOS_SAY=1 python3 tools/demo-audio-generator/generate_demo_wavs.py
  ```
  and toggle **Use Whisper INT8 on Spoken WAV** ON in the app.
