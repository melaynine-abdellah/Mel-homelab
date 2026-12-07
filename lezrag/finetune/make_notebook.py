"""Builds lezrag_qwen35_finetune.ipynb from the cells below, with convert.py and build.py embedded
(so the notebook needs nothing else). Run after changing either file:  python3 make_notebook.py"""
from __future__ import annotations

import json
from pathlib import Path

HERE = Path(__file__).parent


def md(text: str) -> dict:
    return {"cell_type": "markdown", "metadata": {}, "source": text.strip("\n").splitlines(keepends=True)}


def code(text: str) -> dict:
    return {"cell_type": "code", "metadata": {}, "execution_count": None, "outputs": [],
            "source": text.strip("\n").splitlines(keepends=True)}


CELLS = [
    md("""
# Lezrag: fine-tune Qwen3.5-2B for tool use

**بالعربية:** هذا الدفتر يدرّب Qwen3.5-2B على استدعاء الأدوات والعمل في الطرفية، من بيانات عامة مفتوحة الترخيص، ومن بيانات لزرگ إن رفعتها. في النهاية يحفظ النموذج بصيغة GGUF في Google Drive لتشغيله على study-lab.

**How to run**
1. Runtime → Change runtime type → **T4 GPU** (free) or L4/A100 (faster, and long Lezrag examples fit).
2. Runtime → Run all. Allow Google Drive when asked: checkpoints and the result are saved there, so a dropped session can resume.
3. Optional: put the file from `jarvis dataset export` at `MyDrive/lezrag-ft/lezrag.jsonl` before running.

**Data** (licences checked on each dataset card): ToolACE (Apache-2.0), Hermes function calling v1 (Apache-2.0),
ToolMind cleaned, `synthetic` split only (Apache-2.0), LiteCoder-Terminal-SFT (MIT), and optionally xLAM 60k
(CC-BY-4.0, gated: accept its terms on Hugging Face and add an `HF_TOKEN` secret).

**What it learns:** only the assistant's own answers and tool calls. Tool results, the user's messages and
the tool list are context. Thinking is off (answers are faster on the server's CPU).
"""),
    md("## 1. Install (Unsloth's own install cell for Qwen3.5)"),
    code("""
%%capture
import os, importlib.util
!pip install --upgrade -qqq uv
if importlib.util.find_spec("torch") is None or "COLAB_" in "".join(os.environ.keys()):
    try: import numpy, PIL; _numpy = f"numpy=={numpy.__version__}"; _pil = f"pillow=={PIL.__version__}"
    except: _numpy = "numpy"; _pil = "pillow"
    !uv pip install -qqq \\
        "torch==2.8.0" "triton>=3.3.0" {_numpy} {_pil} torchvision "torchaudio==2.8.0" bitsandbytes xformers==0.0.32.post2 \\
        "unsloth_zoo[base] @ git+https://github.com/unslothai/unsloth-zoo" \\
        "unsloth[base] @ git+https://github.com/unslothai/unsloth"
    !uv pip install -qqq --no-deps "torchcodec==0.7.0"
elif importlib.util.find_spec("unsloth") is None:
    !uv pip install -qqq unsloth
!uv pip install --upgrade --no-deps "tokenizers>=0.22.0,<=0.23.0" trl==0.22.2 unsloth unsloth_zoo
!uv pip install transformers==5.2.0
!unsloth install-kernels
!uv pip install --no-deps --upgrade "torchao>=0.16.0"
!uv pip install -qqq ijson pyarrow
"""),
    md("## 2. Settings"),
    code("""
# How many examples to take from each source (after conversion). Total ≈ 8,600.
MIX = {
    "toolace": 2500,        # multi-turn API use, with results
    "hermes_fc": 1000,      # several calls at once
    "hermes_glaive": 1500,  # short call -> answer dialogues
    "toolmind": 3000,       # multi-step tool chains (synthetic split)
    "litecoder": 600,       # Linux terminal sessions, first 6 steps
    "xlam": 0,              # gated: set e.g. 1500 after accepting its terms and adding HF_TOKEN
}
EPOCHS = 1
LEARNING_RATE = 2e-4
LORA_RANK = 16
SEED = 3407
OUT = "/content/drive/MyDrive/lezrag-ft"     # checkpoints, LoRA and GGUF go here
LEZRAG_EXPORT = f"{OUT}/lezrag.jsonl"        # optional: `jarvis dataset export` from CT 202
"""),
    code("""
from google.colab import drive
try:
    # A window asks for access: allow ALL the permissions it lists (unticking the Drive one makes the mount fail)
    drive.mount("/content/drive", force_remount=True)
except Exception as exc:
    OUT = "/content/lezrag-ft"
    LEZRAG_EXPORT = f"{OUT}/lezrag.jsonl"
    print(f"⚠️ Google Drive didn't mount ({exc}). Saving to {OUT} on this machine instead:")
    print("   training still works, but a dropped session can't resume, and you must download the GGUF")
    print("   from the Files panel before the session ends. To use Drive, re-run this cell and allow all permissions.")
os.makedirs(OUT, exist_ok=True)

import torch
gpu_gb = torch.cuda.get_device_properties(0).total_memory / 2**30
# Lezrag's own examples are ~7,500 tokens (61 tool definitions); they only fit on a bigger GPU.
MAX_LEN = 8192 if gpu_gb >= 22 else 4096
print(f"GPU: {torch.cuda.get_device_name(0)}, {gpu_gb:.0f} GB -> MAX_LEN {MAX_LEN}")
"""),
    md("## 3. Converters (same code as `jarvis/finetune/convert.py` and `build.py`)"),
    code("%%writefile convert.py\n" + (HERE / "convert.py").read_text()),
    code("%%writefile build.py\n" + (HERE / "build.py").read_text()),
    md("## 4. Download and convert the datasets"),
    code("""
import json, random, importlib
import convert as C, build as B
importlib.reload(C); importlib.reload(B)
from datasets import load_dataset
from huggingface_hub import hf_hub_download

rng = random.Random(SEED)
raw = {}   # source -> list of converted examples (a few more than MIX asks: some are dropped as too long)

def take(name, rows, fn, want, extra=1.4):
    out, skipped = [], 0
    for r in rows:
        if len(out) >= int(want * extra) + 5:
            break
        ex = fn(r)
        if ex is None:
            skipped += 1
            continue
        out.append(B.pick_turn(ex, rng))
    raw[name] = out
    print(f"{name:14s} converted {len(out):6d}   skipped {skipped}")

def shuffled(ds):
    return ds.shuffle(seed=SEED)

if MIX["toolace"]:
    take("toolace", shuffled(load_dataset("Team-ACE/ToolACE", split="train")), C.toolace, MIX["toolace"])
if MIX["hermes_fc"]:
    take("hermes_fc", shuffled(load_dataset("NousResearch/hermes-function-calling-v1", "func_calling", split="train")),
         C.hermes, MIX["hermes_fc"])
if MIX["hermes_glaive"]:
    take("hermes_glaive", shuffled(load_dataset("NousResearch/hermes-function-calling-v1", "glaive_func_calling", split="train")),
         C.hermes, MIX["hermes_glaive"])
if MIX["toolmind"]:
    import pyarrow.parquet as pq, pyarrow.compute as pc
    path = hf_hub_download("AmanPriyanshu/tool-reasoning-sft-TOOLS-ToolMind-data-cleaned-rectified", "data.parquet",
                           repo_type="dataset")
    table = pq.read_table(path)
    table = table.filter(pc.equal(table["split"], "synthetic"))
    idx = list(range(table.num_rows)); rng.shuffle(idx)
    col = table.column("messages")
    take("toolmind", ({"messages": col[i].as_py()} for i in idx), C.toolmind, MIX["toolmind"])
    del table, col
if MIX["litecoder"]:
    import ijson
    path = hf_hub_download("Lite-Coder/LiteCoder-Terminal-SFT", "litecoder-sft.json", repo_type="dataset")
    pool = []
    with open(path, "rb") as f:                      # 1.2 GB: stream it, keep a random sample
        for n, item in enumerate(ijson.items(f, "item", use_float=True)):
            if len(pool) < MIX["litecoder"] * 3:
                pool.append(item)
            else:
                j = rng.randrange(n + 1)
                if j < len(pool):
                    pool[j] = item
    take("litecoder", pool, lambda r: C.litecoder(r, max_chars=int(MAX_LEN * 2.6)), MIX["litecoder"], extra=3.0)
    del pool
if MIX["xlam"]:
    from google.colab import userdata
    take("xlam", shuffled(load_dataset("Salesforce/xlam-function-calling-60k", split="train",
                                       token=userdata.get("HF_TOKEN"))), C.xlam, MIX["xlam"])

lezrag_test = []
if os.path.exists(LEZRAG_EXPORT):
    lz = [C.lezrag(json.loads(l)) for l in open(LEZRAG_EXPORT, encoding="utf-8") if l.strip()]
    lz = [x for x in lz if x]
    lezrag_test = [x for x in lz if x.get("split") == "test"]      # never trained on: used to check the model
    raw["lezrag"] = [B.pick_turn(x, rng) for x in lz if x.get("split") != "test"]
    MIX["lezrag"] = len(raw["lezrag"])
    print(f"lezrag         train {len(raw['lezrag'])}   test {len(lezrag_test)}")
else:
    print("no Lezrag export found (optional):", LEZRAG_EXPORT)
"""),
    md("## 5. Load Qwen3.5-2B with LoRA"),
    code("""
# Text-only training: the language-model path from Unsloth's Qwen3.5 fine-tuning guide
from unsloth import FastLanguageModel

model, tokenizer = FastLanguageModel.from_pretrained(
    model_name = "unsloth/Qwen3.5-2B",
    max_seq_length = MAX_LEN,
    load_in_4bit = False,          # Unsloth advises against 4-bit (QLoRA) training for Qwen3.5
    load_in_16bit = True,
    full_finetuning = False,
)
model = FastLanguageModel.get_peft_model(
    model,
    r = LORA_RANK,
    target_modules = ["q_proj", "k_proj", "v_proj", "o_proj", "gate_proj", "up_proj", "down_proj"],
    lora_alpha = LORA_RANK,
    lora_dropout = 0,
    bias = "none",
    use_gradient_checkpointing = "unsloth",
    random_state = SEED,
    max_seq_length = MAX_LEN,
)
text_tok = getattr(tokenizer, "tokenizer", tokenizer)   # the processor wraps the text tokenizer
"""),
    md("## 6. Render with the chat template and mark what the model learns"),
    code("""
def render(messages, tools):
    for t in (text_tok, tokenizer):
        try:
            return t.apply_chat_template(messages, tools=tools or None, tokenize=False, add_generation_prompt=False)
        except (ValueError, AttributeError):
            continue
    raise RuntimeError("no chat template")

def encode(text):
    e = text_tok(text, add_special_tokens=False, return_offsets_mapping=True)
    return e["input_ids"], e["offset_mapping"]

rows, report = [], []
for name, exs in raw.items():
    kept, too_long, empty = [], 0, 0
    for ex in exs:
        if len(kept) >= MIX.get(name, 0):
            break
        try:
            r = B.to_row(ex, render, encode, MAX_LEN)
        except Exception:
            r = None
        if r is None:
            too_long += 1
            continue
        kept.append(r)
    rows += kept
    n = max(1, len(kept))
    report.append((name, len(kept), too_long, sum(r["n_tokens"] for r in kept) // n, sum(r["n_learned"] for r in kept) // n))
print(f"{'source':14s} {'kept':>6s} {'dropped':>8s} {'avg tokens':>11s} {'avg learned':>12s}")
for name, k, d, t, l in report:
    print(f"{name:14s} {k:6d} {d:8d} {t:11d} {l:12d}")
print("total", len(rows))

# check one example: what the model sees, and the part it learns
r0 = rows[0]
print("\\n--- learned part of the first example:\\n", text_tok.decode([t for t, l in zip(r0["input_ids"], r0["labels"]) if l != -100])[:800])

from datasets import Dataset
rng.shuffle(rows)
train_ds = Dataset.from_list([{k: r[k] for k in ("input_ids", "attention_mask", "labels")} for r in rows])
"""),
    md("## 7. Train (checkpoints go to Drive; re-running resumes)"),
    code("""
import glob
from trl import SFTTrainer, SFTConfig
from transformers import DataCollatorForSeq2Seq

FastLanguageModel.for_training(model)
trainer = SFTTrainer(
    model = model,
    tokenizer = text_tok,
    data_collator = DataCollatorForSeq2Seq(text_tok, padding=True, label_pad_token_id=-100, pad_to_multiple_of=8),
    train_dataset = train_ds,
    args = SFTConfig(
        per_device_train_batch_size = 1,
        gradient_accumulation_steps = 8,
        num_train_epochs = EPOCHS,
        learning_rate = LEARNING_RATE,
        warmup_ratio = 0.03,
        lr_scheduler_type = "cosine",
        logging_steps = 10,
        save_steps = 100,
        save_total_limit = 2,
        optim = "adamw_8bit",
        weight_decay = 0.001,
        seed = SEED,
        output_dir = f"{OUT}/checkpoints",
        report_to = "none",
        remove_unused_columns = False,
        dataset_text_field = "",
        dataset_kwargs = {"skip_prepare_dataset": True},   # rows are already tokenized, with labels
        max_length = MAX_LEN,
    ),
)
resume = bool(glob.glob(f"{OUT}/checkpoints/checkpoint-*"))
print("resuming from Drive" if resume else "starting")
stats = trainer.train(resume_from_checkpoint = resume or None)
print(stats)
"""),
    md("## 8. Quick check: does it call tools in Lezrag's style?"),
    code("""
FastLanguageModel.for_inference(model)

DEMO_TOOLS = [
    {"type": "function", "function": {"name": "list_containers", "description": "List the Proxmox containers with status, RAM and disk use.",
     "parameters": {"type": "object", "properties": {}}}},
    {"type": "function", "function": {"name": "container_logs", "description": "Recent log lines of a container's service.",
     "parameters": {"type": "object", "properties": {"vmid": {"type": "integer"}, "lines": {"type": "integer"}}, "required": ["vmid"]}}},
    {"type": "function", "function": {"name": "restart_container", "description": "Restart a container (reversible; the owner is notified).",
     "parameters": {"type": "object", "properties": {"vmid": {"type": "integer"}, "reason": {"type": "string"}}, "required": ["vmid", "reason"]}}},
]
checks = [([{"role": "user", "content": "Which containers are using the most RAM right now?"}], DEMO_TOOLS),
          ([{"role": "user", "content": "back-dors (CT 200) looks stuck. Show me its last 50 log lines."}], DEMO_TOOLS)]
for ex in lezrag_test[:3]:        # real Lezrag questions it never saw in training
    msgs = ex["messages"][: next(i for i, m in enumerate(ex["messages"]) if m["role"] == "user") + 1]
    checks.append((msgs, ex["tools"]))

for msgs, tools in checks:
    prompt = text_tok.apply_chat_template(msgs, tools=tools, tokenize=False, add_generation_prompt=True)
    ids = text_tok(prompt, return_tensors="pt", add_special_tokens=False).to("cuda")
    out = model.generate(**ids, max_new_tokens=200, do_sample=False)
    print("Q:", msgs[-1]["content"][:200])
    print("A:", text_tok.decode(out[0][ids["input_ids"].shape[1]:], skip_special_tokens=False), "\\n")
"""),
    md("""## 9. Save: LoRA adapter and GGUF (Q4_K_M) to Drive

The GGUF is built on Colab's own disk (about 100 GB free): on the way, the export writes a 16-bit merge and an
f16 GGUF, about 10 GB together, which a free Drive can't hold. Only the final Q4_K_M file goes to Drive."""),
    code("""
import shutil
model.save_pretrained(f"{OUT}/lora")
tokenizer.save_pretrained(f"{OUT}/lora")
BUILD = "/content/gguf_build"
model.save_pretrained_gguf(BUILD, tokenizer, quantization_method = "q4_k_m")
built = glob.glob("/content/gguf_build*/**/*.gguf", recursive = True)
quants = [f for f in built if "q4_k_m" in os.path.basename(f).lower()]
assert quants, f"no Q4_K_M file among {built}"
os.makedirs(f"{OUT}/gguf", exist_ok = True)
dest = f"{OUT}/gguf/lezrag-qwen35-2b.Q4_K_M.gguf"
shutil.copy(quants[0], dest)
print(dest, round(os.path.getsize(dest) / 2**20), "MB")
"""),
    md("""
## Next: try it on study-lab (CT 201)

Copy the `.gguf` file from `MyDrive/lezrag-ft/gguf/` to study-lab, then serve it with llama.cpp:

```bash
llama-server -m lezrag-qwen35-2b.Q4_K_M.gguf --jinja -c 8192 -t 4 --host 0.0.0.0 --port 8090
```

`--jinja` uses the chat template inside the GGUF (the one it was trained with), which is what makes tool calls work.
Then measure it on the questions it never saw (Lezrag's `test` split) before it answers anything real.
"""),
]

nb = {"cells": CELLS, "metadata": {"accelerator": "GPU", "colab": {"gpuType": "T4", "provenance": []},
                                   "kernelspec": {"display_name": "Python 3", "name": "python3"},
                                   "language_info": {"name": "python"}},
      "nbformat": 4, "nbformat_minor": 0}
out = HERE / "lezrag_qwen35_finetune.ipynb"
out.write_text(json.dumps(nb, ensure_ascii=False, indent=1))
print(f"wrote {out} ({len(CELLS)} cells)")
