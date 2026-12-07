"""From converted examples to training rows: pick one turn, render with the model's chat template, and mark
which tokens the model learns (labels) and which are only context (-100).

The model learns only its own answers in the chosen turn: the text and tool calls it writes after the
owner's message, through <|im_end|>. Not the system prompt, the tool list, the owner's messages, the tool
results, or earlier turns. The empty "<think>\n\n</think>\n\n" that Qwen3.5's template puts at the start of
those answers is context too: at run time the template adds it itself (thinking off).

Only the standard library: the tokenizer and the template are passed in.
"""
from __future__ import annotations

import random
import re

IM_START_ASSISTANT = "<|im_start|>assistant\n"
IM_END = "<|im_end|>"
EMPTY_THINK = "<think>\n\n</think>\n\n"
_REAL_USER = re.compile(r"<\|im_start\|>user\n(?!<tool_response>)")


def real_user_turns(messages: list[dict]) -> list[int]:
    return [i for i, m in enumerate(messages) if m["role"] == "user"]


def pick_turn(ex: dict, rng: random.Random) -> dict:
    """Keep the conversation up to the end of one randomly chosen turn (a user message and everything the
    assistant did after it). One turn per conversation: more variety, no near-duplicates."""
    msgs = ex["messages"]
    users = real_user_turns(msgs)
    candidates = []
    for n, u in enumerate(users):
        end = users[n + 1] if n + 1 < len(users) else len(msgs)
        if any(m["role"] == "assistant" for m in msgs[u:end]):
            candidates.append(end)
    if not candidates:
        return ex
    end = rng.choice(candidates)
    out = dict(ex)
    out["messages"] = msgs[:end]
    while out["messages"] and out["messages"][-1]["role"] != "assistant":
        out["messages"] = out["messages"][:-1]          # a turn ends with the assistant's answer
    return out


def train_spans(text: str) -> list[tuple[int, int]]:
    """Character spans of the assistant's answers after the last real user message."""
    last_user = None
    for m in _REAL_USER.finditer(text):
        last_user = m.end()
    if last_user is None:
        return []
    spans = []
    pos = last_user
    while True:
        a = text.find(IM_START_ASSISTANT, pos)
        if a < 0:
            break
        start = a + len(IM_START_ASSISTANT)
        if text.startswith(EMPTY_THINK, start):
            start += len(EMPTY_THINK)
        e = text.find(IM_END, start)
        if e < 0:
            break
        end = e + len(IM_END)
        spans.append((start, end))
        pos = end
    return spans


def label_tokens(ids: list[int], offsets: list[tuple[int, int]], spans: list[tuple[int, int]]) -> list[int]:
    """A token is learned when it lies inside a training span."""
    labels = []
    k = 0
    for tid, (s, e) in zip(ids, offsets):
        while k < len(spans) and spans[k][1] <= s:
            k += 1
        inside = k < len(spans) and s >= spans[k][0] and e <= spans[k][1] and e > s
        labels.append(tid if inside else -100)
    return labels


def to_row(ex: dict, render, encode, max_len: int) -> dict | None:
    """render(messages, tools) -> text; encode(text) -> (ids, offsets). None if too long or nothing to learn."""
    text = render(ex["messages"], ex["tools"])
    spans = train_spans(text)
    if not spans:
        return None
    ids, offsets = encode(text)
    if len(ids) > max_len:
        return None
    labels = label_tokens(ids, offsets, spans)
    if all(l == -100 for l in labels):
        return None
    return {"input_ids": ids, "attention_mask": [1] * len(ids), "labels": labels,
            "source": ex.get("source", ""), "n_tokens": len(ids), "n_learned": sum(l != -100 for l in labels)}
