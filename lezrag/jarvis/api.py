"""Jarvis HTTP API (FastAPI), port 8080 in container 202.

  GET  /                          the web interface (laptop browser), assets under /static
  GET  /api/chats[/{id}]            saved conversations; PATCH renames, DELETE removes
  POST /approvals/{id}/approve    ntfy "Approve" button (one-time token in ?t=)
  POST /approvals/{id}/deny       ntfy "Deny" button
  POST /api/chat                  {"message", "session"}            Bearer JARVIS_API_TOKEN
  POST /api/voice                 multipart audio + session          Bearer JARVIS_API_TOKEN
  GET  /api/status                server status + active alerts      Bearer JARVIS_API_TOKEN
  GET  /api/approvals             recent approval requests           Bearer JARVIS_API_TOKEN

A background thread also runs queued diagnoses (see diagnose.py).
"""
from __future__ import annotations

import hmac
import json
import os
import re
import tempfile
import threading
import time
from pathlib import Path

from fastapi import Depends, FastAPI, File, Form, Header, HTTPException, UploadFile
from fastapi.responses import FileResponse, HTMLResponse, StreamingResponse
from pydantic import BaseModel

from . import app_api, approvals, diagnose, direct, history, i18n, live, tools, web_api
from . import voice as tts_voice
from .agent import Agent
from .config import settings
from .llm import NoProvider, transcribe
from .i18n import t

WEB = Path(__file__).parent / "web"
app = FastAPI(title="Jarvis", docs_url=None, redoc_url=None, openapi_url=None)


def auth(authorization: str = Header(default="")) -> None:
    token = settings().api_token
    given = authorization.removeprefix("Bearer ").strip()
    if not token or not hmac.compare_digest(given, token):
        raise HTTPException(401, "bad or missing API token")


app.include_router(app_api.router, dependencies=[Depends(auth)])
app.include_router(web_api.router, dependencies=[Depends(auth)])


# --- chat sessions (in memory) ---------------------------------------------------

_sessions: dict[str, tuple[Agent, threading.Lock, float]] = {}
_sessions_lock = threading.Lock()
SESSION_TTL = 3600


def _session(sid: str) -> tuple[Agent, threading.Lock]:
    """The live agent for a conversation; a saved one (after a restart or a long pause) is rebuilt from history."""
    now = time.time()
    with _sessions_lock:
        for k in [k for k, (_, _, ts) in _sessions.items() if now - ts > SESSION_TTL]:
            del _sessions[k]
        if sid in _sessions:
            agent, lock, _ = _sessions[sid]
        else:
            agent, lock = Agent(source="api", direct=True), threading.Lock()
            agent.session = sid
            agent.messages += history.context(sid)
        _sessions[sid] = (agent, lock, now)
    return agent, lock


def _ask_full(sid: str, text: str, role: str = "user", source: str = "app") -> dict:
    """Jarvis's answer plus the approval requests it created on the way (shown as cards).
    Both sides are saved, so the conversation shows up in the history of the app and the web page."""
    sid = sid[:64] or "default"
    agent, lock = _session(sid)
    with lock:
        history.add(sid, role, text, source=source)
        try:
            answer = agent.ask(text)
        except NoProvider as exc:
            raise HTTPException(503, str(exc))
        out = {"answer": answer, "approvals": list(agent.new_approvals), "session": sid, "run": agent.last_run}
        history.add(sid, "assistant", answer, out["approvals"], source=source)
        return out


def _ask(sid: str, text: str) -> str:
    return _ask_full(sid, text)["answer"]


class ChatIn(BaseModel):
    message: str = ""
    session: str = "default"
    source: str = "app"


@app.get("/", response_class=HTMLResponse)
def index():
    return FileResponse(WEB / "index.html")


@app.get("/static/{name}")
def static(name: str):
    path = (WEB / name).resolve()
    if path.parent != WEB.resolve() or not path.is_file():
        raise HTTPException(404, "not found")
    return FileResponse(path, headers={"Cache-Control": "no-cache"})


@app.get("/manifest.webmanifest")
def manifest():
    return FileResponse(WEB / "manifest.webmanifest", media_type="application/manifest+json")


@app.get("/healthz")
def healthz():
    return {"ok": True}


@app.post("/api/chat", dependencies=[Depends(auth)])
def chat(body: ChatIn):
    text = body.message.strip()
    if not text:
        raise HTTPException(400, "empty message")
    return _ask_full(body.session, text[:4000], source=body.source[:8])


class ChatDecisionIn(BaseModel):
    session: str = "default"
    id: str
    approve: bool


@app.post("/api/chat/approval", dependencies=[Depends(auth)])
def chat_approval(body: ChatDecisionIn):
    """The owner approved/denied a request from inside the chat (the app checked the fingerprint).
    Run the decision, then hand the outcome back to Jarvis so it can read the result and go on.
    A command the owner typed in the chat comes back as it is, without the LLM (direct.py)."""
    typed = direct.source_of(body.id) == direct.SOURCE
    try:
        res = approvals.approve(body.id, None) if body.approve else approvals.deny(body.id, None)
    except approvals.ApprovalError as exc:
        raise HTTPException(exc.status, str(exc))
    if typed:
        sid = body.session[:64] or "default"
        answer = direct.decision_text(body.id, res, body.approve)
        agent, lock = _session(sid)
        with lock:
            agent.messages.append({"role": "assistant", "content": answer[:4000]})
            history.add(sid, "assistant", answer, source="app")
        return {"answer": answer, "approvals": [], "session": sid, "run": "", "decision": res}
    if body.approve:
        note = (f"[The owner approved request {body.id}. Status: {res.get('status')}. Result:\n"
                f"{str(res.get('result', ''))[:3000]}]\nExplain the result briefly, and continue if there is a next step.")
    else:
        note = f"[The owner denied request {body.id}. Do not ask for the same thing again; ask them if you need an alternative.]"
    out = _ask_full(body.session, note, role="note")
    out["decision"] = res
    return out

@app.post("/api/web/chat/approval", dependencies=[Depends(auth)])
def web_chat_approval(body: ChatDecisionIn, x_unlock: str = Header(default="")):
    if body.approve:
        web_api.require_unlock(x_unlock)
    return chat_approval(body)


@app.post("/api/chat/reset", dependencies=[Depends(auth)])
def chat_reset(body: ChatIn):
    with _sessions_lock:
        _sessions.pop(body.session[:64] or "default", None)
    return {"ok": True}


class LangIn(BaseModel):
    lang: str


@app.get("/api/lang", dependencies=[Depends(auth)])
def get_lang():
    """The language the owner reads and hears everything in (English by default)."""
    return {"lang": i18n.lang(), "voice": tts_voice.providers(i18n.lang())}


@app.put("/api/lang", dependencies=[Depends(auth)])
def put_lang(body: LangIn):
    try:
        i18n.set_lang(body.lang)
    except ValueError as exc:
        raise HTTPException(400, str(exc))
    return get_lang()


class SpeakIn(BaseModel):
    text: str
    lang: str = ""


@app.post("/api/tts", dependencies=[Depends(auth)])
def tts(body: SpeakIn):
    """Lezrag's call voice as MP3 (ElevenLabs, else Unreal Speech for English). 404: none set up, use the phone's voice."""
    from fastapi.responses import Response

    if not body.text.strip():
        raise HTTPException(400, "empty text")
    try:
        audio, provider = tts_voice.speak(body.text, body.lang or i18n.lang())
    except tts_voice.NoVoice as exc:
        raise HTTPException(404, str(exc))
    return Response(audio, media_type="audio/mpeg", headers={"X-Voice": provider, "Cache-Control": "no-store"})


@app.get("/api/live", dependencies=[Depends(auth)])
def live_stream(after: int = 0):
    """Everything Jarvis does, as it happens (newline-delimited JSON): recent events after `after`,
    then new ones live; a {"kind": "ping"} every 15 s keeps the connection open."""
    import queue as _queue

    def gen():
        q = live.subscribe()
        try:
            last = after
            for ev in live.recent(after):
                last = ev["seq"]
                yield json.dumps(ev, ensure_ascii=False, default=str) + "\n"
            while True:
                try:
                    ev = q.get(timeout=15)
                except _queue.Empty:
                    yield '{"kind": "ping"}\n'
                    continue
                if ev["seq"] > last:
                    last = ev["seq"]
                    yield json.dumps(ev, ensure_ascii=False, default=str) + "\n"
        finally:
            live.unsubscribe(q)

    return StreamingResponse(gen(), media_type="application/x-ndjson",
                             headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"})


_SENTENCE_END = re.compile(r"\.(?=\s)|[!?؟\n]|[،,:؛](?=\s)")   # "3.4" and a "." still being written don't count


def _sentences(buf: str, final: bool = False) -> tuple[list[str], str]:
    """Cut speakable sentences off the front of buf; return (sentences, rest)."""
    out = []
    while True:
        cut = None
        for m in _SENTENCE_END.finditer(buf):
            # a comma only ends a chunk once there is enough to say; full stops always do
            if m.group() in "،,:؛" and m.start() < 40:
                continue
            if m.start() >= 2:
                cut = m.end()
                break
        if cut is None:
            break
        piece, buf = buf[:cut].strip(), buf[cut:]
        if piece:
            out.append(piece)
    if final and buf.strip():
        out.append(buf.strip())
        buf = ""
    return out, buf


@app.post("/api/chat/stream", dependencies=[Depends(auth)])
def chat_stream(body: ChatIn):
    """Voice calls: Jarvis's answer as newline-delimited JSON, sentence by sentence, while it is
    still writing: {"sentence"}, {"tool"}, {"step"}, {"step_end"}, then {"done", "answer", "approvals", "session"}."""
    text = body.message.strip()[:4000]
    if not text:
        raise HTTPException(400, "empty message")
    sid = body.session[:64] or "default"

    def gen():
        agent, lock = _session(sid)
        with lock:
            history.add(sid, "user", text, source=body.source[:8])
            buf, answer = "", ""
            # every turn of a voice call reminds the model it is speaking (it drifts back to lists otherwise)
            reminder = i18n.t("[Voice call: short spoken sentences, no lists]", "[مكالمة صوتية: جمل قصيرة تُنطق، بلا قوائم]")
            said = text if text.startswith(("[مكالمة", "[Voice call")) or not sid.startswith("call-") else reminder + "\n" + text
            try:
                for kind, val in agent.ask_stream(said):
                    if kind == "delta":
                        buf += val
                        done, buf = _sentences(buf)
                        for s_ in done:
                            yield json.dumps({"sentence": s_}, ensure_ascii=False) + "\n"
                    elif kind == "tool":
                        rest, buf = _sentences(buf, final=True)
                        for s_ in rest:
                            yield json.dumps({"sentence": s_}, ensure_ascii=False) + "\n"
                        yield json.dumps({"tool": val}) + "\n"
                    elif kind == "step":          # the call screen shows Jarvis's steps as they happen
                        yield json.dumps({"step": {k: val[k] for k in ("id", "tool", "label")}}, ensure_ascii=False) + "\n"
                    elif kind == "step_end":
                        yield json.dumps({"step_end": {k: val[k] for k in ("id", "ok", "summary")}
                                          | {"output": val["output"][-600:]}}, ensure_ascii=False) + "\n"
                    elif kind == "done":
                        answer = val
                rest, buf = _sentences(buf, final=True)
                for s_ in rest:
                    yield json.dumps({"sentence": s_}, ensure_ascii=False) + "\n"
            except NoProvider as exc:
                yield json.dumps({"error": str(exc)[:500]}, ensure_ascii=False) + "\n"
                return
            except Exception as exc:
                yield json.dumps({"error": f"{type(exc).__name__}: {exc}"[:500]}, ensure_ascii=False) + "\n"
                return
            approvals_ = list(agent.new_approvals)
            history.add(sid, "assistant", answer, approvals_, source=body.source[:8])
            yield json.dumps({"done": True, "answer": answer, "approvals": approvals_, "session": sid,
                              "run": agent.last_run},
                             ensure_ascii=False) + "\n"

    return StreamingResponse(gen(), media_type="application/x-ndjson")


class TitleIn(BaseModel):
    title: str


@app.get("/api/chats", dependencies=[Depends(auth)])
def chats(q: str = "", limit: int = 100):
    return history.listing(q.strip()[:100], limit)


@app.get("/api/chats/{cid}", dependencies=[Depends(auth)])
def chat_get(cid: str):
    c = history.get(cid)
    if c is None:
        raise HTTPException(404, "no such conversation")
    return c


@app.patch("/api/chats/{cid}", dependencies=[Depends(auth)])
def chat_rename(cid: str, body: TitleIn):
    if not body.title.strip() or not history.rename(cid, body.title):
        raise HTTPException(404, "no such conversation")
    return {"ok": True}


@app.delete("/api/chats/{cid}", dependencies=[Depends(auth)])
def chat_delete(cid: str):
    with _sessions_lock:
        _sessions.pop(cid, None)
    if not history.delete(cid):
        raise HTTPException(404, "no such conversation")
    return {"ok": True}


@app.post("/api/voice", dependencies=[Depends(auth)])
def voice(audio: UploadFile = File(...), session: str = Form("default")):
    suffix = Path(audio.filename or "voice.webm").suffix or ".webm"
    with tempfile.NamedTemporaryFile(suffix=suffix, delete=False) as f:
        data = audio.file.read(25 * 1024 * 1024 + 1)
        if len(data) > 25 * 1024 * 1024:
            raise HTTPException(413, "audio too large (25MB max)")
        f.write(data)
        path = f.name
    try:
        text = transcribe(path, settings().transcribe_model, i18n.lang())
    except NoProvider as exc:
        raise HTTPException(503, str(exc))
    finally:
        os.unlink(path)
    if not text:
        raise HTTPException(422, "could not understand the audio")
    return {"text": text, **_ask_full(session, text)}


# Whisper's usual inventions on breath or room noise: never the owner's words.
_PHANTOM = re.compile(r"^\W*(thank you\.?|thanks for watching!?|you|bye\.?|شكرا\.?|شكراً\.?|ترجمة نانسي قنقر|"
                      r"اشترك(وا)? في القناة|subtitles by.*|\.+)\W*$", re.I)


@app.post("/api/transcribe", dependencies=[Depends(auth)])
def transcribe_only(audio: UploadFile = File(...), lang: str = Form("")):
    """One spoken sentence from a call (WAV) to text, without asking Lezrag anything."""
    data = audio.file.read(10 * 1024 * 1024 + 1)
    if len(data) > 10 * 1024 * 1024:
        raise HTTPException(413, "audio too large")
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as f:
        f.write(data)
        path = f.name
    try:
        text = transcribe(path, settings().transcribe_model, (lang or i18n.lang()))
    except NoProvider as exc:
        raise HTTPException(503, str(exc))
    finally:
        os.unlink(path)
    return {"text": "" if _PHANTOM.match(text or "") else text}


@app.get("/api/status", dependencies=[Depends(auth)])
def status():
    out = {}
    for name in ("server_status", "check_services", "active_alerts"):
        try:
            out[name] = tools.execute(name, {}, source="api")
        except Exception as exc:
            out[name] = {"error": str(exc)}
    return out


@app.get("/api/approvals", dependencies=[Depends(auth)])
def approvals_list():
    return approvals.pending()


def _decide(fn, rid: str, t: str):
    try:
        return fn(rid, t)
    except approvals.ApprovalError as exc:
        raise HTTPException(exc.status, str(exc))


@app.post("/approvals/{rid}/approve")
def approve(rid: str, t: str = ""):
    return _decide(approvals.approve, rid, t)


@app.post("/approvals/{rid}/deny")
def deny(rid: str, t: str = ""):
    return _decide(approvals.deny, rid, t)


# --- diagnosis worker ----------------------------------------------------------------

def _diagnosis_worker() -> None:
    while True:
        try:
            if settings().diagnose:
                diagnose.work_once()
        except Exception as exc:  # keep the worker alive
            print(f"diagnosis worker: {exc}")
        time.sleep(20)


@app.on_event("startup")
def _start_worker() -> None:
    from . import listener, tools_host

    threading.Thread(target=_diagnosis_worker, daemon=True, name="diagnose").start()
    threading.Thread(target=listener.run_forever, daemon=True, name="ntfy-listener").start()
    threading.Thread(target=tools_host.keep_helper_master, daemon=True, name="ssh-master").start()


def serve() -> None:
    import uvicorn

    uvicorn.run(app, host="0.0.0.0", port=int(os.environ.get("JARVIS_API_PORT", "8080")), log_level="info")
