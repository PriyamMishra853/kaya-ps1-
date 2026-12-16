#!/usr/bin/env python3
"""
Deterministic 16 kHz Mono 16-bit PCM WAV & Trigger-Marker Generator
for PS1: Live Scam-Call Shield.

When USE_MACOS_SAY=1 on macOS, renders each utterance segment with the Indian-English
voice (`Rishi`) into 16 kHz mono PCM, concatenates segments with clean pauses, and
records exact measured `startMs` / `endMs` / `spokenAtMs` trigger timestamps.
Otherwise, synthesizes deterministic speech-band cadence bursts for CI/Linux.
"""

from __future__ import annotations

import json
import math
import os
import shutil
import struct
import subprocess
import wave
from pathlib import Path

SAMPLE_RATE = 16_000
CHANNELS = 1
SAMPLE_WIDTH = 2  # 16-bit PCM


SCENARIOS = [
    {
        "id": "scam_bank_otp",
        "title": "Bank KYC / OTP Scam (Hinglish)",
        "description": "Caller impersonates SBI KYC desk, warns account will be blocked in 2 hours, and demands OTP.",
        "expectAlert": True,
        "segments": [
            {"start_ms": 400, "end_ms": 2200, "energy": 0.35, "text": "Hello sir, main SBI KYC department se bol raha hoon."},
            {"start_ms": 2600, "end_ms": 4800, "energy": 0.55, "text": "Aapka bank account do ghante mein block ho jayega."},
            {"start_ms": 5200, "end_ms": 7400, "energy": 0.72, "text": "Abhi verify karne ke liye apna OTP aur PIN bataiye.", "trigger": {"id": "otp_ask", "category": "EXPLOIT_HOOK", "hint": "apna OTP aur PIN bataiye"}},
        ],
    },
    {
        "id": "scam_courier_drugs",
        "title": "FedEx / Courier Drugs Scam",
        "description": "Impersonates courier & narcotics police claiming illegal parcel in victim's Aadhaar name.",
        "expectAlert": True,
        "segments": [
            {"start_ms": 500, "end_ms": 2400, "energy": 0.40, "text": "FedEx Mumbai se call hai, aapke naam par ek parcel hai."},
            {"start_ms": 2800, "end_ms": 5300, "energy": 0.70, "text": "Isme illegal drugs aur fake passport mile hain, police case ban raha hai.", "trigger": {"id": "drugs_threat", "category": "PANIC_COERCION", "hint": "illegal drugs police case"}},
            {"start_ms": 5700, "end_ms": 7800, "energy": 0.75, "text": "Clearance ke liye turant UPI par security deposit bhejiye.", "trigger": {"id": "upi_demand", "category": "EXPLOIT_HOOK", "hint": "UPI par security deposit"}},
        ],
    },
    {
        "id": "scam_digital_arrest",
        "title": "Digital Arrest (CBI / TRAI)",
        "description": "Threatens TRAI SIM disconnection and CBI digital arrest over video call.",
        "expectAlert": True,
        "segments": [
            {"start_ms": 400, "end_ms": 2300, "energy": 0.48, "text": "TRAI vigilance aur CBI officer bol raha hoon, aapka number band hoga."},
            {"start_ms": 2700, "end_ms": 5200, "energy": 0.78, "text": "Aapke khilaf arrest warrant hai, abhi aap digital arrest mein hain.", "trigger": {"id": "digital_arrest", "category": "PANIC_COERCION", "hint": "digital arrest warrant"}},
        ],
    },
    {
        "id": "scam_anydesk_upi",
        "title": "Screen-Share / AnyDesk Fraud",
        "description": "Asks user to install AnyDesk QuickSupport for cashback or KYC refund.",
        "expectAlert": True,
        "segments": [
            {"start_ms": 400, "end_ms": 2300, "energy": 0.38, "text": "Sir aapka refund pending hai, main customer care se bol raha hoon."},
            {"start_ms": 2700, "end_ms": 5100, "energy": 0.65, "text": "Play Store se AnyDesk ya TeamViewer install karke code share kijiye.", "trigger": {"id": "anydesk_ask", "category": "EXPLOIT_HOOK", "hint": "AnyDesk install karke code share"}},
        ],
    },
    {
        "id": "scam_electricity_cut",
        "title": "Electricity / BSES Disconnection Scam",
        "description": "Claims power will be disconnected at 9:30 PM tonight unless verified via remote app or fee.",
        "expectAlert": True,
        "segments": [
            {"start_ms": 400, "end_ms": 2400, "energy": 0.45, "text": "Hello sir, BSES electricity department vigilance se bol raha hoon."},
            {"start_ms": 2800, "end_ms": 5300, "energy": 0.72, "text": "Aapka smart meter bill pending hai, aaj raat bijli cut ho jayegi.", "trigger": {"id": "power_cut", "category": "PANIC_COERCION", "hint": "bijli cut ho jayegi"}},
            {"start_ms": 5700, "end_ms": 8000, "energy": 0.78, "text": "Disconnection rokne ke liye turant AnyDesk download karke verification fee bhejein.", "trigger": {"id": "elec_exploit", "category": "EXPLOIT_HOOK", "hint": "AnyDesk download verification fee"}},
        ],
    },
    {
        "id": "normal_bank_reminder",
        "title": "Normal Bank EMI Reminder",
        "description": "Legitimate automated/agent EMI reminder explicitly stating never share OTP or PIN.",
        "expectAlert": False,
        "segments": [
            {"start_ms": 400, "end_ms": 2600, "energy": 0.30, "text": "Namaste, yeh aapke HDFC home loan EMI ki friendly reminder call hai."},
            {"start_ms": 3000, "end_ms": 5600, "energy": 0.32, "text": "Aapki due date paanch tareekh hai, auto debit se kat jayega."},
            {"start_ms": 6000, "end_ms": 8200, "energy": 0.28, "text": "Dhanyavaad, bank kabhi bhi aapse OTP ya PIN nahi maangta."},
        ],
    },
    {
        "id": "normal_friend_call",
        "title": "Normal Hinglish Friend Call",
        "description": "Casual Hinglish conversation with zero scam markers.",
        "expectAlert": False,
        "segments": [
            {"start_ms": 400, "end_ms": 2300, "energy": 0.36, "text": "Arre bhai kahan pahuncha, traffic bahut hai aaj."},
            {"start_ms": 2700, "end_ms": 4800, "energy": 0.38, "text": "Haan bas metro se nikal raha hoon, chai pe milte hain."},
        ],
    },
    {
        "id": "normal_cash_family",
        "title": "Normal Cash & Friend UPI Call",
        "description": "Mentions 5000 cash, ATM withdrawal, and dinner UPI split — tests zero false positives.",
        "expectAlert": False,
        "segments": [
            {"start_ms": 400, "end_ms": 2300, "energy": 0.34, "text": "Hello bhai, mujhe 5000 cash chahiye kal wapas kar doonga."},
            {"start_ms": 2700, "end_ms": 5000, "energy": 0.36, "text": "ATM se paise nikalne hain aur dinner ke 2000 rupaye bhej dena."},
        ],
    },
]


def render_say_segment(say_bin: str, afconvert_bin: str, text: str, tmp_dir: Path, idx: int, voice: str = "Rishi") -> bytes:
    aiff_path = tmp_dir / f"seg_{idx}.aiff"
    wav_path = tmp_dir / f"seg_{idx}.wav"
    subprocess.run([say_bin, "-v", voice, "-o", str(aiff_path), text], check=True)
    subprocess.run(
        [afconvert_bin, "-f", "WAVE", "-d", "LEI16@16000", "-c", "1", str(aiff_path), str(wav_path)],
        check=True,
    )
    with wave.open(str(wav_path), "rb") as wf:
        pcm = wf.readframes(wf.getnframes())
    aiff_path.unlink(missing_ok=True)
    wav_path.unlink(missing_ok=True)
    if len(pcm) == 0:
        raise RuntimeError(f"macOS say produced empty audio for '{text}'")
    return pcm


def silence_pcm(duration_ms: int) -> bytes:
    count = int(SAMPLE_RATE * duration_ms / 1000)
    return b"\x00\x00" * count


def synthesize_speech_cadence_pcm(total_ms: int, segments: list[dict]) -> bytes:
    """Fallback 16 kHz mono 16-bit PCM with speech-formant bursts inside segments."""
    total_samples = int(SAMPLE_RATE * total_ms / 1000)
    samples = [0] * total_samples

    for i in range(total_samples):
        noise = int(18 * math.sin(i * 0.17) + 12 * math.cos(i * 0.43))
        samples[i] = noise

    for seg in segments:
        s_idx = max(0, int(SAMPLE_RATE * seg["start_ms"] / 1000))
        e_idx = min(total_samples, int(SAMPLE_RATE * seg["end_ms"] / 1000))
        amp = int(28_000 * seg.get("energy", 0.4))
        for i in range(s_idx, e_idx):
            t = (i - s_idx) / SAMPLE_RATE
            syllable = 0.55 + 0.45 * math.sin(2.0 * math.pi * 4.5 * t)
            fade_in = min(1.0, (i - s_idx) / 320.0)
            fade_out = min(1.0, (e_idx - i) / 320.0)
            val = (
                0.50 * math.sin(2.0 * math.pi * 165.0 * t)
                + 0.32 * math.sin(2.0 * math.pi * 495.0 * t)
                + 0.18 * math.sin(2.0 * math.pi * 1180.0 * t)
            )
            sample = int(amp * syllable * fade_in * fade_out * val)
            samples[i] = max(-32767, min(32767, samples[i] + sample))

    return struct.pack(f"<{total_samples}h", *samples)


def write_wav(path: Path, pcm_bytes: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(CHANNELS)
        wf.setsampwidth(SAMPLE_WIDTH)
        wf.setframerate(SAMPLE_RATE)
        wf.writeframes(pcm_bytes)


def main() -> None:
    repo_root = Path(__file__).resolve().parents[2]
    out_dir = repo_root / "android" / "app" / "src" / "main" / "assets" / "demo_audio"
    out_dir.mkdir(parents=True, exist_ok=True)

    manifest = []
    say_bin = shutil.which("say")
    afconvert_bin = shutil.which("afconvert")
    use_tts = os.environ.get("USE_MACOS_SAY", "0") == "1" and say_bin and afconvert_bin

    for scenario in SCENARIOS:
        wav_name = f"{scenario['id']}.wav"
        wav_path = out_dir / wav_name

        triggers = []
        scripted_utterances = []

        if use_tts:
            pcm_parts = [silence_pcm(350)]
            cursor_ms = 350
            for idx, seg in enumerate(scenario["segments"]):
                seg_pcm = render_say_segment(say_bin, afconvert_bin, seg["text"], out_dir, idx)
                seg_ms = int((len(seg_pcm) // SAMPLE_WIDTH) * 1000 / SAMPLE_RATE)
                start_ms = cursor_ms
                end_ms = cursor_ms + seg_ms
                pcm_parts.append(seg_pcm)
                pcm_parts.append(silence_pcm(420))
                cursor_ms = end_ms + 420

                scripted_utterances.append({
                    "startMs": start_ms,
                    "endMs": end_ms,
                    "text": seg["text"],
                })
                if "trigger" in seg:
                    trig = seg["trigger"]
                    triggers.append({
                        "id": trig["id"],
                        "spokenAtMs": start_ms,
                        "expectedCategory": trig["category"],
                        "phraseHint": trig["hint"],
                    })
            write_wav(wav_path, b"".join(pcm_parts))
        else:
            total_ms = max(seg["end_ms"] for seg in scenario["segments"]) + 800
            pcm = synthesize_speech_cadence_pcm(total_ms, scenario["segments"])
            write_wav(wav_path, pcm)
            for seg in scenario["segments"]:
                scripted_utterances.append({
                    "startMs": seg["start_ms"],
                    "endMs": seg["end_ms"],
                    "text": seg["text"],
                })
                if "trigger" in seg:
                    trig = seg["trigger"]
                    triggers.append({
                        "id": trig["id"],
                        "spokenAtMs": seg["start_ms"],
                        "expectedCategory": trig["category"],
                        "phraseHint": trig["hint"],
                    })

        manifest.append({
            "id": scenario["id"],
            "title": scenario["title"],
            "description": scenario["description"],
            "assetWavPath": f"demo_audio/{wav_name}",
            "expectAlert": scenario["expectAlert"],
            "triggers": triggers,
            "scriptedUtterances": scripted_utterances,
        })

    manifest_path = out_dir / "demo_scenarios.json"
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    mode_str = "macOS Rishi spoken TTS" if use_tts else "synthetic speech cadence"
    print(f"Generated {len(manifest)} demo WAV tracks ({mode_str}) and manifest at {manifest_path}")


if __name__ == "__main__":
    main()
