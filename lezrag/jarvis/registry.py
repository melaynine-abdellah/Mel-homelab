"""Tool registry primitives: tiers, the @tool decorator, and shared API clients."""
from __future__ import annotations

from dataclasses import dataclass
from enum import IntEnum
from typing import Any, Callable


class Tier(IntEnum):
    READ = 0
    REVERSIBLE = 1
    DESTRUCTIVE = 2

    @classmethod
    def parse(cls, name: str) -> "Tier":
        return cls[name.strip().upper()]

    @property
    def label(self) -> str:
        return self.name.lower()


@dataclass(frozen=True)
class Tool:
    name: str
    description: str
    parameters: dict
    tier: Tier
    domain: str                                           # proxmox | coolify | host | memory
    func: Callable[..., Any]
    snapshot_vmid: Callable[[dict], int | None] | None = None  # destructive: snapshot this CT first

    def spec(self) -> dict:
        return {"type": "function",
                "function": {"name": self.name, "description": self.description, "parameters": self.parameters}}


REGISTRY: dict[str, Tool] = {}
NO_PARAMS: dict = {"type": "object", "properties": {}}


def tool(name: str, description: str, parameters: dict | None = None, *, tier: Tier = Tier.READ,
         domain: str, snapshot_vmid: Callable[[dict], int | None] | None = None):
    def wrap(func: Callable[..., Any]) -> Callable[..., Any]:
        REGISTRY[name] = Tool(name, description, parameters or NO_PARAMS, tier, domain, func, snapshot_vmid)
        return func
    return wrap


def obj(props: dict, required: list[str] | None = None) -> dict:
    return {"type": "object", "properties": props, "required": required or []}


VMID = {"type": "integer", "description": "Container ID, e.g. 100"}


class ToolRefused(Exception):
    pass


_clients: dict[str, Any] = {}


def px():
    """Read-only Proxmox client (monitor token)."""
    from .proxmox import Proxmox
    if "px" not in _clients:
        _clients["px"] = Proxmox()
    return _clients["px"]


def opx():
    """Proxmox client for actions (operator token)."""
    from .proxmox import Proxmox
    if "opx" not in _clients:
        _clients["opx"] = Proxmox(operator=True)
    return _clients["opx"]
