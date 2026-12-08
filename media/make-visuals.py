"""Draws the README's images as plain monochrome SVG in docs/assets/.
Transparent background, thin borders, no colour; each image follows the reader's light or dark theme.
Run: python3 make-visuals.py   then check with: node render.mjs ../docs/assets/<name>.svg [dark]
"""
from pathlib import Path
from html import escape

OUT = Path(__file__).resolve().parent.parent / "docs" / "assets"
FONT = "-apple-system, BlinkMacSystemFont, 'Segoe UI', 'Noto Sans', Helvetica, Arial, sans-serif"
MONO = "ui-monospace, SFMono-Regular, Menlo, Consolas, monospace"

# GitHub's own greys, light then dark.
STYLE = """<style>
.fg{fill:#1f2328}.mu{fill:#59636e}.card{fill:#f6f8fa;stroke:#d1d9e0}.em{fill:#f6f8fa;stroke:#1f2328}
.ln{stroke:#d1d9e0}.ar{stroke:#818b98}.arf{fill:#818b98}.ic{stroke:#59636e}.icf{fill:#59636e}.chip{fill:none;stroke:#d1d9e0}
@media (prefers-color-scheme: dark){
.fg{fill:#f0f6fc}.mu{fill:#9198a1}.card{fill:#151b23;stroke:#3d444d}.em{fill:#151b23;stroke:#f0f6fc}
.ln{stroke:#3d444d}.ar{stroke:#656c76}.arf{fill:#656c76}.ic{stroke:#9198a1}.icf{fill:#9198a1}.chip{fill:none;stroke:#3d444d}}
</style>"""

ICONS = {  # 24x24 line icons
    "phone": '<path d="M5 3.5h3.5l1.8 4.6-2.3 1.4a11 11 0 0 0 5.5 5.5l1.4-2.3 4.6 1.8V18a2.5 2.5 0 0 1-2.5 2.5A15.5 15.5 0 0 1 3.5 6 2.5 2.5 0 0 1 5 3.5z"/>',
    "play": '<rect x="2.5" y="4" width="19" height="16" rx="3"/><path d="M10 9v6l5-3z"/>',
    "cpu": '<rect x="6" y="6" width="12" height="12" rx="2"/><rect x="9.5" y="9.5" width="5" height="5" rx="1"/><path d="M9 2v3M15 2v3M9 19v3M15 19v3M2 9h3M2 15h3M19 9h3M19 15h3"/>',
    "network": '<rect x="9" y="2.5" width="6" height="5" rx="1.2"/><rect x="2.5" y="16.5" width="6" height="5" rx="1.2"/><rect x="15.5" y="16.5" width="6" height="5" rx="1.2"/><path d="M12 7.5v4.5M5.5 16.5V12h13v4.5"/>',
    "brain": '<path d="M12 3l1.8 4.7L18.5 9.5l-4.7 1.8L12 16l-1.8-4.7L5.5 9.5l4.7-1.8z"/><path d="M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8z"/>',
    "wrench": '<path d="M14.7 6.3a4 4 0 0 0 5 5l-9.4 9.4a2.1 2.1 0 0 1-3-3z"/><path d="M14.7 6.3 17.5 3.5a4 4 0 0 1 3 3l-2.8 2.8"/>',
    "folder": '<path d="M3 6.5A1.5 1.5 0 0 1 4.5 5H9l2 2.5h8.5A1.5 1.5 0 0 1 21 9v9.5a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 18.5z"/>',
    "camera": '<rect x="2.5" y="6.5" width="13" height="11" rx="2"/><path d="M15.5 10.5 21.5 7v10l-6-3.5"/>',
    "lock": '<rect x="4.5" y="10.5" width="15" height="10" rx="2"/><path d="M8 10.5V7a4 4 0 0 1 8 0v3.5"/>',
    "book": '<path d="M4 4.5A1.5 1.5 0 0 1 5.5 3H20v15H5.5A1.5 1.5 0 0 0 4 19.5z"/><path d="M4 19.5A1.5 1.5 0 0 0 5.5 21H20v-3"/><path d="M8 7.5h8M8 11h6"/>',
    "terminal": '<rect x="2.5" y="4" width="19" height="16" rx="2.5"/><path d="m7 9.5 3 2.5-3 2.5M12.5 15h4.5"/>',
    "ram": '<rect x="2.5" y="7" width="19" height="9" rx="1.5"/><path d="M6 10v3M9.5 10v3M13 10v3M16.5 10v3M5 16v3M19 16v3"/>',
    "disk": '<ellipse cx="12" cy="6" rx="8" ry="3"/><path d="M4 6v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6"/><path d="M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3"/>',
    "layers": '<path d="m12 3 9 5-9 5-9-5z"/><path d="m3 13 9 5 9-5"/>',
    "shield": '<path d="M12 3 4.5 6v6c0 4.5 3.2 7.8 7.5 9 4.3-1.2 7.5-4.5 7.5-9V6z"/><path d="m9 12 2 2 4-4"/>',
    "power": '<path d="M12 3v8"/><path d="M6.3 6.8a8 8 0 1 0 11.4 0"/>',
    "tools": '<path d="M14.7 6.3a4 4 0 0 0 5 5l-9.4 9.4a2.1 2.1 0 0 1-3-3z"/><path d="M14.7 6.3 17.5 3.5a4 4 0 0 1 3 3l-2.8 2.8"/>',
    "tiers": '<rect x="3" y="4" width="18" height="4" rx="1"/><rect x="3" y="10" width="13" height="4" rx="1"/><rect x="3" y="16" width="8" height="4" rx="1"/>',
    "clock": '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
    "key": '<circle cx="8" cy="15" r="4"/><path d="m11 12 9-9M17 6l3 3M14.5 8.5l2 2"/>',
    "eye": '<path d="M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z"/><circle cx="12" cy="12" r="3"/><path d="M4 20 20 4"/>',
    "route": '<circle cx="5" cy="6" r="2.5"/><circle cx="19" cy="18" r="2.5"/><path d="M7.5 6H15a3.5 3.5 0 0 1 0 7H9a3.5 3.5 0 0 0 0 7h7.5"/>',
    "cube": '<path d="M12 2.5 20.5 7v10L12 21.5 3.5 17V7z"/><path d="m3.5 7 8.5 4.5L20.5 7M12 11.5v10"/>',
    "bolt": '<path d="M13 2.5 4.5 13.5H12l-1 8 8.5-11H12z"/>',
}


def icon(name, x, y, size=24):
    s = size / 24
    return (f'<g class="ic" transform="translate({x},{y}) scale({s:.3f})" fill="none" stroke-width="1.7" '
            f'stroke-linecap="round" stroke-linejoin="round">{ICONS[name]}</g>')


def t(x, y, text, size=15, cls="mu", weight=400, anchor="start", mono=False, spacing=None):
    extra = f' font-family="{MONO}"' if mono else ""
    extra += f' letter-spacing="{spacing}"' if spacing else ""
    return f'<text class="{cls}" x="{x}" y="{y}" font-size="{size}" font-weight="{weight}" text-anchor="{anchor}"{extra}>{escape(text)}</text>'


def svg(w, h):
    return [f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}" font-family="{FONT}">', STYLE,
            '<defs><marker id="a" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto">'
            '<path class="arf" d="M0 0 L10 5 L0 10 z"/></marker></defs>']


def header(p, kicker, title, sub=None, x=0):
    p.append(t(x, 20, kicker.upper(), 12, "mu", 600, spacing=2))
    p.append(t(x, 52, title, 24, "fg", 600))
    if sub:
        p.append(t(x, 80, sub, 15))


def box(x, y, w, h, cls="card", r=10):
    return f'<rect class="{cls}" x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" stroke-width="1"/>'


def stat(x, y, w, h, big, label, ic=None, big_size=32):
    out = [box(x, y, w, h)]
    if ic:
        out.append(icon(ic, x + 20, y + 22))
    out.append(t(x + 20, y + (82 if ic else 56), big, big_size, "fg", 600))
    out.append(t(x + 20, y + h - 20, label, 14))
    return out


def node(x, y, w, h, title, lines=(), cls="card", title_size=15, line_size=13):
    out = [box(x, y, w, h, cls)]
    out.append(t(x + 16, y + 27, title, title_size, "fg", 600))
    for i, ln in enumerate(lines):
        out.append(t(x + 16, y + 50 + i * 18, ln, line_size))
    return out


def arrow(x1, y1, x2, y2, dash=None, curve=False):
    d = f'M{x1} {y1} C{(x1+x2)/2} {y1}, {(x1+x2)/2} {y2}, {x2} {y2}' if curve else f'M{x1} {y1} L{x2} {y2}'
    ds = f' stroke-dasharray="{dash}"' if dash else ""
    return f'<path class="ar" d="{d}" fill="none" stroke-width="1.5"{ds} marker-end="url(#a)"/>'


def chip(x, y, text, size=12, mono=False):
    w = len(text) * size * (0.62 if mono else 0.56) + 20
    return [f'<rect class="chip" x="{x}" y="{y}" width="{w:.0f}" height="{size+12}" rx="{(size+12)/2}" stroke-width="1"/>',
            t(x + 10, y + size + 2, text, size, "mu", 500, mono=mono)], w


def save(name, parts):
    (OUT / f"{name}.svg").write_text("\n".join(parts) + "\n</svg>\n", encoding="utf-8")
    print("wrote", name)


# ---------- icons for the headings ----------
(OUT / "icons").mkdir(exist_ok=True)
for name in ["phone", "play", "cpu", "network", "brain", "wrench", "folder", "camera", "lock", "book", "terminal"]:
    (OUT / "icons" / f"{name}.svg").write_text(
        f'<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24">{STYLE}{icon(name, 0, 0)}</svg>\n')

# ---------- banner: Lezrag's snapping logo on a drifting grid ----------
# The snap is sampled from the app's own motion (jarvis/web/fx.js, logoFrame) and played back with SMIL.
import math

SNAP_HAND = ("M198.7 152.9 L236.4 130.3 A5.8 5.8 0 0 0 231.3 119.6 L190.8 146.2 Q188.9 147.6 187.2 146 L178.8 137.6 "
             "Q174 133.6 169.4 138.6 Q167.4 142 169.6 145.4 L188.9 166.9 L163.4 194.8 L224.6 163.2 Q229.4 160.6 228.3 155.4 "
             "Q226.4 150.8 221.6 152.6 L219.4 153.6")
SNAP_THUMB = "M212.2 144.2 Q222 144.6 221.8 150.6 Q221.4 155 216.5 156.8 L208 159.8"
SNAP_SPARKS = [(178, 124.2, 188, 127.8), (191.3, 108.3, 198.5, 118.4), (215.5, 104.9, 209.9, 115.6)]
WX, WY, PX, PY = 186, 178, 201, 128
SNAP_S, CYCLE_S, N = 1.25, 4.0, 64


def ease_s(x):
    x = min(1, max(0, x)); return x * x * (3 - 2 * x)


def out_back(x, k=1.7):
    t_ = min(1, max(0, x)) - 1; return 1 + t_ * t_ * ((k + 1) * t_ + k)


def span(p, a, b):
    return min(1, max(0, (p - a) / (b - a)))


def snap_frame(k):
    rot = -11 * ease_s(k / .28) if k < .28 else (-11 + 18 * ease_s(span(k, .28, .36)) if k < .36 else 7 * (1 - out_back(span(k, .36, .7))))
    sc = 1 - .06 * ease_s(k / .28) if k < .28 else (.94 + .14 * ease_s(span(k, .28, .36)) if k < .36 else 1 + .08 * (1 - ease_s(span(k, .36, .62))))
    press = ease_s(k / .28) if k < .32 else 1 - ease_s(span(k, .32, .42))
    fl = span(k, .33, .62)
    flash = (.55 * (1 - fl) if .001 < fl < .999 else 0, 4 + 20 * ease_s(fl), 2.2 * (1 - fl) + .6)
    sparks = []
    for ox, oy, ix, iy in SNAP_SPARKS:
        dx, dy = ox - ix, oy - iy; ln_ = math.hypot(dx, dy); ux, uy = dx / ln_, dy / ln_
        if k < .28: r = 1 - ease_s(k / .28); al, fr, to = r, 0, ln_ * r
        elif k < .34: al, fr, to = 0, 0, 0
        elif k < .72: q = span(k, .34, .72); fly = math.sin(math.pi * q) * 7; al, fr, to = 1, fly * .9, ln_ * out_back(q) + fly
        else: al, fr, to = 1, 0, ln_
        on = al > .01 and to - fr > .3
        sparks.append((al if on else 0, ix + ux * to, iy + uy * to, ix + ux * fr, iy + uy * fr))
    return rot, sc, press, flash, sparks


def smil_logo(x, y, size):
    ks = [i / (N - 1) for i in range(N)]
    fr = [snap_frame(k) for k in ks]
    times = ";".join(f"{k * SNAP_S / CYCLE_S:.4f}" for k in ks) + ";1"
    def anim(attr, vals, tag="animate", extra=""):
        v = ";".join(vals + [vals[-1]])
        return f'<{tag} attributeName="{attr}"{extra} dur="{CYCLE_S}s" begin="0.6s" repeatCount="indefinite" keyTimes="{times}" values="{v}"/>'
    o = [f'<svg x="{x}" y="{y}" width="{size}" height="{size}" viewBox="149 98 104 104" overflow="visible" fill="none" '
         'stroke-width="5" stroke-linecap="round" stroke-linejoin="round" class="lg">']
    fl = [f[3] for f in fr]
    o.append(f'<circle cx="{PX}" cy="{PY}" r="4" stroke-width="2" opacity="0">'
             + anim("opacity", [f"{v[0]:.3f}" for v in fl]) + anim("r", [f"{v[1]:.2f}" for v in fl])
             + anim("stroke-width", [f"{v[2]:.2f}" for v in fl]) + '</circle>')
    o.append(f'<g transform="translate({WX} {WY})"><g>'
             + anim("transform", [f"{f[0]:.2f}" for f in fr], "animateTransform", ' type="rotate"')
             + '<g>' + anim("transform", [f"{f[1]:.4f}" for f in fr], "animateTransform", ' type="scale"')
             + f'<g transform="translate({-WX} {-WY})"><path d="{SNAP_HAND}"/><path d="{SNAP_THUMB}">'
             + anim("transform", [f"{-2.2 * f[2]:.2f} {1.6 * f[2]:.2f}" for f in fr], "animateTransform", ' type="translate"')
             + '</path></g></g></g></g>')
    for i, (ox, oy, ix, iy) in enumerate(SNAP_SPARKS):
        sp = [f[4][i] for f in fr]
        o.append(f'<line x1="{ix}" y1="{iy}" x2="{ox}" y2="{oy}">'
                 + anim("opacity", [f"{v[0]:.3f}" for v in sp]) + anim("x1", [f"{v[1]:.2f}" for v in sp])
                 + anim("y1", [f"{v[2]:.2f}" for v in sp]) + anim("x2", [f"{v[3]:.2f}" for v in sp])
                 + anim("y2", [f"{v[4]:.2f}" for v in sp]) + '</line>')
    o.append('</svg>')
    return o


W, H, G = 1200, 260, 26
LX, LY, LS = 92, 62, 136          # the logo's box
CX, CY = LX + LS / 2, LY + LS / 2
snap_at = 0.6 + SNAP_S * .34      # when the fingers meet: the grid answers with a ripple
p = svg(W, H)
p.insert(2, """<style>
.lg{stroke:#14907d}.gl{stroke:#d0d7de}.rp{stroke:#818b98}.pl{stroke:#59636e}.dot{fill:#1a7f37}
@media (prefers-color-scheme: dark){.lg{stroke:#3fe0c5}.gl{stroke:#2a313a}.rp{stroke:#9198a1}.pl{stroke:#9198a1}.dot{fill:#3fb950}}
</style>""")
p.append(f"""<defs>
<pattern id="grid" width="{G}" height="{G}" patternUnits="userSpaceOnUse">
<path class="gl" d="M{G} 0 H0 V{G}" fill="none" stroke-width="1"/>
<animateTransform attributeName="patternTransform" type="translate" from="0 0" to="{G} {G}" dur="9s" repeatCount="indefinite"/>
</pattern>
<radialGradient id="fade" cx="{CX / W:.3f}" cy="0.5" r="0.75" gradientTransform="translate({CX / W:.3f} .5) scale(.8 1.4) translate({-CX / W:.3f} -.5)">
<stop offset="0" stop-color="#fff"/><stop offset=".6" stop-color="#fff" stop-opacity=".75"/><stop offset="1" stop-color="#fff" stop-opacity=".3"/></radialGradient>
<mask id="m"><rect width="{W}" height="{H}" fill="url(#fade)"/></mask>
<clipPath id="c"><rect width="{W}" height="{H}" rx="12"/></clipPath>
</defs>
<rect class="card" x=".5" y=".5" width="{W - 1}" height="{H - 1}" rx="12" stroke-width="1"/>
<g clip-path="url(#c)"><g mask="url(#m)"><rect width="{W}" height="{H}" fill="url(#grid)"/>""")
# a few signals running along the grid lines
for i, (row, dur, delay, ln_) in enumerate([(3, 7, 0, 90), (6, 9, 2.5, 140), (8, 6.5, 4, 70), (2, 11, 6, 120)]):
    yv = row * G + .5
    p.append(f'<line class="pl" x1="0" y1="{yv}" x2="{ln_}" y2="{yv}" stroke-width="1.2" stroke-linecap="round" opacity="0">'
             f'<animate attributeName="opacity" values="0;.7;.7;0" keyTimes="0;.1;.85;1" dur="{dur}s" begin="{delay}s" repeatCount="indefinite"/>'
             f'<animateTransform attributeName="transform" type="translate" from="{-ln_} 0" to="{W} 0" dur="{dur}s" begin="{delay}s" repeatCount="indefinite"/></line>')
# the ripple sent out by each snap
for r0, sw in [(0, 1.2), (0, .8)]:
    p.append(f'<circle class="rp" cx="{CX}" cy="{CY}" r="20" fill="none" stroke-width="{sw}" opacity="0">'
             f'<animate attributeName="r" values="40;40;760;760" keyTimes="0;.001;.6;1" dur="{CYCLE_S}s" begin="{snap_at + (0.18 if sw < 1 else 0):.2f}s" repeatCount="indefinite"/>'
             f'<animate attributeName="opacity" values="0;.6;0;0" keyTimes="0;.001;.6;1" dur="{CYCLE_S}s" begin="{snap_at + (0.18 if sw < 1 else 0):.2f}s" repeatCount="indefinite"/></circle>')
p.append("</g></g>")
p.append(f'<rect class="card" x="{LX - 18}" y="{LY - 18}" width="{LS + 36}" height="{LS + 36}" rx="28" stroke-width="1"/>')
p += smil_logo(LX + 8, LY + 8, LS - 16)
TX = LX + LS + 64
p.append(f'<circle class="dot" cx="{TX + 5}" cy="68" r="4.5"><animate attributeName="opacity" values="1;.25;1" dur="2.4s" repeatCount="indefinite"/></circle>')
p.append(t(TX + 18, 73, "HOME LAB · ONLINE 24/7", 13, "mu", 600, spacing=3))
p.append(t(TX - 3, 146, "mel", 76, "fg", 700, spacing=-1))
p.append(t(TX, 184, "A private cloud on one desktop PC, run by its own AI agent, Lezrag.", 20))
p.append(t(TX, 222, "Proxmox VE 9.2  ·  LXC  ·  Coolify  ·  Tailscale  ·  FastAPI  ·  Jetpack Compose  ·  llama.cpp", 14, "mu", 500))
save("banner", p)

# ---------- the machine ----------
p = svg(1200, 400)
header(p, "The machine", "One office desktop, turned into a 24/7 server", "Lenovo QiTian M410: no rack, no cloud bill.")
tiles = [("cpu", "i5-6500", "Intel Core, 4 cores, 6th gen"), ("ram", "20 GB", "of RAM, shared by four containers"),
         ("disk", "1 TB", "HDD on ext4, RAM as its cache"), ("layers", "VE 9.2", "Proxmox, bare metal, LXC only"),
         ("shield", "0", "ports open on the home router"), ("power", "Auto-on", "back by itself after a power cut")]
for i, (ic, big, lab) in enumerate(tiles):
    p += stat((i % 3) * 404, 104 + (i // 3) * 146, 388, 132, big, lab, ic)
save("machine", p)

# ---------- infrastructure ----------
p = svg(1200, 580)
header(p, "Architecture", "Four isolated servers on one Proxmox host",
       "Each role in its own unprivileged container: a crash or an experiment in one never reaches the others.")
p += node(0, 140, 210, 130, "Visitors", ["The public apps only", "", "HTTPS, rate-limited"])
p += node(0, 360, 210, 150, "Owner", ["Phone or laptop,", "anywhere", "", "Tailscale (WireGuard)", "full management"])
p.append(f'<rect class="ln" x="250" y="110" width="950" height="460" rx="14" fill="none" stroke-width="1" stroke-dasharray="4 4"/>')
p.append(t(274, 140, "PROXMOX VE HOST · mel", 12, "mu", 600, spacing=2))
cx = 274
for c in ["Tailscale subnet router", "host_helper: forced-command SSH", "lezrag-hw: power + temps", "lezrag-netd: traffic"]:
    parts, w = chip(cx, 154, c)
    p += parts
    cx += w + 8
cts = [(274, 200, "CT 100 · commercial-apps", ".49", "apps", ["nginx → Traefik → Coolify apps", "rate limits, maintenance page,", "TLS passed through untouched"]),
       (744, 200, "CT 200 · back-dors", ".50", "data", ["MariaDB · PostgreSQL · Redis", "FileBrowser for personal files", "LAN only, never public"]),
       (274, 390, "CT 201 · study-lab", ".52", "lab", ["Docker · nginx · PHP 8.2", "Node 18 · Python 3.11", "databases on localhost only"]),
       (744, 390, "CT 202 · lezrag", ".53", "agent", ["The AI agent: API + web console", "monitor every minute, home DNS", "push alerts, SQLite audit log"])]
for x, y, name, ip, tag, lines in cts:
    p.append(box(x, y, 432, 160, "em" if tag == "agent" else "card"))
    p.append(t(x + 18, y + 30, name, 16, "fg", 600))
    p.append(t(x + 414, y + 30, ip, 13, "mu", 500, "end", mono=True))
    p += chip(x + 18, y + 42, tag, 11)[0]
    for i, ln in enumerate(lines):
        p.append(t(x + 18, y + 96 + i * 20, ln, 14))
p.append(arrow(210, 205, 270, 250, curve=True))
p.append(arrow(210, 435, 246, 435))
p.append(arrow(706, 290, 740, 290, "4 4"))
p.append(t(723, 280, "data", 11, "mu", 500, "middle"))
p.append(arrow(960, 390, 960, 364, "4 4"))
p.append(t(972, 382, "watches all", 11, "mu", 500))
save("architecture", p)

# ---------- Lezrag: by the numbers ----------
p = svg(1200, 380)
header(p, "Lezrag · by the numbers", "Built like production software, run on a desktop")
hl = [("tools", "85", "tools it can call"), ("tiers", "3", "permission tiers, hard ceiling"),
      ("key", "10 min", "approval window, fingerprint"), ("clock", "1 min", "monitor cycle, no LLM"),
      ("eye", "0", "secrets sent to a model"), ("route", "Failover", "across free LLM providers"),
      ("cube", "2", "clients, one isometric engine"), ("bolt", "Watts", "per container, from RAPL")]
for i, (ic, big, lab) in enumerate(hl):
    p += stat((i % 4) * 302, 84 + (i // 4) * 148, 290, 134, big, lab, ic, 30)
save("lezrag-highlights", p)

# ---------- Lezrag's toolbox, read from the tool registry's source ----------
import ast  # noqa: E402

JARVIS = Path(__file__).resolve().parent.parent / "lezrag" / "jarvis"


def registry_tools():
    """Every @tool(...) in lezrag/jarvis: (name, domain, tier). Parsed, not imported, so no dependency is needed."""
    out = []
    for f in sorted(JARVIS.glob("*.py")):
        for node_ in ast.walk(ast.parse(f.read_text(encoding="utf-8"))):
            if not isinstance(node_, ast.FunctionDef):
                continue
            for d in node_.decorator_list:
                if isinstance(d, ast.Call) and getattr(d.func, "id", "") == "tool" and d.args:
                    kw = {k.arg: k.value for k in d.keywords}
                    tier = kw["tier"].attr.lower() if "tier" in kw else "read"
                    out.append((d.args[0].value, kw["domain"].value, tier))
    return out


TOOLS = registry_tools()
DOMAINS = [  # (domain, icon, title, what it covers)
    ("proxmox", "layers", "Proxmox", "containers, snapshots, storage, forecasts"),
    ("coolify", "cube", "Coolify & sites", "apps, deploys, public links"),
    ("network", "network", "Network", "devices, traffic, DNS, firewall, captures"),
    ("host", "terminal", "Host & files", "logs, health, shell, read and edit files"),
    ("memory", "book", "Memory & web", "facts, runbooks, alerts, search, tasks"),
    ("hardware", "bolt", "Power & cooling", "watts per container, fan profile"),
    ("phone", "phone", "Phone calls", "rings the owner, scheduled calls"),
]
CHIP_H, CHIP_GAP, CW, PAD = 26, 8, 591, 18


def tool_chip(x, y, name, tier):
    """read: plain outline · reversible: outline and a dot · destructive: strong outline and a lock."""
    size = 12
    lead = 14 if tier != "read" else 0
    w = len(name) * size * 0.62 + 20 + lead
    out = [f'<rect class="{"em" if tier == "destructive" else "chip"}" x="{x}" y="{y}" width="{w:.0f}" height="{CHIP_H}" '
           f'rx="{CHIP_H / 2}" stroke-width="{1.4 if tier == "destructive" else 1}"/>']
    if tier == "reversible":
        out.append(f'<circle class="icf" cx="{x + 14}" cy="{y + CHIP_H / 2}" r="3.2"/>')
    if tier == "destructive":
        out.append(icon("lock", x + 7, y + 6, 14))
    out.append(t(x + 10 + lead, y + 17.5, name, size, "fg" if tier == "destructive" else "mu",
                 600 if tier == "destructive" else 500, mono=True))
    return out, w


def domain_card(x, y, dom, ic, title, what):
    names = [(n, tr) for n, d, tr in TOOLS if d == dom]
    order = {"read": 0, "reversible": 1, "destructive": 2}
    names.sort(key=lambda a: order[a[1]])
    parts, cx, cy = [], x + PAD, y + 74
    for n, tr in names:
        w = len(n) * 12 * 0.62 + 20 + (14 if tr != "read" else 0)
        if cx + w > x + CW - PAD:
            cx, cy = x + PAD, cy + CHIP_H + CHIP_GAP
        c, w = tool_chip(cx, cy, n, tr)
        parts += c
        cx += w + CHIP_GAP
    h = cy + CHIP_H + PAD - y
    head = [box(x, y, CW, h), icon(ic, x + PAD, y + 18),
            t(x + PAD + 34, y + 36, title, 17, "fg", 600),
            t(x + CW - PAD, y + 36, str(len(names)), 22, "fg", 600, anchor="end"),
            t(x + PAD, y + 60, what, 13)]
    return head + parts, h


def toolbox():
    tiers = {k: sum(1 for _, _, tr in TOOLS if tr == k) for k in ("read", "reversible", "destructive")}
    cards, heights = [], []
    for dom, ic, title, what in DOMAINS:       # measure first
        _, h = domain_card(0, 0, dom, ic, title, what)
        heights.append(h)
    col_y, placed = [150, 150], []
    for i, (dom, ic, title, what) in enumerate(DOMAINS):   # into the shorter column, in reading order
        c = 0 if col_y[0] <= col_y[1] else 1
        placed.append((c, col_y[c], dom, ic, title, what))
        col_y[c] += heights[i] + 18
    H = max(col_y) + 22
    p = svg(1200, H)
    header(p, "Lezrag · the toolbox", f"{len(TOOLS)} tools, each with its permission tier",
           "Read straight from the tool registry. The model sees only the tools its tier allows.")
    lx = 0
    for tr, label in (("read", f"read · runs at once ({tiers['read']})"),
                      ("reversible", f"reversible · runs, logged, owner notified ({tiers['reversible']})"),
                      ("destructive", f"destructive · fingerprint first, then a snapshot ({tiers['destructive']})")):
        c, w = tool_chip(lx, 100, "tool", tr)
        p += c
        p.append(t(lx + w + 10, 118, label, 13))
        lx += w + 10 + len(label) * 13 * 0.5 + 34
    for c, y, dom, ic, title, what in placed:
        parts, _ = domain_card(c * (CW + 18), y, dom, ic, title, what)
        p += parts
    p.append(t(0, H - 14, "No tool can delete a container or touch Lezrag's own container. Files that hold secrets are "
                          "refused, and web_fetch opens only known sites or links the owner sent.", 13))
    save("lezrag-tools", p)


toolbox()

# ---------- Lezrag architecture ----------
p = svg(1200, 600)
header(p, "Lezrag · how it thinks and acts", "An agent that can run the server, but never wreck it",
       "Every action passes a permission tier; anything destructive waits for a human press.")
for y, a, b in [(110, "Android app", "Kotlin · Jetpack Compose"), (190, "Web console", "plain JS · Canvas 2D"),
                (270, "CLI · MCP", "any MCP client"), (404, "Timer", "every minute")]:
    p += node(0, y, 196, 66, a, [b])
p += node(236, 110, 190, 146, "FastAPI", ["/api/app · /api/chat", "streams thinking,", "steps and answer live", "HTTPS · token + PIN"])
p += node(236, 284, 190, 90, "Agent loop", ["plans, calls tools,", "reads the results"])
p += node(236, 404, 190, 106, "Monitor", ["no LLM needed:", "alerts keep working", "offline or out of quota"])
p += node(466, 110, 260, 146, "LLM router", ["LiteLLM, free providers", "Groq → Gemini → OpenRouter…", "switches before a 429,", "secrets redacted first"])
p += node(466, 284, 260, 90, "Tool registry", ["85 tools: Proxmox, Coolify,", "network, power, phone, memory"])
p += node(466, 404, 260, 106, "Auto-diagnosis", ["on every new alert,", "read-only tools only,", "explains the likely cause"])
for y, name, desc, h in [(110, "1 · READ", "runs at once", 62), (184, "2 · REVERSIBLE", "runs, is logged, owner is notified", 62),
                         (258, "3 · DESTRUCTIVE", "fingerprint on the phone (10-min window)", 116)]:
    p.append(box(766, y, 434, h, "em" if name.startswith("3") else "card"))
    p.append(t(786, y + 26, name, 12, "fg", 700, spacing=1.5))
    p.append(t(786, y + 47, desc, 14))
p.append(t(786, 325, "→ automatic snapshot → runs", 14))
p.append(t(786, 350, "no tool can delete a container or touch CT 202", 12.5))
p += node(766, 404, 434, 106, "ntfy push", ["native notification on the phone,", "token-only, no secret inside;", "on fault and on recovery only"])
p.append(box(0, 540, 1200, 52, "card"))
p.append(icon("disk", 18, 554))
p.append(t(56, 571, "SQLite audit trail: every tool call, event, approval, fact, power and network sample. Every host call also in journald.", 14))
p.append(arrow(196, 143, 232, 150))
p.append(arrow(196, 223, 232, 215))
p.append(arrow(196, 303, 232, 324, curve=True))
p.append(arrow(196, 437, 232, 448))
p.append(arrow(331, 256, 331, 280))
p.append(arrow(426, 315, 462, 190, curve=True))
p.append(arrow(426, 335, 462, 330))
p.append(arrow(426, 456, 462, 456))
for y in (141, 215, 300):
    p.append(arrow(726, 330, 762, y, curve=True))
p.append(arrow(726, 456, 762, 456))
save("lezrag-architecture", p)

# ---------- the model: numbers ----------
p = svg(1200, 360)
header(p, "Lezrag · its own model", "Qwen3.5-2B, fine-tuned for one job: running this server",
       "Trained for free on Google Colab, quantized, and tested on the real server with no cloud call.")
ms = [("100%", "valid tool calls, every single time"), ("5 / 6", "questions answered with the right tool"),
      ("~2 s", "per tool call, with all 61 tools loaded"), ("1,075", "LoRA training steps on a free Colab T4"),
      ("0.50 → 0.33", "training loss, start to best"), ("0.9 GB", "of RAM to serve it, CPU only (1.26 GB file)")]
for i, (big, lab) in enumerate(ms):
    p += stat((i % 3) * 404, 108 + (i // 3) * 126, 388, 112, big, lab, None, 36)
save("model-stats", p)

# ---------- the model: data pipeline ----------
p = svg(1200, 320)
header(p, "The data pipeline", "The agent's own work becomes its next lesson")
p.append(t(0, 102, "COLLECT · RUNNING NOW ON CT 202", 11, "mu", 600, spacing=2))
p.append(t(612, 102, "TRAIN AND SERVE · ROUND 1 DONE", 11, "mu", 600, spacing=2))
p.append('<line class="ln" x1="0" y1="112" x2="588" y2="112" stroke-width="1"/>')
p.append('<line class="ln" x1="612" y1="112" x2="1200" y2="112" stroke-width="1"/>')
steps = [("1", "Lezrag works", ["Every run saved with", "its tool calls"]), ("2", "Rated", ["Good / bad from the", "app, or by outcome"]),
         ("3", "Dataset", ["Redacted JSONL,", "1 in 10 held out"]), ("4", "Train on Colab", ["LoRA on a T4, plus", "public tool-use data"]),
         ("5", "Quantize", ["GGUF Q4_K_M,", "1.26 GB"]), ("6", "Serve", ["llama.cpp on", "the server"])]
for i, (n, title, lines) in enumerate(steps):
    x = i * 204
    p.append(box(x, 132, 180, 120))
    p.append(f'<circle class="card" cx="{x+28}" cy="{160}" r="12" stroke-width="1"/>')
    p.append(t(x + 28, 165, n, 13, "fg", 600, "middle"))
    p.append(t(x + 16, 200, title, 15, "fg", 600))
    for j, ln in enumerate(lines):
        p.append(t(x + 16, 222 + j * 18, ln, 13))
    if i < 5:
        p.append(arrow(x + 182, 192, x + 200, 192))
p.append('<path class="ar" d="M1110 254 C1110 300, 1040 302, 960 302 L170 302 C110 302, 90 292, 90 258" fill="none" stroke-width="1.5" stroke-dasharray="4 4" marker-end="url(#a)"/>')
p.append('<rect x="480" y="290" width="240" height="24" fill="#ffffff" fill-opacity="0"/>')
p.append(t(600, 296, "the trained model answers as Lezrag", 12, "mu", 500, "middle"))
save("model-pipeline", p)

# ---------- Lezrag calls the owner ----------
p = svg(1200, 330)
header(p, "Urgent problems", "When it can't wait, Lezrag calls", "A real incoming call on the owner's phone, and a conversation by voice.")
steps = [("Monitor", ["Every minute, no LLM:", "containers, services,", "the Proxmox API"], "card"),
         ("Critical?", ["A container that should", "run is down, a service", "stops answering"], "em"),
         ("Push, tagged telephone", ["Sent through ntfy; it", "rings whatever the app's", "call setting is"], "card"),
         ("The phone rings", ["Full screen, over the", "lock screen, ringtone", "for 45 seconds"], "card"),
         ("Voice call", ["Reads the alert aloud,", "listens, answers by voice;", "actions need a fingerprint"], "card")]
for i, (ti, ls, cls) in enumerate(steps):
    x = i * 244
    p += node(x, 104, 224, 120, ti, ls, cls)
    if i < 4:
        p.append(arrow(x + 226, 164, x + 240, 164))
cx, cy = 0, 252
for c in ["Calls again every 15 min while it's down, 3 times at most", "One call per monitor pass",
          "Approvals and top-priority alerts can ring too", "\u201cCall me in 20 minutes\u201d works from the chat"]:
    parts, w = chip(0, 0, c, 12)
    if cx + w > 1200:
        cx, cy = 0, cy + 34
    parts, w = chip(cx, cy, c, 12)
    p += parts; cx += w + 10
save("lezrag-call", p)

# ---------- problems solved ----------
p = svg(1200, 440)
header(p, "Engineering notes", "Problems found and solved on the way")
probs = [("Pages wouldn't load over Tailscale", ["Replies left through the home router,", "which has no route back to 100.64.0.0/10."], "iptables -t nat … MASQUERADE"),
         ("The installer froze on the old GPU", ["The nvidiafb driver locked the kernel", "while setting up the video memory."], "nomodeset"),
         ("apt-get update failed with 401", ["The enterprise repositories need", "a paid subscription key."], "pve-no-subscription"),
         ("The web shell kept closing", ["termproxy timed out on the WebSocket", "behind a self-signed certificate."], "native SSH")]
for i, (title, lines, fix) in enumerate(probs):
    x, y = (i % 2) * 608, 84 + (i // 2) * 178
    p.append(box(x, y, 592, 162))
    p.append(t(x + 20, y + 34, title, 17, "fg", 600))
    for j, ln in enumerate(lines):
        p.append(t(x + 20, y + 64 + j * 20, ln, 14))
    p.append(t(x + 20, y + 136, "FIX", 11, "mu", 700, spacing=2))
    p += chip(x + 54, y + 120, fix, 12, mono=True)[0]
save("problems", p)
