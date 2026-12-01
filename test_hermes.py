#!/usr/bin/env python3
"""Tes cepat Hermes (OpenAI-compatible) — tanpa server/VPS.

Pakai (key JANGAN ditulis di file ini, pakai env):
  HERMES_API_KEY=sk-or-v1-... python3 test_hermes.py
  # opsional, default = OpenRouter free Hermes:
  HERMES_BASE_URL=https://openrouter.ai/api/v1 \
  HERMES_MODEL=nousresearch/hermes-3-llama-3.1-405b:free \
  python3 test_hermes.py

Keluar 0 = Hermes menjawab. Bukan 0 = cek base URL / model / key.
"""
import json
import os
import sys
import urllib.request

base = os.environ.get("HERMES_BASE_URL", "https://openrouter.ai/api/v1").rstrip("/")
model = os.environ.get("HERMES_MODEL", "nousresearch/hermes-3-llama-3.1-405b:free")
key = os.environ.get("HERMES_API_KEY", "")
if not key:
    print("HERMES_API_KEY belum diisi. Buat gratis di https://openrouter.ai/keys lalu ulangi dengan env di atas.")
    sys.exit(2)

body = json.dumps({
    "model": model,
    "messages": [{"role": "user", "content": "Jawab singkat dalam Bahasa Indonesia: Hermes sudah terpasang?"}],
    "temperature": 0.3,
}).encode("utf-8")
req = urllib.request.Request(
    f"{base}/chat/completions", data=body,
    headers={"Content-Type": "application/json", "Authorization": f"Bearer {key}"},
    method="POST",
)
try:
    with urllib.request.urlopen(req, timeout=120) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    print("OK — Hermes menjawab:")
    print(data["choices"][0]["message"]["content"].strip())
except Exception as e:  # noqa: BLE001 - tampilkan pesan server apa adanya untuk debug
    print(f"GAGAL: {e}")
    sys.exit(1)
