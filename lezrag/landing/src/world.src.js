/* The long white world under the hero, in three.js: a floor of dots crossed by flat bundles of cables, with one
   small model per layer of what Lezrag does: a monitor tower (watch), a server hall (understand), an approval gate
   with three tiers (act) and a phone that rings beside a mast (call). The section is tall and the canvas sticks
   to the screen; scrolling glides a camera along a curve through the four, light runs along the teal lines, and
   HTML pins hang over points of the world. Built into ../world.js with esbuild (build.sh).
   World units: x and y on the floor, z up. */
import {
  WebGLRenderer, Scene as TScene, PerspectiveCamera, Color, Fog, BoxGeometry, PlaneGeometry, RingGeometry,
  CircleGeometry, CylinderGeometry, SphereGeometry, ShapeGeometry, Shape, BufferGeometry, Float32BufferAttribute,
  Mesh, LineSegments, Points, Group, MeshStandardMaterial, MeshBasicMaterial, LineBasicMaterial, PointsMaterial,
  ShadowMaterial, HemisphereLight, DirectionalLight, Vector3, PCFShadowMap, SRGBColorSpace, CanvasTexture, Sprite,
  SpriteMaterial, AdditiveBlending, PMREMGenerator, ACESFilmicToneMapping, CatmullRomCurve3, DoubleSide,
} from "three";
import { RoundedBoxGeometry } from "three/addons/geometries/RoundedBoxGeometry.js";
import { RoomEnvironment } from "three/addons/environments/RoomEnvironment.js";
import { ticker, progress, smoother } from "./common.src.js";

const TEAL = 0x1fbfa4, TEAL_L = 0x3fe0c5, INK = 0x1a1c20, PAPER = 0xeef0ef;

/* the four stations, visited in order: x, y on the floor, zoom, a turn in degrees, the height looked at */
const STATIONS = [
  { x: 0, y: 0, z: 1.05, a: -8, h: 2.2 },     // watch
  { x: 26, y: 4, z: .95, a: 6, h: 1.0 },      // understand
  { x: 51, y: -7, z: 1.0, a: -5, h: .8 },     // act
  { x: 75, y: 6, z: 1.05, a: 8, h: .4 },      // call
];

/* world (x, y, z-up) to three (x, y-up, z) */
const V = (x, y, z = 0) => new Vector3(x, z, y);

/* ---------- materials ---------- */
const M = {
  white: new MeshStandardMaterial({ color: 0xfbfbfa, roughness: .78, metalness: 0 }),
  soft: new MeshStandardMaterial({ color: 0xe9ecea, roughness: .8 }),
  grey: new MeshStandardMaterial({ color: 0xc9cecc, roughness: .7 }),
  dark: new MeshStandardMaterial({ color: INK, roughness: .35, metalness: .1 }),
  glass: new MeshStandardMaterial({ color: 0x2a2e33, roughness: .15, metalness: .2 }),
  teal: new MeshStandardMaterial({ color: TEAL_L, emissive: TEAL_L, emissiveIntensity: .9, roughness: .4 }),
  ledOff: new MeshStandardMaterial({ color: 0xb9c0be, roughness: .5 }),
  amber: new MeshStandardMaterial({ color: 0xf2cf8a, roughness: .7 }),
  red: new MeshStandardMaterial({ color: 0xee9f9f, roughness: .7 }),
  mint: new MeshStandardMaterial({ color: 0x9fe6d8, roughness: .7 }),
  redHot: new MeshStandardMaterial({ color: 0xe25c5c, emissive: 0xe25c5c, emissiveIntensity: .5 }),
};

function texture(draw, size = 128) {
  const c = document.createElement("canvas"); c.width = c.height = size; draw(c.getContext("2d"), size);
  const t = new CanvasTexture(c); t.colorSpace = SRGBColorSpace; return t;
}
const radial = (stops) => texture((g, s) => {
  const r = g.createRadialGradient(s / 2, s / 2, 0, s / 2, s / 2, s / 2);
  stops.forEach(([o, c]) => r.addColorStop(o, c)); g.fillStyle = r; g.fillRect(0, 0, s, s);
});
const GLOW = new SpriteMaterial({ map: radial([[0, "rgba(63,224,197,1)"], [.3, "rgba(63,224,197,.4)"], [1, "rgba(63,224,197,0)"]]), blending: AdditiveBlending, depthWrite: false, transparent: true });
const CONTACT = new MeshBasicMaterial({ map: radial([[0, "rgba(20,24,28,.42)"], [.55, "rgba(20,24,28,.16)"], [1, "rgba(20,24,28,0)"]]), transparent: true, depthWrite: false });

/* ---------- builders ---------- */
let root, anim;
/** a bevelled box: centre (x, y) on the floor, bottom at z */
function rb(w, d, h, x, y, z = 0, mat = M.white, r = .08) {
  r = Math.min(r, w / 2 - .001, d / 2 - .001, h / 2 - .001);
  const m = new Mesh(new RoundedBoxGeometry(w, h, d, 3, Math.max(.002, r)), mat);
  m.position.copy(V(x, y, z + h / 2)); m.castShadow = m.receiveShadow = true; root.add(m); return m;
}
function cyl(r, h, x, y, z = 0, mat = M.white, seg = 28, rTop = r) {
  const m = new Mesh(new CylinderGeometry(rTop, r, h, seg), mat);
  m.position.copy(V(x, y, z + h / 2)); m.castShadow = m.receiveShadow = true; root.add(m); return m;
}
/** a soft dark patch under a model, like ambient occlusion on the floor */
function contact(x, y, w, d) {
  const m = new Mesh(new PlaneGeometry(w, d), CONTACT); m.rotation.x = -Math.PI / 2; m.position.copy(V(x, y, .012)); m.renderOrder = -1; root.add(m);
}
function lines(pts, mat) {
  const g = new BufferGeometry(); g.setAttribute("position", new Float32BufferAttribute(pts, 3));
  const l = new LineSegments(g, mat); root.add(l); return l;
}
function roundRect(w, h, r) {
  const s = new Shape(), x = -w / 2, y = -h / 2;
  s.moveTo(x + r, y); s.lineTo(x + w - r, y); s.quadraticCurveTo(x + w, y, x + w, y + r); s.lineTo(x + w, y + h - r);
  s.quadraticCurveTo(x + w, y + h, x + w - r, y + h); s.lineTo(x + r, y + h); s.quadraticCurveTo(x, y + h, x, y + h - r);
  s.lineTo(x, y + r); s.quadraticCurveTo(x, y, x + r, y); return new ShapeGeometry(s, 6);
}
/** a flat thing lying on a surface at height z */
function flat(geo, mat, x, y, z, rot = 0) {
  const m = new Mesh(geo, mat); m.rotation.set(-Math.PI / 2, 0, rot); m.position.copy(V(x, y, z)); root.add(m); return m;
}
function ring(x, y, z, mat, inner = .985) {
  const m = new Mesh(new RingGeometry(inner, 1, 72), mat); m.rotation.x = -Math.PI / 2; m.position.copy(V(x, y, z)); root.add(m); return m;
}
const pulse = () => new MeshBasicMaterial({ color: TEAL, transparent: true, depthWrite: false, side: DoubleSide });

/* ---------- 1 · watch: a monitor tower with a turning dish, sensors around it ---------- */
function watch() {
  contact(0, 0, 9, 9);
  rb(5, 5, .45, 0, 0, 0, M.white, .14);
  rb(3.6, 3.6, .4, 0, 0, .45, M.soft, .1);
  rb(1.3, 1.3, 4.6, 0, 0, .85, M.white, .12);
  for (let k = 0; k < 4; k++) rb(.06, .34, .7, .66, 0, 1.5 + k * 1, M.grey, .02);   // slits on the face
  rb(1.9, 1.9, .28, 0, 0, 5.45, M.soft, .08);
  rb(1, 1, 1.1, 0, 0, 5.73, M.white, .1);
  // the dish on a yoke, turning
  const yoke = new Group(); yoke.position.copy(V(0, 0, 6.83)); root.add(yoke);
  const arm = new Mesh(new BoxGeometry(.18, .9, .18), M.grey); arm.position.y = .45; arm.castShadow = true; yoke.add(arm);
  const dish = new Mesh(new SphereGeometry(1.05, 32, 12, 0, Math.PI * 2, 0, Math.PI * .32), M.white);
  dish.material = M.white; dish.position.y = 1.05; dish.rotation.x = -Math.PI * .62; dish.castShadow = true; yoke.add(dish);
  const back = new Mesh(new SphereGeometry(1.05, 32, 12, 0, Math.PI * 2, 0, Math.PI * .32), new MeshStandardMaterial({ color: 0xdfe3e1, side: 1 }));
  back.position.copy(dish.position); back.rotation.copy(dish.rotation); yoke.add(back);
  const feed = new Mesh(new CylinderGeometry(.03, .03, .9), M.grey); feed.position.set(0, 1.3, .35); feed.rotation.x = Math.PI * .38; yoke.add(feed);
  const tip = new Mesh(new SphereGeometry(.09, 12, 8), M.teal); tip.position.set(0, 1.62, .72); yoke.add(tip);
  anim.push(t => { yoke.rotation.y = t * .35; });
  // the beacon on a thin mast
  cyl(.05, 1.4, -.35, .35, 6.83, M.grey, 8);
  const top = V(-.35, .35, 8.35), b = new Mesh(new SphereGeometry(.16, 16, 12), M.teal); b.position.copy(top); root.add(b);
  const sp = new Sprite(GLOW); sp.position.copy(top); sp.scale.set(1.6, 1.6, 1); root.add(sp);
  const rr = ring(0, 0, .9, pulse());
  anim.push(t => { const k = (t * .45) % 1; rr.scale.setScalar(2.6 + k * 7); rr.material.opacity = .7 * (1 - k); sp.material.opacity = .6 + .4 * Math.sin(t * 4); });
  // the sensors, each wired back to the tower
  const wires = [], wiresT = [];
  [[-6, -3], [-5, 4.3], [3.5, -6], [5.2, 3.5], [-2, 6.5]].forEach(([x, y], i) => {
    contact(x, y, 2, 2);
    cyl(.6, .12, x, y, 0, M.soft, 32);
    rb(.55, .55, 1.25, x, y, .12, M.white, .1);
    rb(.6, .6, .1, x, y, 1.37, M.soft, .04);
    const cap = new Mesh(new SphereGeometry(.15, 16, 10), M.ledOff); cap.position.copy(V(x, y, 1.6)); root.add(cap);
    anim.push(t => { cap.material = (Math.floor(t * 1.5) + i * 2) % 5 === 0 ? M.teal : M.ledOff; });
    // an L-shaped wire on the floor from the sensor to the plinth
    const ex = Math.sign(x) * 2.5, path = [[x, y], [x, y > 0 ? 2.5 * Math.sign(y) + (y > 0 ? 0 : 0) : -2.5], [ex, y > 0 ? 2.5 : -2.5]];
    for (let k = 0; k < path.length - 1; k++) for (const o of [-.07, 0, .07]) {
      const [a, c] = [path[k], path[k + 1]], horiz = Math.abs(c[0] - a[0]) > Math.abs(c[1] - a[1]);
      (o === 0 ? wiresT : wires).push(a[0] + (horiz ? 0 : o), .02, a[1] + (horiz ? o : 0), c[0] + (horiz ? 0 : o), .02, c[1] + (horiz ? o : 0));
    }
  });
  lines(wires, new LineBasicMaterial({ color: INK, transparent: true, opacity: .25 })); lines(wiresT, new LineBasicMaterial({ color: TEAL }));
}

/* ---------- 2 · understand: a server hall with louvres and fans, containers beside it ---------- */
function understand() {
  contact(26, 4, 17, 15);
  rb(13, 12, .35, 26, 4, 0, M.white, .12);
  rb(12.2, 11.2, .06, 26, 4, .35, M.soft, .03);
  // the hall
  rb(8.4, 5.2, 2.5, 25.4, 1.9, .41, M.white, .14);
  rb(8.6, .5, .3, 25.4, -.6, 2.6, M.soft, .06);                       // a lip along the front
  for (let k = 0; k < 16; k++) rb(.16, 3.8, .14, 21.9 + k * .45, 2.2, 2.91, M.grey, .03);   // louvres on the roof
  [[27.9, 3.4], [29.4, 3.4]].forEach(([x, y], i) => {                  // two fan units on the roof
    rb(1.3, 1.3, .55, x, y, 2.91, M.white, .1);
    cyl(.5, .05, x, y, 3.46, M.dark, 32);
    const fan = new Group(); fan.position.copy(V(x, y, 3.53)); root.add(fan);
    for (let b = 0; b < 4; b++) { const bl = new Mesh(new BoxGeometry(.9, .02, .14), M.grey); bl.rotation.y = b * Math.PI / 4; fan.add(bl); }
    anim.push(t => { fan.rotation.y = t * (3 + i); });
  });
  // a door and windows on the faces toward the camera
  rb(1.4, .06, 1.7, 23.2, 4.52, .41, M.grey, .02);
  for (let k = 0; k < 5; k++) rb(.06, .7, .35, 29.62, .2 + k * .85, 1.9, M.glass, .02);
  // four server containers in a row, vents and blinking lights on their long sides
  const vents = [];
  for (let i = 0; i < 4; i++) {
    const x = 21.4 + i * 2.85, y = 7.6;
    rb(2.4, 1.5, 1.5, x, y, .41, M.white, .1);
    rb(2.5, 1.6, .12, x, y, 1.91, M.soft, .05);
    for (let k = 0; k < 6; k++) vents.push(x - 1 + k * .4, .7, y + .76, x - 1 + k * .4, 1.65, y + .76);
    const led = new Mesh(new BoxGeometry(.12, .12, .03), M.ledOff); led.position.copy(V(x + .95, y + .77, 1.7)); root.add(led);
    anim.push(t => { led.material = Math.sin(t * 2.6 + i * 1.7) > .2 ? M.teal : M.ledOff; });
  }
  lines(vents, new LineBasicMaterial({ color: INK, transparent: true, opacity: .3 }));
  // bollards along the front edge
  for (let k = 0; k < 6; k++) cyl(.12, .45, 20.5 + k * 1.1, -1.4, .41, M.soft, 16);
}

/* ---------- 3 · act: an approval gate with a fingerprint post, three tiers on their pads ---------- */
function act() {
  contact(51, -4, 10, 6);
  rb(9, 2.4, .25, 51, -3.5, 0, M.white, .08);
  rb(1, 1, 3.6, 47.4, -3.5, .25, M.white, .12); rb(1, 1, 3.6, 54.6, -3.5, .25, M.white, .12);
  rb(8.4, 1.2, .7, 51, -3.5, 3.85, M.white, .14);
  rb(6.2, .3, .08, 51, -3.5, 3.78, M.teal, .02);                       // the light under the beam
  const curtain = new Mesh(new PlaneGeometry(6.2, 3.5), new MeshBasicMaterial({ color: TEAL_L, transparent: true, opacity: .08, depthWrite: false, side: DoubleSide }));
  curtain.position.copy(V(51, -3.5, 2.05)); root.add(curtain);
  anim.push(t => { curtain.material.opacity = .05 + .05 * (1 + Math.sin(t * 2)); });
  // the fingerprint post
  rb(.7, .7, 1.2, 51, -.9, .25, M.white, .1);
  const plate = rb(.9, .7, .12, 51, -.9, 1.45, M.soft, .05); plate.rotation.x = .35;
  const fp = flat(new RingGeometry(.12, .2, 32), M.teal, 51, -.95, 1.56); fp.rotation.x = -Math.PI / 2 + .35;
  // three pads: read, reversible, destructive; a white platform each with a coloured inset and corner posts
  [[46, M.mint], [51, M.amber], [56, M.red]].forEach(([x, mat], i) => {
    const y = -10; contact(x, y, 6, 6);
    rb(4.2, 4.2, .35, x, y, 0, M.white, .1);
    rb(3.3, 3.3, .06, x, y, .35, mat, .05);
    [[-1.8, -1.8], [1.8, -1.8], [-1.8, 1.8], [1.8, 1.8]].forEach(([dx, dy]) => cyl(.09, .5, x + dx, y + dy, .35, M.soft, 12));
    if (i === 0) for (let k = 0; k < 3; k++) rb(1.4, 1, .14, x - .2 + k * .12, y + .1, .41 + k * .16, M.white, .04);       // read: a stack of sheets
    if (i === 1) { cyl(.75, .35, x, y, .41, M.white, 40); const r = flat(new RingGeometry(.45, .55, 40, 1, 0, Math.PI * 1.6), M.dark, x, y, .77); anim.push(t => { r.rotation.z = -t * 1.2; }); }   // reversible: an undo dial
    if (i === 2) { rb(1.5, 1.1, .8, x, y, .41, M.white, .08); rb(1.6, .14, .82, x, y, .41, M.redHot, .03); }                  // destructive: a sealed crate
  });
}

/* ---------- 4 · call: a phone ringing on the floor, a mast beside it ---------- */
function call() {
  const x = 73.5, y = 8.5;
  contact(x, y, 10, 16);
  rb(7, 13.4, .55, x, y, 0, M.white, .27);
  flat(roundRect(6.2, 12.4, .45), M.dark, x, y, .556);
  flat(roundRect(1.6, .32, .16), M.glass, x, y - 5.7, .56);            // the notch
  rb(.08, 1.4, .25, x + 3.52, y - 3, .15, M.soft, .03); rb(.08, .8, .25, x - 3.52, y - 3.6, .15, M.soft, .03);
  // the caller: a ring with Lezrag's colour, a waveform, the two buttons
  const ava = flat(new RingGeometry(.9, 1.05, 48), M.teal, x, y - 2.4, .57);
  flat(new CircleGeometry(.7, 40), new MeshBasicMaterial({ color: 0x2b3036 }), x, y - 2.4, .565);
  const bars = [];
  for (let k = 0; k < 13; k++) { const b = new Mesh(new BoxGeometry(.16, .05, .3), M.teal); b.position.copy(V(x - 1.92 + k * .32, y + .9, .6)); root.add(b); bars.push(b); }
  anim.push(t => bars.forEach((b, k) => { b.scale.z = .5 + 2.2 * Math.abs(Math.sin(t * 4 + k * .7) * Math.sin(t * 1.3 + k)); }));
  flat(new CircleGeometry(.75, 40), M.teal, x + 1.8, y + 4.3, .57);
  flat(new CircleGeometry(.75, 40), M.redHot, x - 1.8, y + 4.3, .57);
  for (let r = 0; r < 3; r++) {
    const m = ring(x, y - 2.4, .6, pulse(), .99);
    anim.push(t => { const k = (t * .5 + r / 3) % 1; m.scale.setScalar(1.2 + k * 10); m.material.opacity = .55 * (1 - k); });
  }
  // a cell mast with three panels and a light
  const mx = 82.5, my = 1.5;
  contact(mx, my, 4, 4);
  rb(2.2, 2.2, .3, mx, my, 0, M.white, .1);
  cyl(.28, 6.2, mx, my, .3, M.white, 20, .16);
  for (let k = 0; k < 3; k++) {
    const a = k * Math.PI * 2 / 3, p = new Mesh(new RoundedBoxGeometry(.22, 1.1, .5, 2, .05), M.white);
    p.position.copy(V(mx + Math.cos(a) * .32, my + Math.sin(a) * .32, 5.6)); p.rotation.y = -a; p.castShadow = true; root.add(p);
  }
  const lt = new Mesh(new SphereGeometry(.12, 12, 8), M.teal); lt.position.copy(V(mx, my, 6.65)); root.add(lt);
  const sp = new Sprite(GLOW); sp.position.copy(lt.position); sp.scale.set(1.2, 1.2, 1); root.add(sp);
  anim.push(t => { sp.material.opacity = Math.sin(t * 3) > 0 ? 1 : .2; });
}

/* ---------- cables: flat ribbons of thin lines with 45° bends, a pale lane under each, light running along ---------- */
const CABLES = [
  [[-40, 2.2], [9, 2.2], [13, 6.2], [19.5, 6.2]],
  [[32.5, 6.2], [38, 6.2], [42, 2.2], [42, 0], [46.5, -3.5]],
  [[55.5, -3.5], [60, -3.5], [64, .5], [64, 4], [70, 4]],
  [[77, 13], [120, 13]],
  [[-40, -8], [-9, -8], [-6, -11], [-6, -30]],
  [[26, 10], [26, 40]],
  [[51, -12.5], [51, -40]],
];
function offsetPath(pts, o) {
  // a parallel copy of a polyline, [o] to the left; corners keep the right width
  const out = [];
  for (let i = 0; i < pts.length; i++) {
    const p = pts[i], a = pts[i - 1] || null, b = pts[i + 1] || null;
    const n = (u, v) => { const dx = v[0] - u[0], dy = v[1] - u[1], l = Math.hypot(dx, dy); return [-dy / l, dx / l]; };
    let nx, ny;
    if (!a) [nx, ny] = n(p, b); else if (!b) [nx, ny] = n(a, p);
    else { const n1 = n(a, p), n2 = n(p, b), mx = n1[0] + n2[0], my = n1[1] + n2[1], dot = (mx * n1[0] + my * n1[1]); [nx, ny] = [mx / dot, my / dot]; }
    out.push([p[0] + nx * o, p[1] + ny * o]);
  }
  return out;
}
function cables() {
  const grey = [], teal = [], N = 15, GAP = .085;
  CABLES.forEach((pts, ci) => {
    for (let k = 0; k < N; k++) {
      const o = (k - (N - 1) / 2) * GAP, path = offsetPath(pts, o), hot = k === 3 || k === N - 4;
      for (let i = 0; i < path.length - 1; i++) (hot ? teal : grey).push(path[i][0], .02, path[i][1], path[i + 1][0], .02, path[i + 1][1]);
    }
    // two lights running along the teal lines
    const seg = [], len = pts.slice(1).reduce((s, p, i) => { const l = Math.hypot(p[0] - pts[i][0], p[1] - pts[i][1]); seg.push(l); return s + l; }, 0);
    [offsetPath(pts, (3 - (N - 1) / 2) * GAP), offsetPath(pts, ((N - 4) - (N - 1) / 2) * GAP)].forEach((path, j) => {
      const sp = new Sprite(GLOW); sp.scale.set(1.3, 1.3, 1); root.add(sp);
      anim.push(t => {
        let at = ((t * 7 + ci * 13 + j * 9) % (len + 10)) - 5; sp.visible = at >= 0 && at <= len;
        for (let i = 1; i < path.length; i++) {
          if (at <= seg[i - 1]) { const a = path[i - 1], b = path[i], f = Math.max(0, at) / seg[i - 1]; sp.position.copy(V(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, .1)); break; }
          at -= seg[i - 1];
        }
      });
    });
  });
  lines(grey, new LineBasicMaterial({ color: 0x8a918f, transparent: true, opacity: .42 }));
  lines(teal, new LineBasicMaterial({ color: TEAL }));
}

function floor() {
  const f = new Mesh(new PlaneGeometry(500, 260), new ShadowMaterial({ opacity: .14, depthWrite: false }));
  f.rotation.x = -Math.PI / 2; f.position.set(40, 0, 0); f.receiveShadow = true; root.add(f);
  const d = [];
  for (let x = -70; x <= 150; x += 1) for (let y = -60; y <= 60; y += 1) d.push(x, .004, y);
  const g = new BufferGeometry(); g.setAttribute("position", new Float32BufferAttribute(d, 3));
  root.add(new Points(g, new PointsMaterial({ color: 0x7a8280, size: 1.7, sizeAttenuation: false, depthWrite: false })));
}

export class Scene {
  /** [section]: the tall section; [canvas]: the sticky canvas; [pins]: elements with data-x/y/z placed over the world;
   *  [onLayer](i): called when the camera reaches another station; [avoid]: an element pins fade out over. */
  constructor(section, canvas, pins, onLayer, avoid) {
    this.sec = section; this.cv = canvas; this.pins = pins; this.onLayer = onLayer; this.avoid = avoid;
    this.p = 0; this.sp = 0; this.layer = -1; this.mx = 0; this.smx = 0; this.last = 0;
    this.calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
    const r = this.r = new WebGLRenderer({ canvas, antialias: true, powerPreference: "high-performance" });
    r.setClearColor(new Color(PAPER)); r.outputColorSpace = SRGBColorSpace;
    r.toneMapping = ACESFilmicToneMapping; r.toneMappingExposure = .95;
    r.shadowMap.enabled = true; r.shadowMap.type = PCFShadowMap;
    const scene = this.scene = new TScene();
    scene.fog = new Fog(PAPER, 150, 330);
    scene.environment = new PMREMGenerator(r).fromScene(new RoomEnvironment(), .04).texture;
    scene.environmentIntensity = .55;
    scene.add(new HemisphereLight(0xffffff, 0xd5dad8, .55));
    const sun = this.sun = new DirectionalLight(0xffffff, 2.3);
    sun.castShadow = true; sun.shadow.mapSize.set(2048, 2048); sun.shadow.radius = 5; sun.shadow.blurSamples = 12; sun.shadow.bias = -.0004; sun.shadow.normalBias = .02;
    Object.assign(sun.shadow.camera, { left: -26, right: 26, top: 26, bottom: -26, near: 1, far: 160 });
    scene.add(sun, sun.target);
    root = scene; anim = [];
    floor(); cables(); watch(); understand(); act(); call();
    this.anim = anim;
    // the path: a smooth curve through the stations (x, y, zoom), plus angle and look height interpolated alongside
    this.curve = new CatmullRomCurve3(STATIONS.map(s => new Vector3(s.x, s.y, s.z)), false, "centripetal");
    this.cam = new PerspectiveCamera(18, 1, 1, 900);
    new ResizeObserver(() => this.resize()).observe(canvas); this.resize();
    addEventListener("pointermove", e => { this.mx = e.clientX / innerWidth - .5; }, { passive: true });
    this.read(); this.sp = this.p;
    ticker.add(t => this.frame(t));
  }
  resize() {
    const r = this.cv.getBoundingClientRect();
    this.w = r.width; this.h = r.height;
    this.r.setPixelRatio(Math.min(2, devicePixelRatio || 1)); this.r.setSize(r.width, r.height, false);
    this.cam.aspect = r.width / Math.max(1, r.height); this.cam.updateProjectionMatrix(); this.force = true;
  }
  read() { const s = progress(this.sec); this.p = s.p; this.visible = s.visible; }
  /** scroll progress to a place on the path: a dwell at each station, an even glide between */
  where(p) {
    const n = STATIONS.length, f = Math.min(n - 1, Math.max(0, p * (n - 1))), i = Math.min(n - 2, Math.floor(f)), k = f - i;
    const s = smoother(Math.min(1, Math.max(0, (k - .12) / .76)));   // a short pause at each station, a long soft glide
    const a = STATIONS[i], b = STATIONS[i + 1], q = this.curve.getPoint((i + s) / (n - 1));
    const lerp = (u, v) => u + (v - u) * s;
    return { x: q.x, y: q.y, z: q.z, a: lerp(a.a, b.a) + Math.sin(s * Math.PI) * 10, h: lerp(a.h, b.h), i: Math.round(i + s) };
  }
  frame(now) {
    const dt = Math.min(.1, now - (this.last || now)); this.last = now;
    this.read();
    if (!this.visible && !this.force) return;
    this.force = false;
    // the scroll is already smoothed; a light damping only takes the edge off touch flicks
    this.sp = this.calm ? this.p : this.sp + (this.p - this.sp) * (1 - Math.exp(-dt * 9));
    this.smx += (this.mx - this.smx) * (1 - Math.exp(-dt * 3));
    const c = this.where(this.sp);
    if (c.i !== this.layer) { this.layer = c.i; this.onLayer(c.i); }
    const t = this.calm ? 0 : now;
    // pixels per unit as before; the camera stands far enough for that at this field of view
    const u = Math.max(22, Math.min(46, this.w / 32)) * c.z, fov = this.cam.fov * Math.PI / 180;
    const D = this.h / (u * 2 * Math.tan(fov / 2));
    const az = (45 + c.a + (this.calm ? 0 : this.smx * 6)) * Math.PI / 180, el = 34 * Math.PI / 180;
    const target = V(c.x, c.y, c.h);
    this.cam.position.set(target.x + Math.cos(el) * Math.cos(az) * D, target.y + Math.sin(el) * D, target.z + Math.cos(el) * Math.sin(az) * D);
    this.cam.lookAt(target);
    // frame the model away from the text card: to the right (left in Arabic), or upward on a phone
    const narrow = this.w < 720, rtl = document.documentElement.dir === "rtl";
    const ox = narrow ? 0 : (rtl ? 1 : -1) * this.w * .14, oy = narrow ? this.h * .16 : 0, key = `${this.w}|${this.h}|${ox}|${oy}`;
    if (key !== this.offKey) { this.offKey = key; this.cam.setViewOffset(this.w, this.h, ox, oy, this.w, this.h); }
    this.sun.position.set(target.x - 30, 70, target.z + 40); this.sun.target.position.set(target.x, 0, target.z);
    this.anim.forEach(f => f(t));
    this.r.render(this.scene, this.cam);
    const v = new Vector3(), cv = this.cv.getBoundingClientRect(), card = this.avoid && this.avoid.getBoundingClientRect();
    this.pins.forEach(el => {
      v.copy(V(+el.dataset.x, +el.dataset.y, +el.dataset.z)).project(this.cam);
      const x = (v.x + 1) / 2 * this.w, y = (1 - v.y) / 2 * this.h, sx = cv.left + x, sy = cv.top + y;
      // a pin fades out where its label would run over the text card
      const hidden = card && sx > card.left - 200 && sx < card.right - 60 && sy > card.top - 70 && sy < card.bottom + 20;
      const on = !hidden && v.z < 1 && x > -200 && x < this.w + 200 && y > -200 && y < this.h + 200;
      el.style.transform = `translate(${x.toFixed(1)}px, ${y.toFixed(1)}px)`; el.style.opacity = on ? 1 : 0;
    });
  }
}
