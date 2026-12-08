/* The page's 3D and its smooth scroll, built into ../world.js (build.sh). One loop drives everything: the smooth
   scroll moves first, then each scene reads where the page is and draws, in the same frame, so nothing trails. */
import Lenis from "lenis";
import { ticker, calm } from "./common.src.js";
import { Scene } from "./world.src.js";
import { Racks } from "./racks.src.js";

let lenis = null;
// a jump (a menu link, "Ask Lezrag why") takes a fixed time, however far it goes
const glide = { duration: 1.5, easing: t => 1 - Math.pow(1 - t, 4) };
if (!calm) lenis = new Lenis({ lerp: .075, wheelMultiplier: .9, anchors: glide, autoRaf: false });
if (lenis) lenis.glide = glide;
const loop = now => {
  if (lenis) lenis.raf(now);
  const t = now / 1000; ticker.forEach(f => f(t));
  requestAnimationFrame(loop);
};
requestAnimationFrame(loop);

window.World = { Scene, Racks, lenis, ticker };
