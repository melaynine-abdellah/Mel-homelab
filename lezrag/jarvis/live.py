"""What Jarvis is doing right now, as a stream of events for the web page's live view and the call screen.

Every agent run (chat, calls, diagnoses) publishes here: the question, the model's reasoning when the
provider exposes it, the answer as it is written, each tool step with a short label, its outcome
and a tail of its output, approval requests, and the end of the run. Events stay in memory only (the
last few hundred, for a page that opens mid-run); outputs are redacted before they get here.
"""
from __future__ import annotations

import itertools
import json
import queue
import threading
import time
from collections import deque

from .i18n import t

_lock = threading.Lock()
_seq = itertools.count(1)
_recent: deque[dict] = deque(maxlen=600)
_subs: list[queue.Queue] = []


def publish(kind: str, **data) -> dict:
    ev = {"kind": kind, "ts": time.time(), **data}
    with _lock:
        ev["seq"] = next(_seq)
        _recent.append(ev)
        subs = list(_subs)
    for q in subs:
        try:
            q.put_nowait(ev)
        except queue.Full:       # a stalled viewer misses events; it never blocks Jarvis
            pass
    return ev


def recent(after: int = 0) -> list[dict]:
    with _lock:
        return [e for e in _recent if e["seq"] > after]


def subscribe() -> queue.Queue:
    q: queue.Queue = queue.Queue(maxsize=2000)
    with _lock:
        _subs.append(q)
    return q


def unsubscribe(q: queue.Queue) -> None:
    with _lock:
        if q in _subs:
            _subs.remove(q)


# --- step labels -----------------------------------------------------------------------------

def label(tool: str, args: dict) -> str:
    """A short line for a tool step, as the owner would say it, in the current language."""
    v = args.get("vmid")
    ct_en, ct_ar = (f"container {v}", f"الحاوية {v}") if v not in (None, "") else ("", "")
    target = args.get("target")
    w_en, w_ar = ("the server", "السيرفر") if target in (None, "", "host") else (f"container {target}", f"الحاوية {target}")
    unit = f" ({args['unit']})" if args.get("unit") else ""
    prev = str(args.get("boot")) == "-1"
    name = args.get("name", "")
    labels = {
        "server_status": ("Checking the server", "يفحص حالة السيرفر"),
        "list_containers": ("Listing containers", "يستعرض الحاويات"),
        "container_details": (f"Checking {ct_en}", f"يفحص تفاصيل {ct_ar}"),
        "storage_status": ("Checking storage", "يفحص مساحات التخزين"),
        "recent_tasks": ("Reviewing recent Proxmox tasks", "يراجع آخر مهام Proxmox"),
        "list_snapshots": (f"Listing snapshots of {ct_en}", f"يستعرض لقطات {ct_ar}"),
        "start_container": (f"Starting {ct_en}", f"يشغّل {ct_ar}"),
        "shutdown_container": (f"Shutting down {ct_en}", f"يوقف {ct_ar}"),
        "reboot_container": (f"Rebooting {ct_en}", f"يعيد تشغيل {ct_ar}"),
        "snapshot_container": (f"Snapshotting {ct_en}", f"يأخذ لقطة من {ct_ar}"),
        "force_stop_container": (f"Asking to force-stop {ct_en}", f"يطلب إيقاف {ct_ar} بالقوة"),
        "rollback_container": (f"Asking to roll back {ct_en}", f"يطلب استرجاع {ct_ar} إلى لقطة"),
        "delete_snapshot": (f"Asking to delete a snapshot of {ct_en}", f"يطلب حذف لقطة من {ct_ar}"),
        "container_logs": (f"Reading logs of {ct_en}{unit}", f"يقرأ سجلات {ct_ar}{unit}"),
        "container_failed_units": (f"Looking for failed services in {ct_en}", f"يبحث عن الخدمات المتعطلة في {ct_ar}"),
        "docker_containers": (f"Listing Docker containers in {ct_en}", f"يستعرض حاويات Docker في {ct_ar}"),
        "host_logs": ("Reading server logs" + (" from the previous boot" if prev else ""),
                      "يقرأ سجلات السيرفر" + (" من الإقلاع السابق" if prev else "")),
        "boot_history": ("Reviewing boot history", "يراجع سجل الإقلاع"),
        "host_health": ("Checking hardware health", "يفحص صحة العتاد"),
        "run_command": (f"Asking to run a command on {w_en}", f"يطلب تنفيذ أمر على {w_ar}"),
        "check_services": ("Checking services and ports", "يفحص الخدمات والمنافذ"),
        "active_alerts": ("Reviewing current alerts", "يراجع التنبيهات الحالية"),
        "alert_history": ("Reviewing alert history", "يراجع سجل التنبيهات"),
        "server_memory": ("Recalling what it knows about the server", "يتذكّر ما يعرفه عن السيرفر"),
        "remember_fact": ("Saving a fact", "يحفظ معلومة"),
        "forget_fact": ("Forgetting a saved fact", "يحذف معلومة محفوظة"),
        "list_runbooks": ("Listing runbooks", "يستعرض دفاتر التشغيل"),
        "read_runbook": (f"Reading runbook «{name}»", f"يقرأ دفتر «{name}»"),
        "propose_runbook_change": ("Proposing a runbook change", "يقترح تعديلاً على دفتر تشغيل"),
        "call_owner": ("Calling your phone" if not args.get("delay_minutes") else f"Scheduling a call in {args.get('delay_minutes')} min",
                       "يتصل بهاتفك" if not args.get("delay_minutes") else f"يجدول اتصالاً بعد {args.get('delay_minutes')} دقيقة"),
        "scheduled_calls": ("Checking scheduled calls", "يراجع الاتصالات المجدولة"),
        "cancel_scheduled_call": ("Cancelling a scheduled call", "يلغي اتصالاً مجدولاً"),
        "coolify_resources": ("Listing Coolify apps", "يستعرض تطبيقات Coolify"),
        "coolify_deployments": ("Reviewing Coolify deployments", "يراجع عمليات النشر في Coolify"),
        "coolify_app_logs": ("Reading a Coolify app's logs", "يقرأ سجلات تطبيق في Coolify"),
        "coolify_restart_app": ("Restarting a Coolify app", "يعيد تشغيل تطبيق في Coolify"),
        "coolify_stop_app": ("Stopping a Coolify app", "يوقف تطبيقاً في Coolify"),
        "coolify_start_app": ("Starting a Coolify app", "يشغّل تطبيقاً في Coolify"),
        "coolify_redeploy": ("Redeploying a Coolify app", "يعيد نشر تطبيق في Coolify"),
    }
    en, ar = labels.get(tool) or (f"Using {tool}", f"يستعمل {tool}")
    return t(en, ar)


def outcome(tool: str, out: str) -> tuple[bool, str]:
    """(ok, short summary) of a tool's output, in the current language."""
    try:
        data = json.loads(out)
    except ValueError:
        data = None
    if isinstance(data, dict):
        if data.get("pending_approval"):
            return True, t("Waiting for your approval", "بانتظار موافقتك")
        if data.get("refused"):
            return False, t("Refused", "مرفوض")
        if data.get("error"):
            return False, t("Error", "خطأ")
        if "exit_code" in data:
            c = data["exit_code"]
            return c == 0, t("Succeeded", "نجح") if c == 0 else t(f"Exit code {c}", f"رمز الخروج {c}")
    if tool == "check_services" and isinstance(data, list):
        down = [f"{s.get('service')} ({s.get('address', '').rsplit(':', 1)[-1]})"
                for s in data if isinstance(s, dict) and not s.get("up", True)]
        if down:
            return False, t("No reply: " + ", ".join(map(str, down)), "لا رد: " + "، ".join(map(str, down)))
        return True, t("All services respond", "كل الخدمات ترد")
    if isinstance(data, list):
        n = len(data)
        ar = {0: "لا شيء", 1: "عنصر واحد", 2: "عنصران"}.get(n, f"{n} عناصر" if n <= 10 else f"{n} عنصراً")
        return True, t("Nothing" if n == 0 else f"{n} item" + ("" if n == 1 else "s"), ar)
    if not out.strip():
        return True, t("Nothing", "لا شيء")
    return True, t("Done", "تم")
