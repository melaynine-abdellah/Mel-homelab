"""Lezrag's voice for calls: text -> MP3 through ElevenLabs (English and Arabic), or Unreal Speech
(English only) when ElevenLabs is missing or fails. With neither key set, the phone uses its own voice.

Keys live in secrets.env (ELEVENLABS_API_KEY, UNREAL_SPEECH_API_KEY); voices can be changed with
ELEVENLABS_VOICE_ID / UNREAL_VOICE_ID in jarvis.env. Recent phrases are cached so repeated lines
("one moment, checking") are not paid for twice.
"""
from __future__ import annotations

import os
import sys
import threading
from collections import OrderedDict

import requests

ELEVEN_URL = "https://api.elevenlabs.io/v1/text-to-speech/{voice}?output_format=mp3_44100_64"
UNREAL_URL = "https://api.v8.unrealspeech.com/stream"
_cache: OrderedDict[tuple, bytes] = OrderedDict()
_lock = threading.Lock()
CACHE_MAX = 120


class NoVoice(RuntimeError):
    pass


def providers(lang: str) -> list[str]:
    out = []
    if os.environ.get("ELEVENLABS_API_KEY"):
        out.append("elevenlabs")
    if lang == "en" and os.environ.get("UNREAL_SPEECH_API_KEY"):
        out.append("unreal")
    return out


def _eleven(text: str, lang: str) -> bytes:
    # "Brian": a deep, calm, natural male voice (ElevenLabs premade); change with ELEVENLABS_VOICE_ID
    voice = os.environ.get("ELEVENLABS_VOICE_ID", "nPczCjzI2devNBz1zQrb")
    r = requests.post(ELEVEN_URL.format(voice=voice), timeout=20,
                      headers={"xi-api-key": os.environ["ELEVENLABS_API_KEY"], "accept": "audio/mpeg"},
                      json={"text": text, "model_id": os.environ.get("ELEVENLABS_MODEL", "eleven_turbo_v2_5"),
                            "language_code": lang,
                            # steadier and closer to the real voice; no added drama
                            "voice_settings": {"stability": 0.55, "similarity_boost": 0.85, "style": 0.0,
                                               "use_speaker_boost": True, "speed": 0.97}})
    if r.status_code != 200:
        raise RuntimeError(f"elevenlabs {r.status_code}: {r.text[:160]}")
    return r.content


def _unreal(text: str, lang: str) -> bytes:
    r = requests.post(UNREAL_URL, timeout=20,
                      headers={"Authorization": "Bearer " + os.environ["UNREAL_SPEECH_API_KEY"]},
                      json={"Text": text[:1000], "VoiceId": os.environ.get("UNREAL_VOICE_ID", "Noah"),   # male, calm
                            "Bitrate": "64k", "Speed": "0", "Pitch": "1", "Codec": "libmp3lame"})
    if r.status_code != 200 or not r.content:
        raise RuntimeError(f"unreal {r.status_code}: {r.text[:160]}")
    return r.content


def speak(text: str, lang: str) -> tuple[bytes, str]:
    """(mp3, provider). Raises NoVoice when no provider is set up or all of them failed."""
    text = text.strip()[:1200]
    errors = []
    for name in providers(lang):
        key = (name, lang, text)
        with _lock:
            if key in _cache:
                _cache.move_to_end(key)
                return _cache[key], name
        try:
            audio = (_eleven if name == "elevenlabs" else _unreal)(text, lang)
        except Exception as exc:  # out of credit, bad key, outage: try the next one
            errors.append(str(exc)[:200])
            print(f"voice: {name} failed: {str(exc)[:200]}", file=sys.stderr)
            continue
        with _lock:
            _cache[key] = audio
            while len(_cache) > CACHE_MAX:
                _cache.popitem(last=False)
        return audio, name
    raise NoVoice("; ".join(errors) or "no voice provider key is set")
