"""MCP servers (stdio) exposing Jarvis's tools to any MCP client.

  jarvis mcp proxmox   Proxmox + host logs + server memory tools
  jarvis mcp coolify   Coolify tools

The same rules apply as for Jarvis's own agent: tools above JARVIS_MAX_TIER are
hidden and refused, destructive tools only create an approval request, every
call is audited, and output is redacted. Example client command (from the Mac):
  ssh <host> pct exec 202 -- /usr/local/bin/jarvis mcp proxmox
"""
from __future__ import annotations

import json

DOMAINS = {
    "proxmox": {"proxmox", "host", "memory"},
    "coolify": {"coolify"},
}


def serve(name: str) -> None:
    import anyio
    import mcp.types as types
    from mcp.server.lowlevel import Server
    from mcp.server.stdio import stdio_server

    from . import tools
    from .redact import redact

    domains = DOMAINS[name]

    def visible() -> list[tools.Tool]:
        allowed = tools.allowed_tier()
        return [t for t in tools.REGISTRY.values() if t.domain in domains and t.tier <= allowed]

    async def list_tools(_ctx, _params) -> types.ListToolsResult:
        return types.ListToolsResult(tools=[
            types.Tool(name=t.name, description=f"[{t.tier.label}] {t.description}", inputSchema=t.parameters)
            for t in visible()])

    async def call_tool(_ctx, params: types.CallToolRequestParams) -> types.CallToolResult:
        tool_name, arguments = params.name, dict(params.arguments or {})
        if tool_name not in {t.name for t in visible()}:
            return types.CallToolResult(isError=True, content=[types.TextContent(
                type="text", text=f"tool {tool_name} is not available on jarvis-{name}")])
        try:
            result = await anyio.to_thread.run_sync(
                lambda: tools.execute(tool_name, arguments, source=f"mcp:{name}"))
        except Exception as exc:
            return types.CallToolResult(isError=True, content=[types.TextContent(
                type="text", text=f"{type(exc).__name__}: {exc}")])
        text = result if isinstance(result, str) else json.dumps(result, ensure_ascii=False, default=str)
        return types.CallToolResult(content=[types.TextContent(type="text", text=redact(text))])

    server = Server(f"jarvis-{name}", version="0.2.0", on_list_tools=list_tools, on_call_tool=call_tool)

    async def main() -> None:
        async with stdio_server() as (read, write):
            await server.run(read, write, server.create_initialization_options())

    anyio.run(main)
