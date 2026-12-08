/* "In figures": a close view of rows of white server cabinets, drawers on their fronts and lights blinking, cables
   with teal lines on the floor. Scrolling dollies the camera in along the rows, and pins carrying Lezrag's numbers
   appear one by one over the cabinets. Three coordinates here: x along a row, y up, z toward the camera. */
import {
  WebGLRenderer, Scene as TScene, PerspectiveCamera, Color, Fog, PlaneGeometry, BoxGeometry, BufferGeometry,
  Float32BufferAttribute, Mesh, InstancedMesh, LineSegments, Points, Object3D, MeshStandardMaterial,
  MeshBasicMaterial, LineBasicMaterial, PointsMaterial, ShadowMaterial, HemisphereLight, DirectionalLight, Vector3,
  PCFShadowMap, SRGBColorSpace, PMREMGenerator, ACESFilmicToneMapping,
} from "three";
import { RoundedBoxGeometry } from "three/addons/geometries/RoundedBoxGeometry.js";
import { RoomEnvironment } from "three/addons/environments/RoomEnvironment.js";
import { ticker, progress, span, calm, radial } from "./common.src.js";

const PAPER = 0xeef0ef, TEAL = 0x1fbfa4, TEAL_L = 0x3fe0c5;
const ROWS = 4, PER = 11, W = 1.25, GAP = 5.2;          // cabinets per row, cabinet pitch, distance between rows
const CW = 1.18, CH = 2.7, CD = 1.15;                    // a cabinet's size

function build(scene) {
  const anim = [], dummy = new Object3D();
  const cab = new MeshStandardMaterial({ color: 0xf7f8f7, roughness: .55, metalness: 0 });
  const slot = new MeshStandardMaterial({ color: 0x5b626b, roughness: .5 });
  const plate = new MeshStandardMaterial({ color: 0xdfe3e1, roughness: .6 });
  const led = new MeshStandardMaterial({ color: 0xffffff, emissive: 0xffffff, emissiveIntensity: .0, roughness: .4 });
  const n = ROWS * PER, SLOTS = 11;

  // the cabinets, one instanced mesh; the drawers and their handles, two more
  const cabs = new InstancedMesh(new RoundedBoxGeometry(CW, CH, CD, 3, .05), cab, n);
  const plates = new InstancedMesh(new BoxGeometry(CW * .8, .15, .02), plate, n * SLOTS);
  const slots = new InstancedMesh(new BoxGeometry(CW * .78, .026, .03), slot, n * SLOTS);
  const leds = new InstancedMesh(new BoxGeometry(.05, .05, .02), led, n * SLOTS);
  cabs.castShadow = cabs.receiveShadow = true;
  let k = 0, j = 0;
  for (let r = 0; r < ROWS; r++) for (let i = 0; i < PER; i++) {
    const x = i * W, z = -r * GAP;
    dummy.position.set(x, CH / 2, z); dummy.updateMatrix(); cabs.setMatrixAt(k++, dummy.matrix);
    for (let s = 0; s < SLOTS; s++) {
      const y = .32 + s * .205;
      dummy.position.set(x, y, z + CD / 2 + .005); dummy.updateMatrix(); plates.setMatrixAt(j, dummy.matrix);
      dummy.position.set(x, y - .045, z + CD / 2 + .015); dummy.updateMatrix(); slots.setMatrixAt(j, dummy.matrix);
      dummy.position.set(x + CW * .34, y + .03, z + CD / 2 + .02); dummy.updateMatrix(); leds.setMatrixAt(j, dummy.matrix);
      leds.setColorAt(j, new Color(0xb9c0be)); j++;
    }
  }
  scene.add(cabs, plates, slots, leds);
  // a few lights blink teal, a different few each moment
  const grey = new Color(0xb9c0be), teal = new Color(TEAL_L); let last = -1;
  anim.push(t => {
    const step = Math.floor(t * 5); if (step === last) return; last = step;
    for (let q = 0; q < n * SLOTS; q++) leds.setColorAt(q, ((q * 7919 + step * 31) % 23) < 3 ? teal : grey);
    leds.instanceColor.needsUpdate = true;
  });

  // the floor: shadows, dots, a soft dark band under each row, and cable ribbons along the aisles
  const f = new Mesh(new PlaneGeometry(200, 200), new ShadowMaterial({ opacity: .16, depthWrite: false }));
  f.rotation.x = -Math.PI / 2; f.receiveShadow = true; scene.add(f);
  const d = [];
  for (let x = -40; x <= 60; x += .5) for (let z = -40; z <= 30; z += .5) d.push(x, .003, z);
  const dg = new BufferGeometry(); dg.setAttribute("position", new Float32BufferAttribute(d, 3));
  scene.add(new Points(dg, new PointsMaterial({ color: 0x8b9391, size: 1.6, sizeAttenuation: false, depthWrite: false })));
  const shade = new MeshBasicMaterial({ map: radial([[0, "rgba(20,24,28,.35)"], [.6, "rgba(20,24,28,.12)"], [1, "rgba(20,24,28,0)"]]), transparent: true, depthWrite: false });
  for (let r = 0; r < ROWS; r++) {
    const m = new Mesh(new PlaneGeometry(PER * W + 3, CD + 2.4), shade); m.rotation.x = -Math.PI / 2;
    m.position.set((PER - 1) * W / 2, .006, -r * GAP); scene.add(m);
  }
  const grey2 = [], teal2 = [];
  for (let r = 0; r < ROWS + 1; r++) {
    const z0 = -r * GAP + 2.3;
    for (let q = 0; q < 12; q++) {
      const z = z0 + q * .07, hot = q === 2 || q === 9, a = hot ? teal2 : grey2;
      // along the aisle, then bending 45° toward the front at the right end
      a.push(-30, .01, z, PER * W + 2 + q * .07, .01, z, PER * W + 2 + q * .07, .01, z, PER * W + 6 + q * .07, .01, z + 4);
    }
  }
  const lg = (pts, c, o) => { const g = new BufferGeometry(); g.setAttribute("position", new Float32BufferAttribute(pts, 3)); scene.add(new LineSegments(g, new LineBasicMaterial({ color: c, transparent: o < 1, opacity: o }))); };
  lg(grey2, 0x8a918f, .45); lg(teal2, TEAL, 1);
  return anim;
}

export class Racks {
  /** [section]: the tall section; [canvas]: its sticky canvas; [pins]: elements with data-x/y/z (three units),
   *  shown one by one as the camera comes in. */
  constructor(section, canvas, pins, avoid) {
    this.avoid = avoid; this.sec = section; this.cv = canvas; this.pins = pins; this.p = 0; this.sp = 0; this.mx = 0; this.smx = 0;
    const r = this.r = new WebGLRenderer({ canvas, antialias: true });
    r.setClearColor(new Color(PAPER)); r.outputColorSpace = SRGBColorSpace; r.toneMapping = ACESFilmicToneMapping; r.toneMappingExposure = .95;
    r.shadowMap.enabled = true; r.shadowMap.type = PCFShadowMap;
    const s = this.scene = new TScene(); s.fog = new Fog(PAPER, 30, 75);
    s.environment = new PMREMGenerator(r).fromScene(new RoomEnvironment(), .04).texture; s.environmentIntensity = .6;
    s.add(new HemisphereLight(0xffffff, 0xd5dad8, .5));
    const sun = new DirectionalLight(0xffffff, 2.2); sun.position.set(-8, 22, 14); sun.target.position.set(6, 0, -6);
    sun.castShadow = true; sun.shadow.mapSize.set(2048, 2048); sun.shadow.radius = 4; sun.shadow.bias = -.0004;
    Object.assign(sun.shadow.camera, { left: -22, right: 22, top: 22, bottom: -22, near: 1, far: 60 });
    s.add(sun, sun.target);
    this.anim = build(s);
    this.cam = new PerspectiveCamera(32, 1, .5, 200);
    new ResizeObserver(() => this.resize()).observe(canvas); this.resize();
    addEventListener("pointermove", e => { this.mx = e.clientX / innerWidth - .5; }, { passive: true });
    ticker.add(t => this.frame(t));
  }
  resize() {
    const r = this.cv.getBoundingClientRect(); this.w = r.width; this.h = r.height;
    this.r.setPixelRatio(Math.min(2, devicePixelRatio || 1)); this.r.setSize(r.width, r.height, false);
    this.cam.aspect = r.width / Math.max(1, r.height); this.cam.updateProjectionMatrix(); this.force = true;
  }
  frame(now) {
    const dt = Math.min(.1, now - (this.last || now)); this.last = now;
    const st = progress(this.sec); this.p = st.p;
    if (!st.visible && !this.force) return; this.force = false;
    this.sp = calm ? this.p : this.sp + (this.p - this.sp) * (1 - Math.exp(-dt * 9));
    this.smx += (this.mx - this.smx) * (1 - Math.exp(-dt * 3));
    // from high and far to low and close along the front row; on a phone the camera stays a little further back
    const e = span(this.sp, 0, 1), far = this.w < 720 ? 1.35 : 1;
    const lerp = (a, b) => a + (b - a) * e;
    const pos = new Vector3(lerp(26, 15) * far, lerp(13, 4.2), lerp(22, 9.5) * far), tgt = new Vector3(lerp(7, 2), lerp(1, 1.6), lerp(-4, -3));
    pos.x += this.smx * 1.5;
    this.cam.position.copy(pos); this.cam.lookAt(tgt);
    // keep the cabinets clear of the text card: shifted right (left in Arabic), or up on a phone
    const narrow = this.w < 720, rtl = document.documentElement.dir === "rtl";
    const ox = narrow ? 0 : (rtl ? 1 : -1) * this.w * .16, oy = narrow ? this.h * .14 : 0, key = `${this.w}|${this.h}|${ox}|${oy}`;
    if (key !== this.offKey) { this.offKey = key; this.cam.setViewOffset(this.w, this.h, ox, oy, this.w, this.h); }
    this.anim.forEach(f => f(calm ? 0 : now));
    this.r.render(this.scene, this.cam);
    const v = new Vector3(), N = this.pins.length, cv = this.cv.getBoundingClientRect();
    const card = this.avoid && [...this.avoid.children].map(c => c.getBoundingClientRect());
    this.pins.forEach((el, i) => {
      v.set(+el.dataset.x, +el.dataset.y, +el.dataset.z).project(this.cam);
      const x = (v.x + 1) / 2 * this.w, y = (1 - v.y) / 2 * this.h;
      const shown = this.sp > .04 + i / N * .8 && v.z < 1 && x > -40 && x < this.w + 40 && y > -40 && y < this.h + 40;
      // a pin and its label (below and to the right of it) fade out over the title or the text of the card
      const sx = cv.left + x, sy = cv.top + y;
      const over = card && card.some(r => sx + 230 > r.left && sx - 50 < r.right && sy + 90 > r.top && sy - 20 < r.bottom);
      el.style.transform = `translate(${x.toFixed(1)}px, ${y.toFixed(1)}px)`; el.classList.toggle("on", shown); el.classList.toggle("hide", !!over);
    });
  }
}
