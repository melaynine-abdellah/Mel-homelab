"""LLM access through LiteLLM, trying providers in order.

- A provider is skipped when its API key is not set.
- On any error the next one is tried, so a 429 on Groq falls through to Gemini.
- Rate-limit headers are read after each call: when a provider reports almost
  no requests left, it is put on cool-down until its reset time, so Jarvis
  switches before hitting 429.
- Two lists: `models` for everyday chat, `models_complex` for diagnosis.
"""
from __future__ import annotations

import os
import re
import sys
import time

from . import db

# model names are "<provider>/<model>". provider -> (key variable, LiteLLM prefix, API base or None).
# gemini2/gemini3 are extra Gemini keys (separate free quotas); bazaar and orca are OpenAI-compatible routers.
PROVIDERS = {
    "groq": ("GROQ_API_KEY", "groq", None),
    "gemini": ("GEMINI_API_KEY", "gemini", None),
    "gemini2": ("GEMINI_API_KEY_2", "gemini", None),
    "gemini3": ("GEMINI_API_KEY_3", "gemini", None),
    "openrouter": ("OPENROUTER_API_KEY", "openrouter", None),
    "bazaar": ("BAZAARLINK_API_KEY", "openai", "BAZAARLINK_API_BASE=https://api.bazaarlink.ai/v1"),
    "orca": ("ORCA_API_KEY", "openai", "ORCA_API_BASE=https://api.orcarouter.ai/v1"),
}
PROVIDER_KEY = {name: p[0] for name, p in PROVIDERS.items()}
LOW_WATER = 2  # remaining requests at which a provider is rested


class NoProvider(RuntimeError):
    pass


def _provider(model: str) -> str:
    return model.split("/", 1)[0]


def _call_args(model: str) -> dict:
    """LiteLLM arguments for one of our model names: the real model id, its key, and its endpoint."""
    name, rest = model.split("/", 1)
    key_var, prefix, base = PROVIDERS.get(name, ("", name, None))
    args = {"model": f"{prefix}/{rest}"}
    if key_var:
        args["api_key"] = os.environ.get(key_var, "")
    if base:
        var, default = base.split("=", 1)
        args["api_base"] = os.environ.get(var, default)
    return args


def _seconds(v: str) -> float:
    """'2m59.56s' / '7.66s' / '120' -> seconds"""
    total = 0.0
    for num, unit in re.findall(r"(\d+(?:\.\d+)?)\s*(ms|h|m|s)?", str(v)):
        total += float(num) * {"h": 3600, "m": 60, "s": 1, "ms": 0.001}.get(unit or "s", 1)
    return total


def _cooldown_check(provider: str) -> bool:
    with db.connect() as conn:
        until = float(db.kv_get(conn, f"llm.cooldown.{provider}") or 0)
    return time.time() >= until


def _note_limits(provider: str, resp) -> None:
    headers = (getattr(resp, "_hidden_params", {}) or {}).get("additional_headers") or {}
    h = {k.lower().replace("llm_provider-", ""): v for k, v in headers.items()}
    for kind in ("requests", "tokens"):
        remaining = h.get(f"x-ratelimit-remaining-{kind}")
        if remaining is None:
            continue
        try:
            low = float(remaining) <= (LOW_WATER if kind == "requests" else 500)
        except ValueError:
            continue
        if low:
            wait = _seconds(h.get(f"x-ratelimit-reset-{kind}", "60")) or 60
            with db.connect() as conn:
                db.kv_set(conn, f"llm.cooldown.{provider}", str(time.time() + wait))
            print(f"llm: {provider} nearly out of {kind}, resting {wait:.0f}s", file=sys.stderr)


class LLM:
    def __init__(self, models: list[str]):
        self.models = [m for m in models if os.environ.get(PROVIDER_KEY.get(_provider(m), ""), "")]
        self.last_model = ""   # the model that gave the last answer (saved with the run, for training data)

    def complete(self, messages: list[dict], tools: list[dict]):
        if not self.models:
            raise NoProvider(
                "no LLM provider has an API key. Put GROQ_API_KEY (and optionally GEMINI_API_KEY, "
                "OPENROUTER_API_KEY) in /etc/jarvis/secrets.env"
            )
        import litellm  # imported lazily: slow to load, and the monitor never needs it

        litellm.telemetry = False
        litellm.suppress_debug_info = True
        errors: list[str] = []
        for attempt in range(2):
            ready = [m for m in self.models if _cooldown_check(_provider(m))] or self.models
            waits: list[float] = []
            for model in ready:
                try:
                    resp = litellm.completion(
                        **_call_args(model), messages=messages, tools=tools or None,
                        tool_choice="auto" if tools else None, timeout=60, num_retries=0,
                    )
                    _note_limits(_provider(model), resp)
                    self.last_model = model
                    return resp
                except Exception as exc:  # rate limit, outage, bad model name: try the next model
                    text = str(exc)
                    short = f"{type(exc).__name__}: {text[:160]}"
                    errors.append(f"{model}: {short}")
                    print(f"llm: {model} failed ({short}), trying next", file=sys.stderr)
                    m = re.search(r"try again in ([\dhms.]+)", text)
                    if m:
                        waits.append(_seconds(m.group(1)))
            # every model is rate-limited for a short while (per-minute token limits): wait once, retry
            if attempt == 0 and waits and min(waits) <= 65:
                pause = min(waits) + 1
                print(f"llm: all models rate-limited, waiting {pause:.0f}s", file=sys.stderr)
                time.sleep(pause)
                continue
            break
        raise NoProvider("all LLM providers failed:\n  " + "\n  ".join(errors[-6:]))


    def stream(self, messages: list[dict], tools: list[dict]):
        """Like complete(), but yields ("delta", text) while the model writes (and ("thought", text) when
        the provider shares its reasoning), then ("message", full). Falls through to the next model only
        if one fails before saying anything; if all do, complete() (with its rate-limit waits) answers."""
        if not self.models:
            raise NoProvider("no LLM provider has an API key")
        import litellm

        litellm.telemetry = False
        litellm.suppress_debug_info = True
        errors: list[str] = []
        ready = [m for m in self.models if _cooldown_check(_provider(m))] or self.models
        for model in ready:
            chunks, said = [], False
            try:
                resp = litellm.completion(
                    **_call_args(model), messages=messages, tools=tools or None,
                    tool_choice="auto" if tools else None, timeout=60, num_retries=0, stream=True,
                )
                for ch in resp:
                    chunks.append(ch)
                    delta = ch.choices[0].delta if ch.choices else None
                    thought = getattr(delta, "reasoning_content", None) if delta else None
                    if thought:
                        yield "thought", thought
                    text = getattr(delta, "content", None) if delta else None
                    if text:
                        said = True
                        yield "delta", text
                full = litellm.stream_chunk_builder(chunks, messages=messages)
                self.last_model = model
                yield "message", full
                return
            except Exception as exc:
                if said:
                    raise
                short = f"{type(exc).__name__}: {str(exc)[:160]}"
                errors.append(f"{model}: {short}")
                print(f"llm: {model} failed while streaming ({short}), trying next", file=sys.stderr)
        # every model failed before writing anything: the regular call waits out short rate limits
        full = self.complete(messages, tools)
        text = full.choices[0].message.content or ""
        if text:
            yield "delta", text
        yield "message", full


def transcribe(path: str, model: str, language: str = "ar") -> str:
    """Speech to text with Whisper on Groq, in the given language."""
    if not os.environ.get(PROVIDER_KEY.get(_provider(model), ""), ""):
        raise NoProvider(f"{PROVIDER_KEY.get(_provider(model))} is not set: voice needs it")
    import litellm

    with open(path, "rb") as f:
        resp = litellm.transcription(model=model, file=f, language=language)
    return (resp.text or "").strip()
