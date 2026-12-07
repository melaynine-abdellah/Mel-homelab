// Draws a plain phone frame as a PNG with a transparent screen and a transparent outside, sized for a recording
// of W x H pixels. frame-phone.sh lays the recording under it.
// Usage: node phone-frame.mjs W H out.png   (prints the screen's offset inside the PNG as "X Y")
import { chromium } from 'playwright';

const [W, H, out] = [+process.argv[2], +process.argv[3], process.argv[4]];
const b = Math.round(W * 0.04);          // bezel
const m = Math.round(W * 0.012);         // room for the side buttons
const R = Math.round(W * 0.135);         // outer corner radius
const r = R - Math.round(b * 0.75);      // screen corner radius
const FW = W + 2 * (b + m), FH = H + 2 * (b + m);
const x0 = m, y0 = m, sx = m + b, sy = m + b;
const hole = Math.max(4, Math.round(W * 0.016));
const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${FW}" height="${FH}">
<defs><mask id="s"><rect width="${FW}" height="${FH}" fill="#fff"/><rect x="${sx}" y="${sy}" width="${W}" height="${H}" rx="${r}" fill="#000"/></mask></defs>
<rect x="${FW - m - 1}" y="${Math.round(FH * 0.2)}" width="${m + 1}" height="${Math.round(FH * 0.07)}" rx="${m / 2}" fill="#2b3036"/>
<rect x="${FW - m - 1}" y="${Math.round(FH * 0.3)}" width="${m + 1}" height="${Math.round(FH * 0.12)}" rx="${m / 2}" fill="#2b3036"/>
<g mask="url(#s)">
<rect x="${x0}" y="${y0}" width="${W + 2 * b}" height="${H + 2 * b}" rx="${R}" fill="#0b0d10"/>
<rect x="${x0 + 1}" y="${y0 + 1}" width="${W + 2 * b - 2}" height="${H + 2 * b - 2}" rx="${R - 1}" fill="none" stroke="#3d444d" stroke-width="${Math.max(2, Math.round(W * 0.004))}"/>
</g>
<circle cx="${FW / 2}" cy="${sy + Math.round(H * 0.017)}" r="${hole}" fill="#0b0d10"/>
</svg>`;
const b2 = await chromium.launch();
const p = await b2.newPage({ viewport: { width: FW, height: FH } });
await p.setContent(`<style>html,body{margin:0;background:transparent}</style>${svg}`);
await p.screenshot({ path: out, omitBackground: true });
await b2.close();
console.log(sx, sy);
