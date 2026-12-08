/* Shared by the three scenes: one frame loop, and small helpers. */
import { CanvasTexture, SRGBColorSpace } from "three";

/** Functions called once per frame with the time in seconds, after the smooth scroll has moved. */
export const ticker = new Set();

export const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
export const smoother = e => e * e * e * (e * (e * 6 - 15) + 10);
export const clamp01 = v => Math.min(1, Math.max(0, v));
/** progress of [p] through [a, b], eased */
export const span = (p, a, b) => smoother(clamp01((p - a) / (b - a)));

/** How far a tall section has been scrolled through (0 to 1), and whether any of it is on screen. */
export function progress(sec) {
  const r = sec.getBoundingClientRect(), run = r.height - innerHeight;
  return { p: clamp01(-r.top / Math.max(1, run)), visible: r.bottom > -50 && r.top < innerHeight + 50 };
}

export function texture(draw, size = 128) {
  const c = document.createElement("canvas"); c.width = c.height = size; draw(c.getContext("2d"), size);
  const t = new CanvasTexture(c); t.colorSpace = SRGBColorSpace; return t;
}
export const radial = stops => texture((g, s) => {
  const r = g.createRadialGradient(s / 2, s / 2, 0, s / 2, s / 2, s / 2);
  stops.forEach(([o, c]) => r.addColorStop(o, c)); g.fillStyle = r; g.fillRect(0, 0, s, s);
});
