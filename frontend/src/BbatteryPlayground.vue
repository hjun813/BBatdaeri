<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch } from "vue";
import * as THREE from "three";
import { RoomEnvironment } from "three/examples/jsm/environments/RoomEnvironment.js";
import { PlugZap, FileCheck2, Volume2, VolumeX } from "lucide-vue-next";

const props = defineProps({
  battery: { type: Number, required: true },
  category: { type: String, default: "CAFE" },
  userTitle: { type: String, default: "대리님" },
});

const emit = defineEmits(["update:battery", "approved", "charged"]);

const stageEl = ref(null);
const mode = ref("idle"); // 'idle' | 'walking' | 'grabbed' | 'falling' | 'charging_walk' | 'charging' | 'paper_storm'
const chargingGoal = ref(false);
const leaveApproved = ref(sessionStorage.getItem("bb_leave_approved") === "1");
const stampAnimating = ref(false);
const customBubble = ref("");
let bubbleTimer = null;

// Arcade mini-game combo & hit-popups
const comboCount = ref(0);
const comboBounce = ref(false);
const stageShake = ref(false);
const hitPopups = ref([]); // { id, x, y, num, label, tier }
let popupIdSeq = 0;
let shakeTimer = null;
let comboBounceTimer = null;

// ── Storage helpers (safe in private mode / blocked storage) ──
function lsGet(key, fallback = null) {
  try {
    const v = localStorage.getItem(key);
    return v === null ? fallback : v;
  } catch {
    return fallback;
  }
}
function lsSet(key, val) {
  try {
    localStorage.setItem(key, String(val));
  } catch {
    /* ignore */
  }
}
const reducedMotion =
  typeof window !== "undefined" && !!window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;

// ── Service polish state ──
const soundOn = ref(lsGet("bb_sound", "1") !== "0");
const showCoach = ref(lsGet("bb_pg_coach", "0") !== "1");
const coachPos = ref({ x: -999, y: -999 });
const sceneReady = ref(false);
const webglFailed = ref(false);
const hoverTarget = ref(null); // 'char' | 'paper' | 'outlet' | null
const chargeProgress = ref(0);
const CHARGE_DURATION = 2.2;

const speechBubble = computed(() => {
  if (customBubble.value) return customBubble.value;
  if (mode.value === "charging") return "찌릿⚡ 급속 충전 중!! 살 것 같아요!";
  if (mode.value === "charging_walk") return "콘센트다!! 충전하러 갑니다~ (잡지 마세요! 🔌)";
  if (leaveApproved.value) {
    return `${props.userTitle}, 칼퇴 결재 완료! 저를 잡아보거나 코스를 추천받아 보세요 🔋`;
  }
  if (props.battery < 40) {
    return `${props.userTitle}, 배터리가 간당해요… 콘센트로 보내주시거나 잡아보세요 🪫`;
  }
  if (props.battery >= 80) {
    return `${props.userTitle}, 오늘 컨디션 최고! 퇴근길 코스 추천 받아볼까요? ⚡`;
  }
  return `${props.userTitle}, 오늘도 고생 많으셨어요! 저를 잡아보거나 버튼을 눌러보세요 🔋`;
});

function showBubble(text, ms = 3400) {
  customBubble.value = text;
  clearTimeout(bubbleTimer);
  bubbleTimer = setTimeout(() => {
    customBubble.value = "";
  }, ms);
}

// Typewriter speech bubble (full text reserved invisibly so the bubble never jumps)
const typedBubble = ref("");
let typeTimer = null;
watch(
  speechBubble,
  (txt) => {
    clearInterval(typeTimer);
    const chars = Array.from(txt || "");
    if (reducedMotion || !chars.length) {
      typedBubble.value = txt || "";
      return;
    }
    let i = 0;
    typedBubble.value = "";
    typeTimer = setInterval(() => {
      i += 2;
      typedBubble.value = chars.slice(0, i).join("");
      if (i >= chars.length) clearInterval(typeTimer);
    }, 18);
  },
  { immediate: true },
);

// ── Tiny WebAudio synth (no asset files, only ever triggered by user gestures) ──
let audioCtx = null;
function sfx(type) {
  if (!soundOn.value) return;
  try {
    const AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) return;
    audioCtx ||= new AC();
    if (audioCtx.state === "suspended") audioCtx.resume();
    const t0 = audioCtx.currentTime;
    const tone = (freq, dur, { wave = "sine", vol = 0.07, delay = 0, slide = 0 } = {}) => {
      const o = audioCtx.createOscillator();
      const g = audioCtx.createGain();
      o.type = wave;
      o.frequency.setValueAtTime(freq, t0 + delay);
      if (slide) o.frequency.exponentialRampToValueAtTime(Math.max(40, freq + slide), t0 + delay + dur);
      g.gain.setValueAtTime(0.0001, t0 + delay);
      g.gain.exponentialRampToValueAtTime(vol, t0 + delay + 0.012);
      g.gain.exponentialRampToValueAtTime(0.0001, t0 + delay + dur);
      o.connect(g);
      g.connect(audioCtx.destination);
      o.start(t0 + delay);
      o.stop(t0 + delay + dur + 0.03);
    };
    switch (type) {
      case "hit":
        tone(620 + Math.min(comboCount.value, 14) * 38, 0.09, { wave: "triangle" });
        break;
      case "urgent":
        tone(880, 0.08, { wave: "triangle" });
        tone(1320, 0.14, { wave: "triangle", delay: 0.06 });
        break;
      case "bomb":
        tone(190, 0.32, { wave: "sawtooth", vol: 0.06, slide: -120 });
        break;
      case "miss":
        tone(300, 0.12, { wave: "square", vol: 0.025, slide: -110 });
        break;
      case "count":
        tone(540, 0.12);
        break;
      case "go":
        tone(780, 0.16, { wave: "triangle" });
        tone(1170, 0.22, { wave: "triangle", delay: 0.08 });
        break;
      case "pop":
        tone(480, 0.09, { slide: 360 });
        break;
      case "thud":
        tone(150, 0.16, { vol: 0.11, slide: -70 });
        break;
      case "charge":
        tone(420, 0.5, { vol: 0.045, slide: 640 });
        break;
      case "win":
        [523, 659, 784, 1047].forEach((f, i) => tone(f, 0.2, { wave: "triangle", delay: i * 0.09 }));
        break;
    }
  } catch {
    /* audio is optional */
  }
}

function haptic(pattern) {
  try {
    navigator.vibrate?.(pattern);
  } catch {
    /* ignore */
  }
}

function toggleSound() {
  soundOn.value = !soundOn.value;
  lsSet("bb_sound", soundOn.value ? "1" : "0");
  if (soundOn.value) sfx("pop");
}

function dismissCoach() {
  if (!showCoach.value) return;
  showCoach.value = false;
  lsSet("bb_pg_coach", "1");
}

// ── Arcade feedback (popups in stage pixel coordinates) ──
function pushPopup({ x, y, num, label, tier, ttl = 760 }) {
  if (!stageEl.value) return;
  const rect = stageEl.value.getBoundingClientRect();
  const cx = Math.max(40, Math.min(rect.width - 48, x));
  const cy = Math.max(70, Math.min(rect.height - 46, y));
  const id = ++popupIdSeq;
  hitPopups.value.push({ id, x: cx, y: cy, num, label, tier });
  if (hitPopups.value.length > 8) hitPopups.value.shift();
  setTimeout(() => {
    hitPopups.value = hitPopups.value.filter((p) => p.id !== id);
  }, ttl);
}

function clientToStage(clientX, clientY) {
  const rect = stageEl.value.getBoundingClientRect();
  return { x: clientX - rect.left, y: clientY - rect.top };
}

const _projVec = new THREE.Vector3();
function worldToStage(x, y, z) {
  const rect = stageEl.value.getBoundingClientRect();
  _projVec.set(x, y, z).project(camera);
  return { x: ((_projVec.x + 1) / 2) * rect.width, y: ((1 - _projVec.y) / 2) * rect.height };
}

function bumpCombo() {
  comboBounce.value = false;
  clearTimeout(comboBounceTimer);
  requestAnimationFrame(() => {
    comboBounce.value = true;
    comboBounceTimer = setTimeout(() => {
      comboBounce.value = false;
    }, 260);
  });
}

function shakeStage() {
  if (reducedMotion) return;
  stageShake.value = false;
  clearTimeout(shakeTimer);
  requestAnimationFrame(() => {
    stageShake.value = true;
    shakeTimer = setTimeout(() => {
      stageShake.value = false;
    }, 150);
  });
}

// Three.js scene objects
let renderer, scene, camera, pmremGenerator, envRT, resizeObserver;
let rafId = null;
let lastTime = 0;

// Character parts
let charRoot, charHitBox, headGroup, batteryInnerLight, batteryGlowSprite, contactShadow;
let batteryDiscMats = [];
let batteryActiveCount = 4;
let leftArmPivot, rightArmPivot, leftLegPivot, rightLegPivot;
let leftEye, rightEye, leftEyelid, rightEyelid;
let happyMouth, tiredMouth;

// Environment interactive parts
let outletGroup, outletGlowMat;
let chargeCordMesh, chargeOrb;
let clockMinuteHand;

// Interactive arrays
const paperMeshes = [];
const sparkMeshes = [];

// World constants
const FLOOR_Y = -1.04;
const MIN_X = -1.78;
const MAX_X = 1.66;
const OUTLET_X = 2.08;
const OUTLET_STOP_X = 1.3;

// Physics state
const pos = { x: -0.08, y: FLOOR_Y, z: 0.24 };
let velY = 0;
let velX = 0;
let targetX = -0.08;
let targetYaw = 0.08;
let currentYaw = 0.08;
let idleCooldown = 1.5;
let walkPhase = 0;
let blinkTimer = 2.6;
let stormTimeLeft = 0;
let stormSpawnAccum = 0;
let chargeTimeLeft = 0;
let chargeSparkAccum = 0;
let squashY = 1;
let grabQuipIndex = 0;
let pokeQuipIndex = 0;
let pokeCount = 0;
let pokeResetTimer = 0;
let dizzyTimer = 0;
let happyTimer = 0;
let lookNdcX = 0;
let lookNdcY = 0;
let pointerOnStage = false;
let hourHandPivot = null;

// Raycaster & Dragging
const raycaster = new THREE.Raycaster();
const pointerNDC = new THREE.Vector2();
const dragPlane = new THREE.Plane(new THREE.Vector3(0, 0, 1), -0.24);
const dragIntersect = new THREE.Vector3();
let activePointerId = null;
let dragOffsetX = 0;
let dragOffsetY = 0;
let dragStartX = 0;
let dragStartY = 0;
let dragStartTime = 0;
let dragMoved = false;
let lastDragX = 0;
let lastDragY = 0;
let lastDragTime = 0;

const paperTypes = [
  { label: "결재 요청", color: "#ef4444", sub: "야근 승인서" },
  { label: "긴급 보고", color: "#f97316", sub: "금일 마감" },
  { label: "기안서", color: "#3b82f6", sub: "팀장님 확인" },
  { label: "수정 요청", color: "#eab308", sub: "최종_진짜최종" },
  { label: "회의록", color: "#64748b", sub: "18:00 리뷰" },
];
const paperTextures = new Map();

function getPaperTexture(typeObj, stamped = false) {
  const key = `${typeObj.label}_${stamped ? 1 : 0}`;
  if (paperTextures.has(key)) return paperTextures.get(key);

  const canvas = document.createElement("canvas");
  canvas.width = 256;
  canvas.height = 320;
  const ctx = canvas.getContext("2d");

  ctx.fillStyle = stamped ? "#dcfce7" : "#ffffff";
  ctx.fillRect(0, 0, 256, 320);

  ctx.strokeStyle = stamped ? "#10b981" : "#94a3b8";
  ctx.lineWidth = 8;
  ctx.strokeRect(4, 4, 248, 312);

  ctx.fillStyle = stamped ? "#10b981" : typeObj.color;
  ctx.fillRect(18, 18, 220, 48);
  ctx.fillStyle = "#ffffff";
  ctx.font = "bold 26px sans-serif";
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.fillText(typeObj.label, 128, 43);

  ctx.strokeStyle = "#cbd5e1";
  ctx.lineWidth = 2.5;
  ctx.strokeRect(132, 78, 106, 44);
  ctx.beginPath();
  ctx.moveTo(167, 78);
  ctx.lineTo(167, 122);
  ctx.moveTo(202, 78);
  ctx.lineTo(202, 122);
  ctx.moveTo(132, 96);
  ctx.lineTo(238, 96);
  ctx.stroke();

  ctx.fillStyle = "#334155";
  ctx.font = "bold 16px sans-serif";
  ctx.textAlign = "left";
  ctx.fillText(typeObj.sub, 22, 100);

  ctx.fillStyle = "#cbd5e1";
  for (let i = 0; i < 5; i++) {
    ctx.fillRect(22, 142 + i * 22, i === 4 ? 120 : 210, 9);
  }
  ctx.fillStyle = "#e2e8f0";
  ctx.fillRect(22, 256, 210, 42);
  ctx.fillStyle = "#94a3b8";
  ctx.fillRect(36, 278, 22, 20);
  ctx.fillRect(70, 266, 22, 32);
  ctx.fillStyle = typeObj.color;
  ctx.fillRect(104, 262, 22, 36);
  ctx.fillStyle = "#10b981";
  ctx.fillRect(138, 272, 22, 26);

  if (stamped) {
    ctx.save();
    ctx.translate(128, 175);
    ctx.rotate(-0.24);
    ctx.strokeStyle = "#059669";
    ctx.lineWidth = 10;
    ctx.beginPath();
    ctx.arc(0, 0, 64, 0, Math.PI * 2);
    ctx.stroke();
    ctx.fillStyle = "rgba(236, 253, 245, 0.94)";
    ctx.fill();
    ctx.fillStyle = "#059669";
    ctx.font = "bold 38px sans-serif";
    ctx.textAlign = "center";
    ctx.textBaseline = "middle";
    ctx.fillText("승인!", 0, 2);
    ctx.restore();
  }

  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = 4;
  paperTextures.set(key, tex);
  return tex;
}

// Rich warm walnut wood floor (high contrast against bright character & papers!)
function createWalnutFloorTexture() {
  const canvas = document.createElement("canvas");
  canvas.width = 512;
  canvas.height = 512;
  const ctx = canvas.getContext("2d");
  ctx.fillStyle = "#6c4f38";
  ctx.fillRect(0, 0, 512, 512);

  const plankH = 64;
  for (let row = 0; row < 8; row++) {
    const shade = (row % 3) * 8 - 8;
    ctx.fillStyle = `rgb(${112 + shade}, ${82 + shade}, ${59 + shade})`;
    ctx.fillRect(0, row * plankH, 512, plankH - 2);
    ctx.fillStyle = "rgba(48, 32, 18, 0.14)";
    for (let g = 0; g < 3; g++) {
      ctx.fillRect(0, row * plankH + 14 + g * 18, 512, 2);
    }
    ctx.fillStyle = "rgba(38, 24, 14, 0.45)";
    ctx.fillRect(0, (row + 1) * plankH - 2, 512, 2);
    const offset = (row % 2) * 180 + 96;
    ctx.fillRect(offset, row * plankH, 2, plankH);
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.wrapS = THREE.RepeatWrapping;
  tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(3, 2);
  return tex;
}

// Cozy twilight Seoul cityscape window (deep dusk indigo -> warm orange horizon + lit building windows)
function createTwilightWindowTexture() {
  const canvas = document.createElement("canvas");
  canvas.width = 256;
  canvas.height = 256;
  const ctx = canvas.getContext("2d");

  const grad = ctx.createLinearGradient(0, 0, 0, 256);
  grad.addColorStop(0, "#172540");
  grad.addColorStop(0.5, "#3b3f6b");
  grad.addColorStop(0.82, "#c26d5a");
  grad.addColorStop(1, "#f2a663");
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, 256, 256);

  // Crescent moon & stars
  ctx.fillStyle = "rgba(255, 248, 214, 0.85)";
  for (const [sx, sy, sr] of [
    [36, 34, 2],
    [92, 26, 1.5],
    [164, 42, 2],
    [212, 28, 1.8],
    [134, 58, 1.5],
  ]) {
    ctx.beginPath();
    ctx.arc(sx, sy, sr, 0, Math.PI * 2);
    ctx.fill();
  }

  // City buildings with warm glowing office windows
  const buildings = [
    [6, 154, 38, 102],
    [50, 128, 32, 128],
    [88, 162, 42, 94],
    [136, 136, 36, 120],
    [178, 158, 30, 98],
    [212, 122, 40, 134],
  ];
  for (const [bx, by, bw, bh] of buildings) {
    ctx.fillStyle = "#161f33";
    ctx.fillRect(bx, by, bw, bh);
    ctx.fillStyle = "rgba(255, 226, 145, 0.78)";
    for (let wy = by + 10; wy < 246; wy += 16) {
      for (let wx = bx + 6; wx < bx + bw - 8; wx += 10) {
        if ((wx + wy) % 3 !== 0) {
          ctx.fillRect(wx, wy, 5, 7);
        }
      }
    }
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createClockFaceTexture() {
  const canvas = document.createElement("canvas");
  canvas.width = 160;
  canvas.height = 160;
  const ctx = canvas.getContext("2d");
  ctx.fillStyle = "#fefcf6";
  ctx.beginPath();
  ctx.arc(80, 80, 76, 0, Math.PI * 2);
  ctx.fill();

  for (let i = 0; i < 12; i++) {
    const a = (i / 12) * Math.PI * 2;
    const r1 = i % 3 === 0 ? 54 : 60;
    const r2 = 68;
    ctx.strokeStyle = i === 6 ? "#10b981" : "#475569";
    ctx.lineWidth = i % 3 === 0 ? 5 : 2.5;
    ctx.beginPath();
    ctx.moveTo(80 + Math.sin(a) * r1, 80 - Math.cos(a) * r1);
    ctx.lineTo(80 + Math.sin(a) * r2, 80 - Math.cos(a) * r2);
    ctx.stroke();
  }
  ctx.fillStyle = "#0f6b46";
  ctx.font = "bold 17px sans-serif";
  ctx.textAlign = "center";
  ctx.fillText("18:00", 80, 52);

  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createContactShadowTexture() {
  const canvas = document.createElement("canvas");
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext("2d");
  const grad = ctx.createRadialGradient(64, 64, 10, 64, 64, 58);
  grad.addColorStop(0, "rgba(12, 18, 28, 0.58)");
  grad.addColorStop(0.55, "rgba(12, 18, 28, 0.24)");
  grad.addColorStop(1, "rgba(12, 18, 28, 0)");
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, 128, 128);
  return new THREE.CanvasTexture(canvas);
}

function createCheekTexture() {
  const canvas = document.createElement("canvas");
  canvas.width = 64;
  canvas.height = 64;
  const ctx = canvas.getContext("2d");
  const grad = ctx.createRadialGradient(32, 32, 4, 32, 32, 30);
  grad.addColorStop(0, "rgba(255, 112, 138, 0.94)");
  grad.addColorStop(0.55, "rgba(255, 145, 162, 0.44)");
  grad.addColorStop(1, "rgba(255, 145, 162, 0)");
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, 64, 64);
  return new THREE.CanvasTexture(canvas);
}

function createIdCardTexture() {
  const canvas = document.createElement("canvas");
  canvas.width = 96;
  canvas.height = 128;
  const ctx = canvas.getContext("2d");
  ctx.fillStyle = "#ffffff";
  ctx.fillRect(0, 0, 96, 128);
  ctx.strokeStyle = "#cbd5e1";
  ctx.lineWidth = 6;
  ctx.strokeRect(3, 3, 90, 122);
  ctx.fillStyle = "#dbeafe";
  ctx.fillRect(16, 22, 64, 58);
  ctx.fillStyle = "#4b77a8";
  ctx.beginPath();
  ctx.arc(48, 43, 13, 0, Math.PI * 2);
  ctx.fill();
  ctx.beginPath();
  ctx.arc(48, 82, 22, Math.PI, 0);
  ctx.fill();
  ctx.fillStyle = "#475569";
  ctx.fillRect(22, 92, 52, 7);
  ctx.fillStyle = "#94a3b8";
  ctx.fillRect(28, 106, 40, 5);
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createClipboardPaperTexture() {
  const canvas = document.createElement("canvas");
  canvas.width = 96;
  canvas.height = 128;
  const ctx = canvas.getContext("2d");
  ctx.fillStyle = "#fffaf0";
  ctx.fillRect(0, 0, 96, 128);
  ctx.fillStyle = "#b8afa0";
  for (let i = 0; i < 6; i++) {
    ctx.fillRect(14, 24 + i * 16, i === 5 ? 42 : 68, 6);
  }
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createLaptopScreenTexture() {
  const canvas = document.createElement("canvas");
  canvas.width = 128;
  canvas.height = 84;
  const ctx = canvas.getContext("2d");
  ctx.fillStyle = "#0b1322";
  ctx.fillRect(0, 0, 128, 84);
  ctx.fillStyle = "#10b981";
  ctx.fillRect(12, 14, 52, 8);
  ctx.fillStyle = "#334155";
  ctx.fillRect(12, 30, 104, 6);
  ctx.fillRect(12, 42, 86, 6);
  ctx.fillStyle = "#38bdf8";
  ctx.fillRect(12, 56, 22, 16);
  ctx.fillStyle = "#34d399";
  ctx.fillRect(40, 50, 22, 22);
  ctx.fillStyle = "#fbbf24";
  ctx.fillRect(68, 60, 22, 12);
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createGlowHaloTexture() {
  const canvas = document.createElement("canvas");
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext("2d");
  const grad = ctx.createRadialGradient(64, 64, 6, 64, 64, 62);
  grad.addColorStop(0, "rgba(255, 255, 255, 0.95)");
  grad.addColorStop(0.32, "rgba(255, 255, 255, 0.52)");
  grad.addColorStop(0.68, "rgba(255, 255, 255, 0.16)");
  grad.addColorStop(1, "rgba(255, 255, 255, 0)");
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, 128, 128);
  return new THREE.CanvasTexture(canvas);
}

function segmentColorHex(level) {
  if (level >= 70) return 0x26ff6e;
  if (level >= 40) return 0xffc400;
  return 0xff2b2b;
}

function buildCharacter() {
  charRoot = new THREE.Group();

  // Invisible generous hitbox for easy grabbing
  charHitBox = new THREE.Mesh(
    new THREE.BoxGeometry(1.5, 2.08, 1.18),
    new THREE.MeshBasicMaterial({ visible: false }),
  );
  charHitBox.position.set(0, 0.98, 0);
  charRoot.add(charHitBox);

  const suitMat = new THREE.MeshStandardMaterial({
    color: 0x243b5c,
    roughness: 0.68,
    metalness: 0.06,
  });
  const suitDarkMat = new THREE.MeshStandardMaterial({
    color: 0x192b45,
    roughness: 0.65,
  });
  const shirtMat = new THREE.MeshStandardMaterial({
    color: 0xffffff,
    roughness: 0.48,
  });
  const tieMat = new THREE.MeshStandardMaterial({
    color: 0x1d4ed8,
    roughness: 0.38,
  });
  const handMat = new THREE.MeshStandardMaterial({
    color: 0xf0d5c4,
    roughness: 0.82,
  });
  const shoeMat = new THREE.MeshStandardMaterial({
    color: 0x141d2c,
    roughness: 0.2,
    metalness: 0.22,
  });
  const metalMat = new THREE.MeshStandardMaterial({
    color: 0xe6edf5,
    roughness: 0.16,
    metalness: 0.92,
  });
  const beltMat = new THREE.MeshStandardMaterial({
    color: 0x171d26,
    roughness: 0.28,
  });
  const glassMat = new THREE.MeshPhysicalMaterial({
    color: 0xffffff,
    roughness: 0.04,
    metalness: 0.02,
    transparent: true,
    opacity: 0.16,
    clearcoat: 1.0,
    clearcoatRoughness: 0.04,
    envMapIntensity: 1.6,
    depthWrite: false,
  });

  // ── 1. LEGS & GLOSSY DRESS SHOES ──
  const buildLeg = (side) => {
    const pivot = new THREE.Group();
    pivot.position.set(side * 0.2, 0.36, 0);

    const pant = new THREE.Mesh(new THREE.CylinderGeometry(0.158, 0.136, 0.28, 20), suitMat);
    pant.position.set(0, -0.14, 0);
    pant.castShadow = true;
    pivot.add(pant);

    const shoeBase = new THREE.Mesh(new THREE.SphereGeometry(0.148, 18, 14), shoeMat);
    shoeBase.scale.set(0.95, 0.62, 1.38);
    shoeBase.position.set(0, -0.29, 0.06);
    shoeBase.castShadow = true;
    pivot.add(shoeBase);

    const shoeSole = new THREE.Mesh(new THREE.BoxGeometry(0.24, 0.04, 0.34), beltMat);
    shoeSole.position.set(0, -0.34, 0.06);
    pivot.add(shoeSole);

    return pivot;
  };
  leftLegPivot = buildLeg(-1);
  rightLegPivot = buildLeg(1);
  charRoot.add(leftLegPivot, rightLegPivot);

  // ── 2. SUIT TORSO, SHIRT, TIE, BELT & ID BADGE ──
  const pelvis = new THREE.Mesh(new THREE.SphereGeometry(0.46, 24, 18), suitMat);
  pelvis.scale.set(1.06, 0.52, 0.78);
  pelvis.position.set(0, 0.34, 0);
  pelvis.castShadow = true;
  charRoot.add(pelvis);

  const torso = new THREE.Mesh(new THREE.CylinderGeometry(0.48, 0.5, 0.52, 32), suitMat);
  torso.scale.set(1.06, 1, 0.76);
  torso.position.set(0, 0.61, 0);
  torso.castShadow = true;
  charRoot.add(torso);

  const shoulderGeo = new THREE.SphereGeometry(0.16, 16, 14);
  const lShoulder = new THREE.Mesh(shoulderGeo, suitMat);
  lShoulder.position.set(-0.46, 0.8, 0.01);
  const rShoulder = new THREE.Mesh(shoulderGeo, suitMat);
  rShoulder.position.set(0.46, 0.8, 0.01);
  charRoot.add(lShoulder, rShoulder);

  const shirtPanel = new THREE.Mesh(new THREE.BoxGeometry(0.42, 0.48, 0.14), shirtMat);
  shirtPanel.position.set(0, 0.63, 0.32);
  charRoot.add(shirtPanel);

  const collarGeo = new THREE.BoxGeometry(0.24, 0.14, 0.06);
  const lCollar = new THREE.Mesh(collarGeo, shirtMat);
  lCollar.position.set(-0.15, 0.85, 0.35);
  lCollar.rotation.set(0.18, 0.15, -0.34);
  const rCollar = new THREE.Mesh(collarGeo, shirtMat);
  rCollar.position.set(0.15, 0.85, 0.35);
  rCollar.rotation.set(0.18, -0.15, 0.34);
  charRoot.add(lCollar, rCollar);

  const knot = new THREE.Mesh(new THREE.SphereGeometry(0.072, 14, 14), tieMat);
  knot.scale.set(1.12, 0.85, 0.7);
  knot.position.set(0, 0.8, 0.4);
  charRoot.add(knot);

  const tieBlade = new THREE.Mesh(new THREE.CylinderGeometry(0.045, 0.088, 0.28, 4), tieMat);
  tieBlade.scale.set(1.2, 1, 0.32);
  tieBlade.rotation.y = Math.PI / 4;
  tieBlade.position.set(0, 0.63, 0.4);
  charRoot.add(tieBlade);

  const tieTip = new THREE.Mesh(new THREE.ConeGeometry(0.088, 0.1, 4), tieMat);
  tieTip.scale.set(1.2, 1, 0.32);
  tieTip.rotation.z = Math.PI;
  tieTip.rotation.y = Math.PI / 4;
  tieTip.position.set(0, 0.44, 0.4);
  charRoot.add(tieTip);

  const lapelGeo = new THREE.BoxGeometry(0.17, 0.46, 0.08);
  const lLapel = new THREE.Mesh(lapelGeo, suitDarkMat);
  lLapel.position.set(-0.24, 0.66, 0.36);
  lLapel.rotation.set(0, 0.22, -0.2);
  const rLapel = new THREE.Mesh(lapelGeo, suitDarkMat);
  rLapel.position.set(0.24, 0.66, 0.36);
  rLapel.rotation.set(0, -0.22, 0.2);
  charRoot.add(lLapel, rLapel);

  const btnGeo = new THREE.CylinderGeometry(0.028, 0.028, 0.02, 12);
  const btn1 = new THREE.Mesh(btnGeo, beltMat);
  btn1.rotation.x = Math.PI / 2;
  btn1.position.set(-0.22, 0.56, 0.4);
  const btn2 = new THREE.Mesh(btnGeo, beltMat);
  btn2.rotation.x = Math.PI / 2;
  btn2.position.set(-0.22, 0.46, 0.4);
  charRoot.add(btn1, btn2);

  const belt = new THREE.Mesh(new THREE.CylinderGeometry(0.46, 0.46, 0.075, 32), beltMat);
  belt.scale.set(1.02, 1, 0.78);
  belt.position.set(0, 0.37, 0);
  charRoot.add(belt);

  const buckle = new THREE.Mesh(new THREE.BoxGeometry(0.13, 0.095, 0.04), metalMat);
  buckle.position.set(0, 0.37, 0.36);
  charRoot.add(buckle);
  const buckleInner = new THREE.Mesh(new THREE.BoxGeometry(0.08, 0.052, 0.045), beltMat);
  buckleInner.position.set(0, 0.37, 0.36);
  charRoot.add(buckleInner);

  const strapMat = new THREE.MeshStandardMaterial({ color: 0x3b82f6, roughness: 0.55 });
  const strap = new THREE.Mesh(new THREE.TorusGeometry(0.12, 0.015, 8, 18, Math.PI), strapMat);
  strap.rotation.z = -0.35;
  strap.position.set(0.28, 0.82, 0.35);
  charRoot.add(strap);

  const idClip = new THREE.Mesh(new THREE.BoxGeometry(0.06, 0.05, 0.03), metalMat);
  idClip.position.set(0.32, 0.71, 0.38);
  charRoot.add(idClip);

  const idCard = new THREE.Mesh(
    new THREE.BoxGeometry(0.16, 0.21, 0.02),
    new THREE.MeshStandardMaterial({ map: createIdCardTexture(), roughness: 0.3 }),
  );
  idCard.position.set(0.33, 0.59, 0.39);
  idCard.rotation.set(-0.08, -0.22, -0.06);
  charRoot.add(idCard);

  // ── 3. ARMS, CUFFS, PLUSH HANDS & CLIPBOARD ──
  const buildArm = (side, withClipboard) => {
    const pivot = new THREE.Group();
    pivot.position.set(side * 0.5, 0.78, 0.02);

    const sleeve = new THREE.Mesh(new THREE.CapsuleGeometry(0.118, 0.22, 8, 16), suitMat);
    sleeve.position.set(side * 0.06, -0.14, 0.04);
    sleeve.rotation.z = side * 0.22;
    sleeve.castShadow = true;
    pivot.add(sleeve);

    const cuff = new THREE.Mesh(new THREE.CylinderGeometry(0.102, 0.106, 0.055, 16), shirtMat);
    cuff.position.set(side * 0.1, -0.29, 0.06);
    cuff.rotation.z = side * 0.22;
    pivot.add(cuff);

    const paw = new THREE.Mesh(new THREE.SphereGeometry(0.118, 16, 16), handMat);
    paw.scale.set(0.95, 1.05, 0.85);
    paw.position.set(side * 0.12, -0.37, 0.09);
    paw.castShadow = true;
    pivot.add(paw);

    const thumb = new THREE.Mesh(new THREE.SphereGeometry(0.052, 10, 10), handMat);
    thumb.position.set(side * 0.02, -0.35, 0.12);
    pivot.add(thumb);

    if (withClipboard) {
      const board = new THREE.Group();
      board.position.set(-0.18, -0.34, 0.21);
      board.rotation.set(-0.18, 0.3, 0.24);

      const wood = new THREE.Mesh(
        new THREE.BoxGeometry(0.32, 0.42, 0.03),
        new THREE.MeshStandardMaterial({ color: 0xb98552, roughness: 0.65 }),
      );
      wood.castShadow = true;
      board.add(wood);

      const sheet = new THREE.Mesh(
        new THREE.PlaneGeometry(0.26, 0.34),
        new THREE.MeshStandardMaterial({ map: createClipboardPaperTexture(), roughness: 0.75 }),
      );
      sheet.position.set(0, -0.02, 0.017);
      board.add(sheet);

      const clip = new THREE.Mesh(new THREE.BoxGeometry(0.13, 0.055, 0.035), metalMat);
      clip.position.set(0, 0.175, 0.02);
      board.add(clip);

      pivot.add(board);
    }
    return pivot;
  };
  leftArmPivot = buildArm(-1, true);
  rightArmPivot = buildArm(1, false);
  charRoot.add(leftArmPivot, rightArmPivot);

  // ── 4. GLASS BATTERY DOME + CRISP RIM + 4 NEON GLOWING DISCS ──
  headGroup = new THREE.Group();
  headGroup.position.set(0, 1.32, 0);

  batteryInnerLight = new THREE.PointLight(0x26ff6e, 2.4, 3.8);
  batteryInnerLight.position.set(0, -0.05, 0.45);
  headGroup.add(batteryInnerLight);

  // Additive neon glow halo radiating from active battery discs
  batteryGlowSprite = new THREE.Sprite(
    new THREE.SpriteMaterial({
      map: createGlowHaloTexture(),
      color: 0x26ff6e,
      transparent: true,
      opacity: 0.68,
      blending: THREE.AdditiveBlending,
      depthWrite: false,
    }),
  );
  batteryGlowSprite.position.set(0, -0.08, 0.14);
  batteryGlowSprite.scale.set(1.55, 1.25, 1);
  headGroup.add(batteryGlowSprite);

  batteryDiscMats = [];
  const discYs = [-0.24, -0.08, 0.08, 0.24];
  for (let i = 0; i < 4; i++) {
    const dMat = new THREE.MeshStandardMaterial({
      color: 0x26ff6e,
      emissive: 0x26ff6e,
      emissiveIntensity: 1.65,
      roughness: 0.16,
      metalness: 0.02,
      toneMapped: false,
    });
    const disc = new THREE.Mesh(new THREE.CylinderGeometry(0.415, 0.415, 0.125, 36), dMat);
    disc.position.set(0, discYs[i], 0);
    headGroup.add(disc);
    batteryDiscMats.push(dMat);

    const ring = new THREE.Mesh(new THREE.TorusGeometry(0.415, 0.024, 12, 36), dMat);
    ring.rotation.x = Math.PI / 2;
    ring.position.set(0, discYs[i] + 0.055, 0);
    headGroup.add(ring);
  }

  const domePoints = [
    new THREE.Vector2(0.0, 0.46),
    new THREE.Vector2(0.28, 0.46),
    new THREE.Vector2(0.42, 0.43),
    new THREE.Vector2(0.485, 0.34),
    new THREE.Vector2(0.498, 0.22),
    new THREE.Vector2(0.498, -0.34),
    new THREE.Vector2(0.44, -0.4),
  ];
  const domeGeo = new THREE.LatheGeometry(domePoints, 48);
  const glassDome = new THREE.Mesh(domeGeo, glassMat);
  glassDome.castShadow = true;
  headGroup.add(glassDome);

  // Subtle stylized crisp glass edge outline (separates head sharply from any background!)
  const domeOutline = new THREE.Mesh(
    domeGeo,
    new THREE.MeshBasicMaterial({
      color: 0x162436,
      side: THREE.BackSide,
      transparent: true,
      opacity: 0.38,
    }),
  );
  domeOutline.scale.set(1.03, 1.02, 1.03);
  headGroup.add(domeOutline);

  const domeRim = new THREE.Mesh(
    new THREE.TorusGeometry(0.46, 0.025, 12, 36),
    metalMat,
  );
  domeRim.rotation.x = Math.PI / 2;
  domeRim.position.set(0, -0.39, 0);
  headGroup.add(domeRim);

  // Brushed silver (+) terminal
  const flange = new THREE.Mesh(new THREE.CylinderGeometry(0.28, 0.31, 0.04, 36), metalMat);
  flange.position.set(0, 0.47, 0);
  flange.castShadow = true;
  headGroup.add(flange);

  const terminalCap = new THREE.Mesh(new THREE.CylinderGeometry(0.18, 0.19, 0.15, 36), metalMat);
  terminalCap.position.set(0, 0.555, 0);
  terminalCap.castShadow = true;
  headGroup.add(terminalCap);

  const terminalTopRound = new THREE.Mesh(
    new THREE.SphereGeometry(0.18, 28, 14, 0, Math.PI * 2, 0, Math.PI / 2),
    metalMat,
  );
  terminalTopRound.scale.set(1, 0.28, 1);
  terminalTopRound.position.set(0, 0.625, 0);
  headGroup.add(terminalTopRound);

  // ── 5. EXPRESSIVE FACE ──
  const eyeMat = new THREE.MeshStandardMaterial({ color: 0x0b1120, roughness: 0.06, metalness: 0.15 });
  const shineMat = new THREE.MeshBasicMaterial({ color: 0xffffff });
  const lidMat = new THREE.MeshStandardMaterial({ color: 0xedc8b2, roughness: 0.72 });

  const buildEye = (side) => {
    const g = new THREE.Group();
    g.position.set(side * 0.19, 0.04, 0.47);
    g.rotation.y = side * 0.24;

    const ball = new THREE.Mesh(new THREE.SphereGeometry(0.068, 18, 18), eyeMat);
    ball.scale.set(0.95, 1.05, 0.72);
    g.add(ball);

    const shineBig = new THREE.Mesh(new THREE.SphereGeometry(0.022, 10, 10), shineMat);
    shineBig.position.set(-0.02, 0.026, 0.046);
    g.add(shineBig);

    const shineTiny = new THREE.Mesh(new THREE.SphereGeometry(0.01, 8, 8), shineMat);
    shineTiny.position.set(0.022, -0.02, 0.045);
    g.add(shineTiny);

    const lid = new THREE.Mesh(
      new THREE.SphereGeometry(0.082, 16, 12, 0, Math.PI * 2, 0, Math.PI * 0.56),
      lidMat,
    );
    lid.scale.set(1.06, 0.92, 0.86);
    lid.position.set(0, 0.015, 0.008);
    lid.rotation.z = side * 0.18;
    lid.visible = false;
    g.add(lid);

    return { group: g, lid };
  };

  const lEyeObj = buildEye(-1);
  const rEyeObj = buildEye(1);
  leftEye = lEyeObj.group;
  rightEye = rEyeObj.group;
  leftEyelid = lEyeObj.lid;
  rightEyelid = rEyeObj.lid;
  headGroup.add(leftEye, rightEye);

  const cheekMat = new THREE.MeshBasicMaterial({
    map: createCheekTexture(),
    transparent: true,
    depthWrite: false,
  });
  const cheekGeo = new THREE.PlaneGeometry(0.2, 0.15);
  const lCheek = new THREE.Mesh(cheekGeo, cheekMat);
  lCheek.position.set(-0.29, -0.05, 0.415);
  lCheek.rotation.y = -0.52;
  const rCheek = new THREE.Mesh(cheekGeo, cheekMat);
  rCheek.position.set(0.29, -0.05, 0.415);
  rCheek.rotation.y = 0.52;
  headGroup.add(lCheek, rCheek);

  happyMouth = new THREE.Mesh(new THREE.TorusGeometry(0.068, 0.016, 10, 22, Math.PI), eyeMat);
  happyMouth.rotation.z = Math.PI;
  happyMouth.position.set(0, -0.03, 0.5);
  headGroup.add(happyMouth);

  tiredMouth = new THREE.Mesh(new THREE.TorusGeometry(0.058, 0.016, 10, 20, Math.PI), eyeMat);
  tiredMouth.position.set(0, -0.095, 0.5);
  tiredMouth.visible = false;
  headGroup.add(tiredMouth);

  charRoot.add(headGroup);
  charRoot.position.set(pos.x, pos.y, pos.z);
  scene.add(charRoot);

  // Soft grounded contact shadow right beneath 빳대리 (shrinks when lifted!)
  contactShadow = new THREE.Mesh(
    new THREE.PlaneGeometry(1.38, 0.72),
    new THREE.MeshBasicMaterial({
      map: createContactShadowTexture(),
      transparent: true,
      depthWrite: false,
    }),
  );
  contactShadow.rotation.x = -Math.PI / 2;
  contactShadow.position.set(pos.x, FLOOR_Y + 0.01, pos.z);
  scene.add(contactShadow);
}

function buildOfficeStage() {
  // Rich Warm Walnut Wood Floor
  const floor = new THREE.Mesh(
    new THREE.PlaneGeometry(14, 7),
    new THREE.MeshStandardMaterial({
      map: createWalnutFloorTexture(),
      roughness: 0.78,
      metalness: 0.04,
    }),
  );
  floor.rotation.x = -Math.PI / 2;
  floor.position.set(0, FLOOR_Y, 0);
  floor.receiveShadow = true;
  scene.add(floor);

  // Deep Cozy Evening Sage-Slate Office Wall (makes glowing character & white papers POP!)
  const wall = new THREE.Mesh(
    new THREE.PlaneGeometry(14, 7),
    new THREE.MeshStandardMaterial({ color: 0x2a3b47, roughness: 0.92 }),
  );
  wall.position.set(0, 1.5, -1.08);
  wall.receiveShadow = true;
  scene.add(wall);

  // Subtle Lower Wainscoting Panel + Warm Wood Trim
  const wainscot = new THREE.Mesh(
    new THREE.PlaneGeometry(14, 1.25),
    new THREE.MeshStandardMaterial({ color: 0x22313c, roughness: 0.88 }),
  );
  wainscot.position.set(0, FLOOR_Y + 0.62, -1.06);
  wainscot.receiveShadow = true;
  scene.add(wainscot);

  const trimMat = new THREE.MeshStandardMaterial({ color: 0x4b3b2e, roughness: 0.65 });
  const chairRail = new THREE.Mesh(new THREE.BoxGeometry(14, 0.06, 0.06), trimMat);
  chairRail.position.set(0, FLOOR_Y + 1.25, -1.04);
  scene.add(chairRail);

  const baseboard = new THREE.Mesh(new THREE.BoxGeometry(14, 0.22, 0.08), trimMat);
  baseboard.position.set(0, FLOOR_Y + 0.11, -1.03);
  scene.add(baseboard);

  // ── 1. TWILIGHT SEOUL CITY WINDOW (Positioned Left so it frames, not clashes with, head!) ──
  const winGroup = new THREE.Group();
  winGroup.position.set(-0.98, 0.82, -1.04);

  const frameMat = new THREE.MeshStandardMaterial({ color: 0x1a2632, roughness: 0.5 });
  const skyPlane = new THREE.Mesh(
    new THREE.PlaneGeometry(1.56, 1.22),
    new THREE.MeshBasicMaterial({ map: createTwilightWindowTexture() }),
  );
  skyPlane.position.z = 0.01;
  winGroup.add(skyPlane);

  const topBar = new THREE.Mesh(new THREE.BoxGeometry(1.68, 0.08, 0.08), frameMat);
  topBar.position.set(0, 0.63, 0.03);
  const botSill = new THREE.Mesh(new THREE.BoxGeometry(1.76, 0.08, 0.14), frameMat);
  botSill.position.set(0, -0.63, 0.05);
  const leftBar = new THREE.Mesh(new THREE.BoxGeometry(0.08, 1.32, 0.08), frameMat);
  leftBar.position.set(-0.8, 0, 0.03);
  const rightBar = new THREE.Mesh(new THREE.BoxGeometry(0.08, 1.32, 0.08), frameMat);
  rightBar.position.set(0.8, 0, 0.03);
  const midV = new THREE.Mesh(new THREE.BoxGeometry(0.045, 1.22, 0.05), frameMat);
  midV.position.set(0, 0, 0.03);
  const midH = new THREE.Mesh(new THREE.BoxGeometry(1.58, 0.04, 0.05), frameMat);
  midH.position.set(0, 0.06, 0.03);
  winGroup.add(topBar, botSill, leftBar, rightBar, midV, midH);
  scene.add(winGroup);

  // ── 2. 18:00 칼퇴 3D WALL CLOCK (Right Back Wall) ──
  const clockGroup = new THREE.Group();
  clockGroup.position.set(1.25, 0.96, -1.01);

  const clockRim = new THREE.Mesh(
    new THREE.CylinderGeometry(0.32, 0.32, 0.06, 32),
    new THREE.MeshStandardMaterial({ color: 0x10b981, roughness: 0.35 }),
  );
  clockRim.rotation.x = Math.PI / 2;
  clockRim.castShadow = true;
  clockGroup.add(clockRim);

  const clockFace = new THREE.Mesh(
    new THREE.CircleGeometry(0.28, 32),
    new THREE.MeshBasicMaterial({ map: createClockFaceTexture() }),
  );
  clockFace.position.z = 0.035;
  clockGroup.add(clockFace);

  const handMat = new THREE.MeshBasicMaterial({ color: 0x191f28 });
  hourHandPivot = new THREE.Group();
  hourHandPivot.position.set(0, 0, 0.042);
  const hourHand = new THREE.Mesh(new THREE.BoxGeometry(0.022, 0.13, 0.01), handMat);
  hourHand.position.y = 0.055;
  hourHandPivot.add(hourHand);
  clockGroup.add(hourHandPivot);

  clockMinuteHand = new THREE.Group();
  clockMinuteHand.position.set(0, 0, 0.046);
  const minBar = new THREE.Mesh(new THREE.BoxGeometry(0.016, 0.19, 0.01), new THREE.MeshBasicMaterial({ color: 0x0f6b46 }));
  minBar.position.y = 0.085;
  clockMinuteHand.add(minBar);
  clockGroup.add(clockMinuteHand);
  scene.add(clockGroup);

  // ── 3. COZY 3D MINI OFFICE DESK + LAPTOP + COFFEE MUG ──
  const deskGroup = new THREE.Group();
  deskGroup.position.set(-1.58, FLOOR_Y, -0.58);
  const oakMat = new THREE.MeshStandardMaterial({ color: 0xa97d54, roughness: 0.62 });
  const legMat = new THREE.MeshStandardMaterial({ color: 0x1e293b, roughness: 0.5 });

  const deskTop = new THREE.Mesh(new THREE.BoxGeometry(1.16, 0.07, 0.58), oakMat);
  deskTop.position.y = 0.68;
  deskTop.castShadow = true;
  deskTop.receiveShadow = true;
  deskGroup.add(deskTop);

  for (const lx of [-0.5, 0.5]) {
    for (const lz of [-0.22, 0.22]) {
      const leg = new THREE.Mesh(new THREE.CylinderGeometry(0.025, 0.025, 0.68, 10), legMat);
      leg.position.set(lx, 0.34, lz);
      leg.castShadow = true;
      deskGroup.add(leg);
    }
  }

  const laptopBase = new THREE.Mesh(
    new THREE.BoxGeometry(0.42, 0.025, 0.28),
    new THREE.MeshStandardMaterial({ color: 0xcbd5e1, roughness: 0.25, metalness: 0.7 }),
  );
  laptopBase.position.set(-0.08, 0.73, 0.02);
  laptopBase.rotation.y = 0.18;
  deskGroup.add(laptopBase);

  const laptopLid = new THREE.Mesh(
    new THREE.BoxGeometry(0.42, 0.28, 0.02),
    new THREE.MeshStandardMaterial({ color: 0x94a3b8, roughness: 0.25, metalness: 0.7 }),
  );
  laptopLid.position.set(-0.1, 0.86, -0.11);
  laptopLid.rotation.set(-0.16, 0.18, 0);
  deskGroup.add(laptopLid);

  const screen = new THREE.Mesh(
    new THREE.PlaneGeometry(0.38, 0.24),
    new THREE.MeshBasicMaterial({ map: createLaptopScreenTexture() }),
  );
  screen.position.set(0, 0, 0.012);
  laptopLid.add(screen);

  const mug = new THREE.Mesh(
    new THREE.CylinderGeometry(0.065, 0.058, 0.12, 16),
    new THREE.MeshStandardMaterial({ color: 0xf8fafc, roughness: 0.25 }),
  );
  mug.position.set(0.32, 0.78, 0.06);
  mug.castShadow = true;
  deskGroup.add(mug);
  const coffeeTop = new THREE.Mesh(
    new THREE.CircleGeometry(0.056, 14),
    new THREE.MeshBasicMaterial({ color: 0x452814 }),
  );
  coffeeTop.rotation.x = -Math.PI / 2;
  coffeeTop.position.set(0.32, 0.842, 0.06);
  deskGroup.add(coffeeTop);
  scene.add(deskGroup);

  // ── 4. DETAILED 3D TERRACOTTA POTTED PLANT ──
  const plantGroup = new THREE.Group();
  plantGroup.position.set(-2.18, FLOOR_Y, -0.02);
  const terraMat = new THREE.MeshStandardMaterial({ color: 0xc96543, roughness: 0.72 });
  const potBody = new THREE.Mesh(new THREE.CylinderGeometry(0.22, 0.16, 0.34, 20), terraMat);
  potBody.position.y = 0.17;
  potBody.castShadow = true;
  const potRim = new THREE.Mesh(new THREE.CylinderGeometry(0.245, 0.235, 0.065, 20), terraMat);
  potRim.position.y = 0.34;
  potRim.castShadow = true;
  const soil = new THREE.Mesh(
    new THREE.CircleGeometry(0.21, 16),
    new THREE.MeshStandardMaterial({ color: 0x3b2818, roughness: 0.95 }),
  );
  soil.rotation.x = -Math.PI / 2;
  soil.position.y = 0.375;
  plantGroup.add(potBody, potRim, soil);

  const leafMat1 = new THREE.MeshStandardMaterial({ color: 0x16a34a, roughness: 0.42, side: THREE.DoubleSide });
  const leafMat2 = new THREE.MeshStandardMaterial({ color: 0x22c55e, roughness: 0.42, side: THREE.DoubleSide });
  const leafAngles = [
    { ry: 0.2, tilt: 0.45, s: 1.0, m: leafMat1 },
    { ry: 1.5, tilt: 0.52, s: 0.9, m: leafMat2 },
    { ry: 2.8, tilt: 0.48, s: 0.95, m: leafMat1 },
    { ry: 4.1, tilt: 0.55, s: 0.85, m: leafMat2 },
    { ry: 5.3, tilt: 0.42, s: 1.05, m: leafMat1 },
  ];
  for (const lf of leafAngles) {
    const stem = new THREE.Group();
    stem.position.y = 0.36;
    stem.rotation.y = lf.ry;
    const stalk = new THREE.Mesh(new THREE.CylinderGeometry(0.012, 0.016, 0.22, 6), leafMat1);
    stalk.position.set(0.05, 0.11, 0);
    stalk.rotation.z = -0.35;
    const blade = new THREE.Mesh(new THREE.SphereGeometry(0.13 * lf.s, 14, 10), lf.m);
    blade.scale.set(1.25, 0.22, 0.82);
    blade.position.set(0.16, 0.22, 0);
    blade.rotation.z = lf.tilt;
    blade.castShadow = true;
    stem.add(stalk, blade);
    plantGroup.add(stem);
  }
  scene.add(plantGroup);

  // ── 5. 3D WALL OUTLET + CURVED CHARGING CABLE ──
  outletGroup = new THREE.Group();
  outletGroup.position.set(OUTLET_X, FLOOR_Y + 0.78, 0.08);

  const outletPlate = new THREE.Mesh(
    new THREE.BoxGeometry(0.16, 0.66, 0.5),
    new THREE.MeshStandardMaterial({ color: 0xf8fafc, roughness: 0.25 }),
  );
  outletPlate.castShadow = true;
  outletGroup.add(outletPlate);

  const well = new THREE.Mesh(
    new THREE.CylinderGeometry(0.17, 0.17, 0.04, 24),
    new THREE.MeshStandardMaterial({ color: 0xdbe2ea, roughness: 0.4 }),
  );
  well.rotation.z = Math.PI / 2;
  well.position.set(-0.075, 0, 0);
  outletGroup.add(well);

  const holeMat = new THREE.MeshStandardMaterial({ color: 0x0f172a, roughness: 0.35 });
  const h1 = new THREE.Mesh(new THREE.CylinderGeometry(0.032, 0.032, 0.04, 14), holeMat);
  h1.rotation.z = Math.PI / 2;
  h1.position.set(-0.088, 0, -0.07);
  const h2 = new THREE.Mesh(new THREE.CylinderGeometry(0.032, 0.032, 0.04, 14), holeMat);
  h2.rotation.z = Math.PI / 2;
  h2.position.set(-0.088, 0, 0.07);
  outletGroup.add(h1, h2);

  outletGlowMat = new THREE.MeshStandardMaterial({
    color: 0x10b981,
    emissive: 0x10b981,
    emissiveIntensity: 0.25,
    roughness: 0.2,
  });
  const ledRing = new THREE.Mesh(new THREE.TorusGeometry(0.2, 0.025, 12, 32), outletGlowMat);
  ledRing.rotation.y = Math.PI / 2;
  ledRing.position.set(-0.09, 0, 0);
  outletGroup.add(ledRing);
  scene.add(outletGroup);

  const cordCurve = new THREE.QuadraticBezierCurve3(
    new THREE.Vector3(OUTLET_STOP_X + 0.32, FLOOR_Y + 0.72, 0.2),
    new THREE.Vector3((OUTLET_STOP_X + OUTLET_X) / 2, FLOOR_Y + 0.42, 0.16),
    new THREE.Vector3(OUTLET_X - 0.08, FLOOR_Y + 0.78, 0.08),
  );
  chargeCordMesh = new THREE.Mesh(
    new THREE.TubeGeometry(cordCurve, 20, 0.034, 10, false),
    new THREE.MeshStandardMaterial({
      color: 0x10b981,
      emissive: 0x34d399,
      emissiveIntensity: 0.95,
      roughness: 0.2,
    }),
  );
  chargeCordMesh.visible = false;
  scene.add(chargeCordMesh);

  chargeOrb = new THREE.Mesh(
    new THREE.SphereGeometry(0.08, 14, 14),
    new THREE.MeshBasicMaterial({ color: 0xfef08a }),
  );
  chargeOrb.visible = false;
  chargeOrb.userData.curve = cordCurve;
  scene.add(chargeOrb);
}

function updateBatteryVisuals() {
  if (!batteryDiscMats.length) return;
  const activeCount = Math.max(1, Math.min(4, Math.ceil((props.battery / 100) * 4)));
  batteryActiveCount = activeCount;
  const hex = segmentColorHex(props.battery);
  if (batteryInnerLight) {
    batteryInnerLight.color.setHex(hex);
    batteryInnerLight.intensity = props.battery < 40 ? 2.6 : 2.1;
  }
  if (batteryGlowSprite) {
    batteryGlowSprite.material.color.setHex(hex);
    // Center the neon glow halo on the active lit discs!
    const centerY = -0.24 + ((activeCount - 1) * 0.16) / 2;
    batteryGlowSprite.position.y = centerY;
    batteryGlowSprite.scale.set(1.5, 0.72 + activeCount * 0.2, 1);
  }
  for (let i = 0; i < 4; i++) {
    const mat = batteryDiscMats[i];
    if (i < activeCount) {
      mat.color.setHex(hex);
      mat.emissive.setHex(hex);
      mat.emissiveIntensity = props.battery < 40 ? 1.85 : 1.45;
      mat.toneMapped = false;
      mat.opacity = 1;
      mat.transparent = false;
    } else {
      mat.color.setHex(0x64748b);
      mat.emissive.setHex(0x000000);
      mat.emissiveIntensity = 0;
      mat.toneMapped = true;
      mat.opacity = 0.22;
      mat.transparent = true;
    }
  }
}

function createCurvedPaperGeometry() {
  const geo = new THREE.PlaneGeometry(0.54, 0.66, 4, 5);
  const posAttr = geo.attributes.position;
  for (let i = 0; i < posAttr.count; i++) {
    const x = posAttr.getX(i);
    const y = posAttr.getY(i);
    const bend = Math.sin(y * 5.2) * 0.048 + Math.cos(x * 4.5) * 0.025;
    posAttr.setZ(i, bend);
  }
  geo.computeVertexNormals();
  return geo;
}

function spawn3DPaper(yExtra = 0) {
  const typeObj = paperTypes[Math.floor(Math.random() * paperTypes.length)];
  const mesh = new THREE.Mesh(
    createCurvedPaperGeometry(),
    new THREE.MeshStandardMaterial({
      map: getPaperTexture(typeObj, false),
      side: THREE.DoubleSide,
      roughness: 0.45,
    }),
  );
  mesh.position.set(
    -1.65 + Math.random() * 3.3,
    2.45 + yExtra + Math.random() * 0.8,
    0.15 + Math.random() * 0.75,
  );
  mesh.rotation.set(
    (Math.random() - 0.5) * 0.6,
    (Math.random() - 0.5) * 0.7,
    (Math.random() - 0.5) * 0.5,
  );
  mesh.castShadow = true;
  mesh.userData = {
    isPaper: true,
    typeObj,
    stamped: false,
    vy: 0.86 + Math.random() * 0.55,
    swayPhase: Math.random() * Math.PI * 2,
    rx: (Math.random() - 0.5) * 2.1,
    ry: (Math.random() - 0.5) * 2.4,
    rz: (Math.random() - 0.5) * 1.8,
  };
  scene.add(mesh);
  paperMeshes.push(mesh);
}

function spawn3DSpark(x, y, z, colorHex = 0x34d399) {
  const mesh = new THREE.Mesh(
    new THREE.OctahedronGeometry(0.075, 0),
    new THREE.MeshBasicMaterial({ color: colorHex }),
  );
  mesh.position.set(x, y, z);
  mesh.userData = {
    vx: (Math.random() - 0.5) * 2.1,
    vy: 1.3 + Math.random() * 1.6,
    vz: (Math.random() - 0.5) * 1.2,
    life: 0.55 + Math.random() * 0.25,
  };
  scene.add(mesh);
  sparkMeshes.push(mesh);
}

function clearAllPapers() {
  while (paperMeshes.length) {
    const m = paperMeshes.pop();
    scene.remove(m);
    m.geometry.dispose();
    m.material.dispose();
  }
}

function triggerPaperStorm() {
  dismissCoach();
  chargingGoal.value = false;
  chargeProgress.value = 0;
  mode.value = "paper_storm";
  stormTimeLeft = 4.8;
  stormSpawnAccum = 0;
  comboCount.value = 0;
  hitPopups.value = [];
  clearAllPapers();
  sfx("pop");
  for (let i = 0; i < 5; i++) {
    spawn3DPaper(i * 0.3);
  }
}

function triggerChargeWalk() {
  dismissCoach();
  if (props.battery >= 100) {
    sfx("pop");
    showBubble("이미 100% 풀충전이에요! 이제 퇴근 코스 추천 받아볼까요? ⚡", 3200);
    return;
  }
  clearAllPapers();
  chargingGoal.value = true;
  if (mode.value !== "grabbed") {
    mode.value = "charging_walk";
    targetYaw = Math.PI / 2.2;
    sfx("pop");
    showBubble("콘센트 발견!! 충전하러 갑니다~ (잡지 마세요! 🔌)", 3600);
  }
}

const grabNormalQuips = [
  "으악!! 공중에 들렸다!! 내려놔 주세요~ 😵",
  "야근 시키려고 잡으신 건 아니죠?! 🥺",
  "앗 간지러워요! 놔주시면 칼퇴 코스 찾아올게요 😆",
  "콘센트 쪽에 내려주시면 바로 충전할게요! 🔌",
];
const grabChargeQuips = [
  "어어!! 잡지 마세요!! 콘센트 코앞인데 충전해야 해요!! ⚡😫",
  "지금 방전 직전이에요! 제발 콘센트로 보내주세요!! 🔌😭",
  "안 돼요!! 왼쪽으로 끌어가지 마세요!! 충전할래요!! 🪫",
];
const pokeQuips = [
  "앗! 깜짝이야! 퇴근 준비 다 되셨나요? 😆",
  "톡톡! 오늘도 버텨내느라 정말 고생 많으셨어요 💚",
  "헤헤, 저를 잡아서 휙 던져보실 수도 있어요! 🎈",
  "퇴근 결재 눌러서 떨어지는 서류들을 승인해보세요! 📄",
];
const dizzyQuips = [
  "으어어… 세상이 빙글빙글 돌아요… 💫😵",
  "어지러워요 대리님!! 칼퇴 전엔 살려주세요 🌀",
];

function updateNDC(e) {
  const rect = renderer.domElement.getBoundingClientRect();
  pointerNDC.x = ((e.clientX - rect.left) / rect.width) * 2 - 1;
  pointerNDC.y = -((e.clientY - rect.top) / rect.height) * 2 + 1;
}

function triggerPokeReaction(clientX, clientY) {
  pokeCount += 1;
  pokeResetTimer = 1.4;
  squashY = 1.24;
  velY = 3.2;
  mode.value = "falling";
  sfx("pop");
  haptic(12);

  const pt = clientToStage(clientX, clientY);
  if (pokeCount >= 3) {
    pokeCount = 0;
    dizzyTimer = 2.1;
    pushPopup({ x: pt.x, y: pt.y - 10, num: "💫", label: "어질어질!", tier: "great" });
    showBubble(dizzyQuips[Math.floor(Math.random() * dizzyQuips.length)], 3000);
    for (let i = 0; i < 6; i++) {
      spawn3DSpark(pos.x, pos.y + 1.55, pos.z + 0.1, 0xfbbf24);
    }
  } else {
    happyTimer = 1.3;
    pushPopup({ x: pt.x, y: pt.y - 10, num: "♥", label: "톡!", tier: "good", ttl: 620 });
    showBubble(pokeQuips[pokeQuipIndex % pokeQuips.length], 2800);
    pokeQuipIndex += 1;
    for (let i = 0; i < 4; i++) {
      spawn3DSpark(pos.x, pos.y + 1.45, pos.z + 0.15, 0x34d399);
    }
  }
}

function onPointerDown(e) {
  if (!renderer || !camera) return;
  dismissCoach();
  updateNDC(e);
  raycaster.setFromCamera(pointerNDC, camera);

  // 1. Click falling papers -> punchy 1! 2! 3! COMBO popup + screen shake!
  if (paperMeshes.length > 0) {
    const paperHits = raycaster.intersectObjects(paperMeshes, false);
    if (paperHits.length > 0) {
      const p = paperHits[0].object;
      if (!p.userData.stamped) {
        p.userData.stamped = true;
        p.material.map = getPaperTexture(p.userData.typeObj, true);
        p.material.needsUpdate = true;
        p.userData.vy = -1.8;
        p.scale.setScalar(1.26);

        comboCount.value += 1;
        const pt = clientToStage(e.clientX, e.clientY);
        const tier = comboCount.value >= 6 ? "fever" : comboCount.value >= 3 ? "great" : "good";
        const label = comboCount.value >= 6 ? "FEVER!" : comboCount.value >= 3 ? "COMBO!" : "승인!";
        pushPopup({ x: pt.x, y: pt.y, num: `${comboCount.value}!`, label, tier });
        bumpCombo();
        shakeStage();
        sfx("hit");
        haptic(10);

        for (let i = 0; i < 7; i++) {
          spawn3DSpark(
            p.position.x,
            p.position.y,
            p.position.z,
            comboCount.value >= 5 ? 0xfbbf24 : i % 2 === 0 ? 0x10b981 : 0x38bdf8,
          );
        }

        setTimeout(() => {
          const idx = paperMeshes.indexOf(p);
          if (idx !== -1) {
            paperMeshes.splice(idx, 1);
            scene.remove(p);
            p.geometry.dispose();
            p.material.dispose();
          }
        }, 240);
        return;
      }
    }
  }

  // 2. Click directly on the 3D wall outlet -> start charging walk!
  if (outletGroup && mode.value !== "paper_storm") {
    const outletHits = raycaster.intersectObject(outletGroup, true);
    if (outletHits.length > 0) {
      triggerChargeWalk();
      return;
    }
  }

  // 3. Grab or Tap 3D Bbattery mascot
  const charHits = raycaster.intersectObject(charHitBox, false);
  if (charHits.length > 0) {
    e.preventDefault();
    activePointerId = e.pointerId;
    renderer.domElement.setPointerCapture(activePointerId);

    if (raycaster.ray.intersectPlane(dragPlane, dragIntersect)) {
      dragOffsetX = pos.x - dragIntersect.x;
      dragOffsetY = pos.y - dragIntersect.y;
    }
    dragStartX = e.clientX;
    dragStartY = e.clientY;
    dragStartTime = performance.now();
    dragMoved = false;
    lastDragX = pos.x;
    lastDragY = pos.y;
    lastDragTime = dragStartTime;

    mode.value = "grabbed";
    velY = 0;
    velX = 0;
  }
}

function onPointerMove(e) {
  if (!renderer || !camera) return;
  updateNDC(e);
  pointerOnStage = true;
  lookNdcX = pointerNDC.x;
  lookNdcY = pointerNDC.y;

  if (mode.value === "grabbed" && e.pointerId === activePointerId) {
    raycaster.setFromCamera(pointerNDC, camera);
    if (raycaster.ray.intersectPlane(dragPlane, dragIntersect)) {
      const distPx = Math.hypot(e.clientX - dragStartX, e.clientY - dragStartY);
      if (!dragMoved && distPx > 8) {
        dragMoved = true;
        sfx("pop");
        if (chargingGoal.value) {
          showBubble(grabChargeQuips[grabQuipIndex % grabChargeQuips.length], 3600);
        } else {
          showBubble(grabNormalQuips[grabQuipIndex % grabNormalQuips.length], 3200);
        }
        grabQuipIndex += 1;
      }
      const nextX = Math.max(MIN_X, Math.min(MAX_X, dragIntersect.x + dragOffsetX));
      const nextY = Math.max(FLOOR_Y, Math.min(1.12, dragIntersect.y + dragOffsetY));
      const nowT = performance.now();
      const dtDrag = Math.max(0.012, (nowT - lastDragTime) / 1000);
      velX = Math.max(-7.5, Math.min(7.5, (nextX - lastDragX) / dtDrag));
      velY = Math.max(-6, Math.min(6.5, (nextY - lastDragY) / dtDrag));
      lastDragX = nextX;
      lastDragY = nextY;
      lastDragTime = nowT;

      pos.x = nextX;
      pos.y = nextY;
      targetYaw = Math.max(-0.85, Math.min(0.85, velX * 0.12));
    }
    return;
  }

  // Hover cursor feedback
  if (e.pointerType === "mouse") {
    raycaster.setFromCamera(pointerNDC, camera);
    if (paperMeshes.length > 0 && raycaster.intersectObjects(paperMeshes, false).length > 0) {
      hoverTarget.value = "paper";
    } else if (raycaster.intersectObject(charHitBox, false).length > 0) {
      hoverTarget.value = "char";
    } else if (mode.value !== "paper_storm" && outletGroup && raycaster.intersectObject(outletGroup, true).length > 0) {
      hoverTarget.value = "outlet";
    } else {
      hoverTarget.value = null;
    }
  }
}

function onPointerLeave() {
  pointerOnStage = false;
  hoverTarget.value = null;
}

function onPointerUp(e) {
  if (mode.value !== "grabbed" || e.pointerId !== activePointerId) return;
  activePointerId = null;

  const heldMs = performance.now() - dragStartTime;
  // Short tap without moving -> cute poke reaction!
  if (!dragMoved && heldMs < 240) {
    triggerPokeReaction(e.clientX, e.clientY);
    return;
  }

  // Dragged directly onto the wall outlet -> instant plug-in!
  if (pos.x >= 1.0 && props.battery < 100) {
    pos.x = OUTLET_STOP_X;
    pos.y = FLOOR_Y;
    velX = 0;
    velY = 0;
    chargingGoal.value = true;
    targetYaw = Math.PI / 2.2;
    mode.value = "charging";
    chargeTimeLeft = CHARGE_DURATION;
    chargeProgress.value = 0;
    chargeSparkAccum = 0;
    sfx("charge");
    haptic(20);
    showBubble("오! 직접 데려다주셨네요!! 찌릿⚡ 급속 충전 시작!", 2600);
    return;
  }

  // Strong throw -> dizzy after landing!
  if (Math.hypot(velX, velY) > 4.2) {
    dizzyTimer = 1.6;
  }

  if (pos.y > FLOOR_Y + 0.04 || Math.abs(velX) > 0.6 || velY > 0.6) {
    mode.value = "falling";
  } else {
    pos.y = FLOOR_Y;
    velX = 0;
    velY = 0;
    resumeAfterRelease();
  }
}

function resumeAfterRelease() {
  if (chargingGoal.value) {
    mode.value = "charging_walk";
    targetYaw = Math.PI / 2.2;
    showBubble("휴, 풀려났다! 다시 콘센트로 돌진!! 🔌🏃", 2600);
  } else if (stormTimeLeft > 0) {
    mode.value = "paper_storm";
  } else {
    mode.value = "idle";
    idleCooldown = 1.1;
  }
}

function animate(now) {
  if (!lastTime) lastTime = now;
  const dt = Math.min(0.05, (now - lastTime) / 1000);
  lastTime = now;

  // Real-time office wall clock
  if (clockMinuteHand && hourHandPivot) {
    const d = new Date();
    const mins = d.getMinutes() + d.getSeconds() / 60;
    const hrs = (d.getHours() % 12) + mins / 60;
    clockMinuteHand.rotation.z = -(mins / 60) * Math.PI * 2;
    hourHandPivot.rotation.z = -(hrs / 12) * Math.PI * 2;
  }

  // Decay reaction timers
  if (pokeResetTimer > 0) {
    pokeResetTimer -= dt;
    if (pokeResetTimer <= 0) pokeCount = 0;
  }
  if (dizzyTimer > 0) dizzyTimer = Math.max(0, dizzyTimer - dt);
  if (happyTimer > 0) happyTimer = Math.max(0, happyTimer - dt);

  // Sparks
  for (let i = sparkMeshes.length - 1; i >= 0; i--) {
    const sp = sparkMeshes[i];
    sp.position.x += sp.userData.vx * dt;
    sp.position.y += sp.userData.vy * dt;
    sp.position.z += sp.userData.vz * dt;
    sp.rotation.x += 6 * dt;
    sp.rotation.y += 6 * dt;
    sp.userData.life -= dt;
    sp.scale.setScalar(Math.max(0.01, sp.userData.life * 1.4));
    if (sp.userData.life <= 0) {
      scene.remove(sp);
      sp.geometry.dispose();
      sp.material.dispose();
      sparkMeshes.splice(i, 1);
    }
  }

  // Papers
  for (let i = paperMeshes.length - 1; i >= 0; i--) {
    const p = paperMeshes[i];
    p.position.y -= p.userData.vy * dt;
    p.userData.swayPhase += 2.8 * dt;
    p.position.x += Math.sin(p.userData.swayPhase) * 0.55 * dt;
    p.rotation.x += p.userData.rx * dt;
    p.rotation.y += p.userData.ry * dt;
    p.rotation.z += p.userData.rz * dt;
    if (p.position.y < FLOOR_Y - 0.35) {
      scene.remove(p);
      p.geometry.dispose();
      p.material.dispose();
      paperMeshes.splice(i, 1);
    }
  }

  // State Machine
  let isMoving = false;
  chargeCordMesh.visible = false;
  chargeOrb.visible = false;

  if (mode.value === "falling") {
    velY -= 12.2 * dt;
    pos.y += velY * dt;
    pos.x += velX * dt;
    velX *= Math.pow(0.28, dt);

    // Wall bounce
    if (pos.x < MIN_X) {
      pos.x = MIN_X;
      velX = Math.abs(velX) * 0.55;
      squashY = 1.12;
      sfx("thud");
    } else if (pos.x > MAX_X) {
      pos.x = MAX_X;
      velX = -Math.abs(velX) * 0.55;
      squashY = 1.12;
      sfx("thud");
    }

    if (pos.y <= FLOOR_Y) {
      const impact = Math.abs(velY);
      pos.y = FLOOR_Y;
      velY = 0;
      velX = 0;
      squashY = Math.max(0.7, 0.88 - impact * 0.03);
      if (impact > 2.2) {
        sfx("thud");
        haptic(14);
      }
      resumeAfterRelease();
    }
  } else if (mode.value === "idle") {
    idleCooldown -= dt;
    if (pointerOnStage) {
      targetYaw = Math.max(-0.55, Math.min(0.55, lookNdcX * 0.6));
    } else {
      targetYaw = 0.08 * Math.sin(now * 0.0014);
    }
    if (idleCooldown <= 0) {
      targetX = MIN_X + 0.3 + Math.random() * (MAX_X - MIN_X - 0.8);
      targetYaw = targetX >= pos.x ? 0.5 : -0.5;
      mode.value = "walking";
    }
  } else if (mode.value === "walking") {
    isMoving = true;
    const speed = 0.96;
    const dx = targetX - pos.x;
    if (Math.abs(dx) <= speed * dt + 0.04) {
      pos.x = targetX;
      mode.value = "idle";
      idleCooldown = 1.5 + Math.random() * 1.9;
    } else {
      pos.x += Math.sign(dx) * speed * dt;
      targetYaw = dx >= 0 ? 0.5 : -0.5;
    }
  } else if (mode.value === "charging_walk") {
    isMoving = true;
    const speed = 1.45;
    const dx = OUTLET_STOP_X - pos.x;
    if (Math.abs(dx) <= speed * dt + 0.05) {
      pos.x = OUTLET_STOP_X;
      targetYaw = Math.PI / 2.2;
      mode.value = "charging";
      chargeTimeLeft = CHARGE_DURATION;
      chargeProgress.value = 0;
      chargeSparkAccum = 0;
      sfx("charge");
      showBubble("콘센트 도착!! 찌릿⚡ 급속 충전 중이에요!!", 2400);
    } else {
      pos.x += Math.sign(dx) * speed * dt;
      targetYaw = dx >= 0 ? Math.PI / 2.2 : -Math.PI / 2.2;
    }
  } else if (mode.value === "charging") {
    chargeTimeLeft -= dt;
    chargeProgress.value = Math.min(100, Math.round((1 - Math.max(0, chargeTimeLeft) / CHARGE_DURATION) * 100));
    chargeSparkAccum += dt;
    chargeCordMesh.visible = true;
    chargeOrb.visible = true;

    const t = 1 - ((now * 0.0022) % 1);
    chargeOrb.position.copy(chargeOrb.userData.curve.getPoint(t));

    if (chargeSparkAccum >= 0.1) {
      chargeSparkAccum = 0;
      spawn3DSpark(OUTLET_X - 0.18, FLOOR_Y + 0.8, 0.08, 0xfbbf24);
      spawn3DSpark(pos.x, pos.y + 1.45, 0.25, 0x10b981);
    }
    if (chargeTimeLeft <= 0) {
      chargingGoal.value = false;
      chargeProgress.value = 0;
      const nextBattery = Math.min(100, props.battery + 15);
      emit("update:battery", nextBattery);
      emit("charged", nextBattery);
      happyTimer = 2.0;
      sfx("win");
      haptic([15, 25, 15]);
      showBubble(
        nextBattery >= 100
          ? "100% 풀충전 완료!! 오늘 퇴근길 완벽해요 ⚡🎉"
          : `충전 완료! 배터리 ${nextBattery}%까지 올라왔어요 ⚡`,
        3800,
      );
      squashY = 1.18;
      mode.value = "idle";
      idleCooldown = 1.4;
    }
  } else if (mode.value === "paper_storm") {
    isMoving = true;
    stormTimeLeft -= dt;
    stormSpawnAccum += dt;
    if (stormTimeLeft > 0.4 && stormSpawnAccum >= 0.3) {
      stormSpawnAccum = 0;
      spawn3DPaper();
    }
    const dodgeSpeed = 2.2;
    const dx = targetX - pos.x;
    if (Math.abs(dx) <= 0.16) {
      targetX = pos.x > 0 ? MIN_X + 0.3 + Math.random() * 0.6 : MAX_X - 0.3 - Math.random() * 0.6;
    } else {
      pos.x += Math.sign(dx) * dodgeSpeed * dt;
      targetYaw = dx >= 0 ? 0.65 : -0.65;
    }

    if (stormTimeLeft <= 0 && paperMeshes.length === 0) {
      leaveApproved.value = true;
      sessionStorage.setItem("bb_leave_approved", "1");
      stampAnimating.value = true;
      happyTimer = 2.0;
      sfx("win");
      haptic([15, 25, 15]);
      setTimeout(() => {
        stampAnimating.value = false;
      }, 650);
      emit("approved");
      const bonus = comboCount.value > 0 ? ` (${comboCount.value} COMBO 달성!)` : "";
      showBubble(`서류 폭탄 클리어!! 칼퇴 결재 승인 완료${bonus} ✅`, 4500);
      mode.value = "idle";
      idleCooldown = 1.4;
    }
  }

  // Outlet LED glow
  if (outletGlowMat) {
    const lit = chargingGoal.value || mode.value === "charging" || hoverTarget.value === "outlet";
    outletGlowMat.emissiveIntensity = lit ? 1.15 + Math.sin(now * 0.012) * 0.45 : 0.25;
  }

  // Live Battery Neon Glow Pulse (urgent heartbeat when low < 40%, calm breathing otherwise!)
  if (batteryGlowSprite && batteryInnerLight && batteryDiscMats.length) {
    const isLow = props.battery < 40;
    const isChargingNow = mode.value === "charging";
    const pulse = isChargingNow
      ? 0.5 + 0.5 * Math.sin(now * 0.016)
      : isLow
        ? 0.5 + 0.5 * Math.sin(now * 0.009)
        : 0.5 + 0.5 * Math.sin(now * 0.003);

    batteryGlowSprite.material.opacity = isChargingNow
      ? 0.65 + pulse * 0.32
      : isLow
        ? 0.42 + pulse * 0.48
        : 0.45 + pulse * 0.22;

    batteryInnerLight.intensity = isChargingNow
      ? 2.2 + pulse * 1.4
      : isLow
        ? 1.5 + pulse * 1.9
        : 1.8 + pulse * 0.7;

    const discEmissive = isChargingNow
      ? 1.5 + pulse * 0.85
      : isLow
        ? 1.15 + pulse * 1.15
        : 1.25 + pulse * 0.45;
    for (let i = 0; i < batteryActiveCount; i++) {
      batteryDiscMats[i].emissiveIntensity = discEmissive;
    }
  }

  // Character animation
  squashY += (1 - squashY) * Math.min(1, dt * 12);
  currentYaw += (targetYaw - currentYaw) * Math.min(1, dt * 10);

  if (mode.value === "grabbed") {
    walkPhase += dt * 24;
    leftLegPivot.rotation.x = Math.sin(walkPhase) * 0.7;
    rightLegPivot.rotation.x = -Math.sin(walkPhase) * 0.7;
    leftArmPivot.rotation.z = -1.6 + Math.sin(walkPhase * 1.2) * 0.3;
    rightArmPivot.rotation.z = 2.0 - Math.sin(walkPhase * 1.2) * 0.3;
    charRoot.rotation.z = Math.max(-0.34, Math.min(0.34, -velX * 0.04));
    velX *= 0.85;
  } else if (mode.value === "charging") {
    walkPhase += dt * 28;
    leftArmPivot.rotation.z = -0.15;
    rightArmPivot.rotation.z = 1.45;
    leftLegPivot.rotation.x = 0;
    rightLegPivot.rotation.x = 0;
    charRoot.rotation.z = Math.sin(walkPhase) * 0.05;
  } else if (isMoving) {
    const freq = mode.value === "paper_storm" ? 16 : 9.5;
    walkPhase += dt * freq;
    const swing = Math.sin(walkPhase) * 0.56;
    leftLegPivot.rotation.x = swing;
    rightLegPivot.rotation.x = -swing;
    leftArmPivot.rotation.x = -swing * 0.55;
    rightArmPivot.rotation.x = swing * 0.55;
    leftArmPivot.rotation.z = -0.05;
    rightArmPivot.rotation.z = 0.08;
    charRoot.rotation.z = Math.sin(walkPhase) * 0.065;
  } else {
    leftLegPivot.rotation.x *= 0.85;
    rightLegPivot.rotation.x *= 0.85;
    leftArmPivot.rotation.x *= 0.85;
    rightArmPivot.rotation.x *= 0.85;
    leftArmPivot.rotation.z = -0.06;
    rightArmPivot.rotation.z =
      props.battery >= 40 || happyTimer > 0
        ? 1.55 + Math.sin(now * 0.004) * 0.22
        : 0.1 + Math.sin(now * 0.002) * 0.03;
    charRoot.rotation.z *= 0.85;
  }

  // Head look-at & dizzy wobble
  if (headGroup) {
    if (dizzyTimer > 0) {
      headGroup.rotation.z = Math.sin(now * 0.022) * 0.22;
      headGroup.rotation.x = Math.cos(now * 0.018) * 0.12;
    } else if (pointerOnStage && mode.value === "idle") {
      const targetHeadX = Math.max(-0.18, Math.min(0.18, -lookNdcY * 0.2));
      headGroup.rotation.x += (targetHeadX - headGroup.rotation.x) * Math.min(1, dt * 8);
      headGroup.rotation.z *= 0.86;
    } else {
      headGroup.rotation.x *= 0.88;
      headGroup.rotation.z *= 0.88;
    }
  }

  // Facial expressions
  blinkTimer -= dt;
  const isBlinking = blinkTimer < 0.11;
  if (blinkTimer <= 0) blinkTimer = 2.5 + Math.random() * 2.4;
  const eyeScaleY = isBlinking ? 0.14 : mode.value === "grabbed" || dizzyTimer > 0 ? 1.2 : 1;
  leftEye.scale.y = eyeScaleY;
  rightEye.scale.y = eyeScaleY;

  const isTired =
    dizzyTimer > 0 ||
    (props.battery < 40 && happyTimer <= 0) ||
    mode.value === "paper_storm" ||
    (mode.value === "grabbed" && chargingGoal.value);
  leftEyelid.visible = isTired;
  rightEyelid.visible = isTired;
  happyMouth.visible = (!isTired && mode.value !== "grabbed") || happyTimer > 0;
  tiredMouth.visible = !happyMouth.visible;

  const hopY = isMoving ? Math.abs(Math.sin(walkPhase)) * 0.095 : 0;
  charRoot.position.set(pos.x, pos.y + hopY, pos.z);
  charRoot.rotation.y = currentYaw;
  charRoot.scale.set(1 / Math.sqrt(squashY), squashY, 1 / Math.sqrt(squashY));

  // Grounded contact shadow tracks X and shrinks smoothly with lift height
  if (contactShadow) {
    const height = Math.max(0, pos.y + hopY - FLOOR_Y);
    const s = Math.max(0.42, 1 - height * 0.32);
    contactShadow.position.set(pos.x, FLOOR_Y + 0.01, pos.z);
    contactShadow.scale.set(s, s, 1);
    contactShadow.material.opacity = Math.max(0.2, 0.85 - height * 0.35);
  }

  // Keep first-visit coachmark anchored beside 빳대리
  if (showCoach.value && stageEl.value && camera) {
    const pt = worldToStage(pos.x, pos.y + 1.05, pos.z);
    coachPos.value = { x: pt.x, y: pt.y };
  }

  renderer.render(scene, camera);
  if (!sceneReady.value) sceneReady.value = true;
  rafId = requestAnimationFrame(animate);
}

function resizeRenderer() {
  if (!stageEl.value || !renderer || !camera) return;
  const w = stageEl.value.clientWidth || 400;
  const h = stageEl.value.clientHeight || 368;
  camera.aspect = w / h;
  camera.updateProjectionMatrix();
  renderer.setSize(w, h, false);
}

onMounted(() => {
  if (!stageEl.value) return;
  const w = stageEl.value.clientWidth || 400;
  const h = stageEl.value.clientHeight || 368;

  try {
    scene = new THREE.Scene();
    scene.background = new THREE.Color(0x23323d);

    camera = new THREE.PerspectiveCamera(38, w / h, 0.1, 30);
    camera.position.set(0, 0.56, 6.2);
    camera.lookAt(0, 0.16, 0);

    renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: "high-performance" });
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.setSize(w, h, false);
    renderer.shadowMap.enabled = true;
    renderer.shadowMap.type = THREE.PCFSoftShadowMap;
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 0.96;

    // Studio reflections for silver cap, glass dome & glossy dress shoes
    pmremGenerator = new THREE.PMREMGenerator(renderer);
    envRT = pmremGenerator.fromScene(new RoomEnvironment(), 0.04);
    scene.environment = envRT.texture;
    scene.environmentIntensity = 0.55;

    renderer.domElement.className = "pg3d-canvas";
    renderer.domElement.addEventListener("pointerdown", onPointerDown);
    renderer.domElement.addEventListener("pointermove", onPointerMove);
    renderer.domElement.addEventListener("pointerup", onPointerUp);
    renderer.domElement.addEventListener("pointercancel", onPointerUp);
    renderer.domElement.addEventListener("pointerleave", onPointerLeave);
    stageEl.value.appendChild(renderer.domElement);

    // Cozy Evening Office Lighting (balanced contrast so character POPs!)
    const hemi = new THREE.HemisphereLight(0xdbeafe, 0x3b2c20, 0.65);
    scene.add(hemi);

    // Warm overhead key spotlight focusing on 빳대리
    const keyLight = new THREE.DirectionalLight(0xfff1dc, 1.45);
    keyLight.position.set(2.2, 5.2, 4.6);
    keyLight.castShadow = true;
    keyLight.shadow.mapSize.set(1024, 1024);
    keyLight.shadow.camera.near = 1;
    keyLight.shadow.camera.far = 16;
    keyLight.shadow.camera.left = -4.5;
    keyLight.shadow.camera.right = 4.5;
    keyLight.shadow.camera.top = 4;
    keyLight.shadow.camera.bottom = -3;
    keyLight.shadow.bias = -0.001;
    scene.add(keyLight);

    // Warm sunset rim from the left window
    const sunsetRim = new THREE.DirectionalLight(0xffa96b, 0.72);
    sunsetRim.position.set(-2.8, 2.2, -0.6);
    scene.add(sunsetRim);

    buildOfficeStage();
    buildCharacter();
    updateBatteryVisuals();

    if (typeof ResizeObserver !== "undefined") {
      resizeObserver = new ResizeObserver(resizeRenderer);
      resizeObserver.observe(stageEl.value);
    }
    rafId = requestAnimationFrame(animate);
  } catch {
    webglFailed.value = true;
    sceneReady.value = true;
  }
});

watch(() => props.battery, updateBatteryVisuals);

watch(
  () => props.category,
  (cat) => {
    if (mode.value === "grabbed" || mode.value === "paper_storm" || mode.value === "charging") return;
    if (cat === "CAFE") showBubble("조용한 카페에서 커피 한 잔 하며 쉬어가실래요? ☕", 2800);
    else if (cat === "OUTDOOR") showBubble("선선한 바람 쐬며 가볍게 산책하는 코스 좋죠! 🌿", 2800);
    else showBubble("지친 하루엔 역시 든든한 한 끼가 최고죠! 🍽️", 2800);
  },
);

onBeforeUnmount(() => {
  cancelAnimationFrame(rafId);
  clearTimeout(bubbleTimer);
  clearTimeout(shakeTimer);
  clearTimeout(comboBounceTimer);
  clearInterval(typeTimer);
  resizeObserver?.disconnect();
  clearAllPapers();
  envRT?.dispose();
  pmremGenerator?.dispose();
  if (renderer?.domElement) {
    renderer.domElement.removeEventListener("pointerdown", onPointerDown);
    renderer.domElement.removeEventListener("pointermove", onPointerMove);
    renderer.domElement.removeEventListener("pointerup", onPointerUp);
    renderer.domElement.removeEventListener("pointercancel", onPointerUp);
    renderer.domElement.removeEventListener("pointerleave", onPointerLeave);
    renderer.dispose();
  }
});
</script>

<template>
  <div class="pg3d-wrap">
    <!-- 대형 3D 저녁 오피스 디오라마 & 아케이드 미니게임 무대 -->
    <div
      ref="stageEl"
      class="pg3d-stage"
      :class="{
        'is-grabbing': mode === 'grabbed',
        'is-hover-char': hoverTarget === 'char' && mode !== 'grabbed',
        'is-hover-click': hoverTarget === 'paper' || hoverTarget === 'outlet',
        'is-shaking': stageShake,
      }"
      aria-label="3D 빳대리 인터랙션 미니게임"
    >
      <!-- 로딩 스켈레톤 -->
      <div v-if="!sceneReady" class="pg3d-loading" aria-hidden="true">
        <div class="pg3d-loading-spinner"></div>
        <span>빳대리 출근 준비 중…</span>
      </div>

      <!-- WebGL 미지원 폴백 -->
      <div v-if="webglFailed" class="pg3d-fallback">
        <div class="pg3d-fallback-icon">🔋</div>
        <strong>3D 무대를 불러올 수 없어요</strong>
        <p>아래 버튼으로 배터리를 충전하거나 코스를 추천받아 보세요.</p>
      </div>

      <!-- 일반 모드 상단 스택: 말풍선 + 상태 도장 & 사운드 토글 (겹침 방지 레이아웃) -->
      <div v-if="mode !== 'paper_storm'" class="pg3d-top-stack">
        <div class="pg3d-bubble" role="status" aria-live="polite">
          <span class="pg3d-bubble-ghost" aria-hidden="true">{{ speechBubble }}</span>
          <span class="pg3d-bubble-live">{{ typedBubble }}</span>
        </div>

        <div class="pg3d-meta-row">
          <div class="pg3d-meta-left">
            <div v-if="leaveApproved" class="pg3d-stamp" :class="{ 'is-slam': stampAnimating }">
              칼퇴 승인
            </div>
          </div>

          <button
            type="button"
            class="pg3d-icon-btn"
            :aria-label="soundOn ? '효과음 끄기' : '효과음 켜기'"
            :title="soundOn ? '효과음 끄기' : '효과음 켜기'"
            @click.stop="toggleSound"
          >
            <Volume2 v-if="soundOn" :size="14" :stroke-width="2.2" />
            <VolumeX v-else :size="14" :stroke-width="2.2" />
          </button>
        </div>
      </div>

      <!-- 서류 폭탄 미니게임 상단 콤보 HUD -->
      <div v-else class="pg3d-arcade-hud" role="status" aria-live="polite">
        <span class="pg3d-arcade-mission">떨어지는 서류를 눌러 승인하세요!</span>
        <div
          v-if="comboCount > 0"
          class="pg3d-combo-badge"
          :class="[
            { 'is-pop': comboBounce },
            comboCount >= 6 ? 'is-fever' : comboCount >= 3 ? 'is-great' : 'is-good',
          ]"
        >
          <strong>{{ comboCount }}</strong>
          <span>COMBO</span>
        </div>
      </div>

      <!-- 클릭 위치에 터지는 아케이드 팝업 + 충격파 링 -->
      <div
        v-for="pop in hitPopups"
        :key="pop.id"
        class="pg3d-hit-popup"
        :class="'is-' + pop.tier"
        :style="{ left: pop.x + 'px', top: pop.y + 'px' }"
        aria-hidden="true"
      >
        <span class="pg3d-hit-ring"></span>
        <span class="pg3d-hit-num">{{ pop.num }}</span>
        <span class="pg3d-hit-label">{{ pop.label }}</span>
      </div>

      <!-- 첫 방문 코치마크 -->
      <div
        v-if="showCoach && sceneReady && !webglFailed && mode !== 'paper_storm' && coachPos.x > 0"
        class="pg3d-coach"
        :style="{ left: coachPos.x + 'px', top: Math.max(94, coachPos.y - 54) + 'px' }"
        aria-hidden="true"
      >
        <span class="pg3d-coach-dot"></span>
        <span>톡톡 누르거나 잡아서 던져보세요!</span>
      </div>

      <!-- 하단 조작 힌트 -->
      <span class="pg3d-hint" aria-hidden="true">
        {{
          mode === "paper_storm"
            ? "떨어지는 결재 서류를 빠르게 눌러 승인하세요!"
            : "빳대리를 톡톡 누르거나 콘센트 쪽으로 던져보세요"
        }}
      </span>
    </div>

    <!-- 게임 인터랙션 버튼 2개 -->
    <div class="pg3d-actions">
      <button
        type="button"
        class="pg3d-action-btn"
        :class="{ 'is-active': mode === 'paper_storm', 'is-done': leaveApproved && mode !== 'paper_storm' }"
        @click="triggerPaperStorm"
      >
        <FileCheck2 :size="16" :stroke-width="2" />
        <span>{{ mode === "paper_storm" ? `결재 폭탄 (${comboCount})` : "퇴근 결재" }}</span>
      </button>
      <button
        type="button"
        class="pg3d-action-btn"
        :class="{ 'is-charging-btn': chargingGoal || mode === 'charging' }"
        @click="triggerChargeWalk"
      >
        <PlugZap :size="16" :stroke-width="2" />
        <span>
          {{
            mode === "charging"
              ? `충전 중 ${chargeProgress}% ⚡`
              : chargingGoal
                ? "콘센트로 가는 중…"
                : "충전하기"
          }}
        </span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.pg3d-wrap {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.pg3d-stage {
  position: relative;
  width: 100%;
  height: 368px;
  border-radius: 18px;
  overflow: hidden;
  border: 1px solid #1d2b35;
  background: #23323d;
  user-select: none;
  touch-action: none;
  cursor: default;
  box-shadow: 0 10px 24px rgba(15, 23, 35, 0.16);
  transition: box-shadow 0.25s ease, border-color 0.25s ease;
}

.pg3d-stage.is-hover-char {
  cursor: grab;
}

.pg3d-stage.is-hover-click {
  cursor: pointer;
}

.pg3d-stage.is-grabbing {
  cursor: grabbing;
}

.pg3d-stage.is-shaking {
  animation: pg3dShake 0.15s ease-out;
}

@keyframes pg3dShake {
  0% {
    transform: translate3d(0, 0, 0);
  }
  25% {
    transform: translate3d(-4px, 2px, 0);
  }
  50% {
    transform: translate3d(4px, -2px, 0);
  }
  75% {
    transform: translate3d(-2px, 1px, 0);
  }
  100% {
    transform: translate3d(0, 0, 0);
  }
}

.pg3d-stage :deep(.pg3d-canvas) {
  display: block;
  width: 100%;
  height: 100%;
}

/* Loading & WebGL fallback */
.pg3d-loading,
.pg3d-fallback {
  position: absolute;
  inset: 0;
  z-index: 12;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  background: linear-gradient(160deg, #1d2b35 0%, #2a3b47 100%);
  color: #e2e8f0;
  font-size: 13px;
  font-weight: 600;
  text-align: center;
  padding: 20px;
}

.pg3d-loading-spinner {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: 3px solid rgba(255, 255, 255, 0.18);
  border-top-color: #34d399;
  animation: pg3dSpin 0.8s linear infinite;
}

@keyframes pg3dSpin {
  to {
    transform: rotate(360deg);
  }
}

.pg3d-fallback-icon {
  font-size: 36px;
}

.pg3d-fallback p {
  margin: 0;
  font-size: 12px;
  color: #94a3b8;
}

/* Top overlay stack (bubble + non-overlapping meta row) */
.pg3d-top-stack {
  position: absolute;
  top: 10px;
  left: 12px;
  right: 12px;
  z-index: 5;
  display: flex;
  flex-direction: column;
  gap: 6px;
  pointer-events: none;
}

.pg3d-bubble {
  position: relative;
  background: rgba(255, 255, 255, 0.94);
  backdrop-filter: blur(8px);
  border: 1px solid rgba(255, 255, 255, 0.65);
  border-radius: 13px;
  padding: 8px 12px;
  font-size: 12.5px;
  font-weight: 700;
  line-height: 1.42;
  color: var(--text-primary);
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.2);
  word-break: keep-all;
}

.pg3d-bubble-ghost {
  visibility: hidden;
  display: block;
}

.pg3d-bubble-live {
  position: absolute;
  inset: 8px 12px;
}

.pg3d-meta-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.pg3d-meta-left {
  display: flex;
  align-items: center;
  gap: 6px;
}

.pg3d-icon-btn {
  pointer-events: auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: 99px;
  border: 1px solid rgba(255, 255, 255, 0.2);
  background: rgba(15, 23, 35, 0.68);
  backdrop-filter: blur(6px);
  color: #f1f5f9;
  font-size: 12px;
  font-weight: 800;
  cursor: pointer;
  transition: background 0.15s ease, transform 0.12s ease;
}

.pg3d-icon-btn:hover {
  background: rgba(15, 23, 35, 0.88);
}

.pg3d-icon-btn:active {
  transform: scale(0.92);
}

/* Arcade Paper-Storm HUD */
.pg3d-arcade-hud {
  position: absolute;
  top: 10px;
  left: 12px;
  right: 12px;
  z-index: 6;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  pointer-events: none;
}

.pg3d-arcade-mission {
  padding: 6px 12px;
  border-radius: 999px;
  background: rgba(15, 23, 35, 0.72);
  backdrop-filter: blur(6px);
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
  border: 1px solid rgba(255, 255, 255, 0.16);
}

.pg3d-combo-badge {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  padding: 4px 12px;
  border-radius: 12px;
  color: #ffffff;
  font-weight: 900;
  box-shadow: 0 6px 16px rgba(0, 0, 0, 0.28);
  transform-origin: center;
}

.pg3d-combo-badge.is-good {
  background: linear-gradient(135deg, #10b981 0%, #059669 100%);
}

.pg3d-combo-badge.is-great {
  background: linear-gradient(135deg, #f59e0b 0%, #ea580c 100%);
}

.pg3d-combo-badge.is-fever {
  background: linear-gradient(135deg, #ef4444 0%, #ec4899 100%);
}

.pg3d-combo-badge strong {
  font-size: 24px;
  line-height: 1;
  letter-spacing: -0.04em;
}

.pg3d-combo-badge span {
  font-size: 10.5px;
  letter-spacing: 0.04em;
}

.pg3d-combo-badge.is-pop {
  animation: comboPop 0.26s cubic-bezier(0.22, 1, 0.36, 1);
}

@keyframes comboPop {
  0% {
    transform: scale(0.85);
  }
  45% {
    transform: scale(1.28) rotate(-4deg);
  }
  100% {
    transform: scale(1) rotate(0);
  }
}

/* Punchy Hit Popups at Click Coordinates */
.pg3d-hit-popup {
  position: absolute;
  z-index: 8;
  transform: translate(-50%, -50%);
  display: flex;
  flex-direction: column;
  align-items: center;
  pointer-events: none;
  animation: hitFloatUp 0.74s cubic-bezier(0.22, 1, 0.36, 1) forwards;
}

.pg3d-hit-ring {
  position: absolute;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  border: 3px solid currentColor;
  opacity: 0.85;
  animation: hitRingExpand 0.42s ease-out forwards;
}

.pg3d-hit-num {
  font-size: 28px;
  font-weight: 900;
  line-height: 0.95;
  letter-spacing: -0.04em;
  -webkit-text-stroke: 2px #0f172a;
  text-shadow: 0 4px 12px rgba(0, 0, 0, 0.45);
  white-space: nowrap;
}

.pg3d-hit-label {
  margin-top: 2px;
  padding: 1px 7px;
  border-radius: 99px;
  background: #0f172a;
  color: #ffffff;
  font-size: 10.5px;
  font-weight: 800;
  letter-spacing: 0.03em;
  white-space: nowrap;
}

.pg3d-hit-popup.is-good {
  color: #4ade80;
}

.pg3d-hit-popup.is-great {
  color: #fde047;
}

.pg3d-hit-popup.is-urgent {
  color: #fbbf24;
}

.pg3d-hit-popup.is-fever {
  color: #fb7185;
}

.pg3d-hit-popup.is-bomb {
  color: #ef4444;
}

.pg3d-hit-popup.is-miss {
  color: #94a3b8;
}

@keyframes hitFloatUp {
  0% {
    opacity: 0;
    transform: translate(-50%, -40%) scale(0.45) rotate(-8deg);
  }
  24% {
    opacity: 1;
    transform: translate(-50%, -62%) scale(1.2) rotate(3deg);
  }
  70% {
    opacity: 1;
    transform: translate(-50%, -88%) scale(1.02) rotate(0deg);
  }
  100% {
    opacity: 0;
    transform: translate(-50%, -118%) scale(0.92);
  }
}

@keyframes hitRingExpand {
  0% {
    transform: scale(0.4);
    opacity: 0.9;
  }
  100% {
    transform: scale(2.4);
    opacity: 0;
  }
}

/* First-visit coachmark */
.pg3d-coach {
  position: absolute;
  z-index: 6;
  transform: translate(-50%, -50%);
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  border-radius: 99px;
  background: rgba(15, 23, 35, 0.86);
  border: 1px solid rgba(52, 211, 153, 0.55);
  color: #ecfdf5;
  font-size: 11px;
  font-weight: 700;
  white-space: nowrap;
  pointer-events: none;
  box-shadow: 0 6px 16px rgba(0, 0, 0, 0.3);
  animation: pg3dFloat 1.6s ease-in-out infinite;
}

.pg3d-coach-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #34d399;
  box-shadow: 0 0 8px #34d399;
}

@keyframes pg3dFloat {
  0%,
  100% {
    transform: translate(-50%, -50%);
  }
  50% {
    transform: translate(-50%, -62%);
  }
}

.pg3d-stamp {
  display: inline-flex;
  align-items: center;
  padding: 3px 9px;
  border: 2px solid #34d399;
  border-radius: 8px;
  background: rgba(15, 107, 70, 0.92);
  color: #ecfdf5;
  font-size: 11px;
  font-weight: 800;
  transform: rotate(-4deg);
  pointer-events: none;
  box-shadow: 0 4px 10px rgba(0, 0, 0, 0.25);
}

.pg3d-stamp.is-slam {
  animation: pg3dSlam 0.48s cubic-bezier(0.22, 1, 0.36, 1);
}

@keyframes pg3dSlam {
  0% {
    opacity: 0;
    transform: scale(2.2) rotate(-18deg);
  }
  70% {
    opacity: 1;
    transform: scale(0.9) rotate(-2deg);
  }
  100% {
    transform: scale(1) rotate(-4deg);
  }
}

.pg3d-hint {
  position: absolute;
  left: 12px;
  bottom: 8px;
  z-index: 4;
  font-size: 10.5px;
  font-weight: 600;
  color: rgba(241, 245, 249, 0.78);
  text-shadow: 0 1px 3px rgba(0, 0, 0, 0.45);
  pointer-events: none;
}

.pg3d-actions {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.pg3d-action-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  height: 42px;
  border-radius: 12px;
  border: 1px solid var(--border-strong);
  background: #ffffff;
  color: var(--text-primary);
  font-size: 13.5px;
  font-weight: 700;
  cursor: pointer;
  transition: background 0.15s ease, border-color 0.15s ease, transform 0.1s ease;
}

.pg3d-action-btn:hover {
  background: var(--surface-hover);
  border-color: #c5cdc6;
}

.pg3d-action-btn:active {
  transform: scale(0.97);
}

.pg3d-action-btn.is-active {
  background: #fff7ed;
  border-color: #fb923c;
  color: #c2410c;
}

.pg3d-action-btn.is-done {
  background: var(--accent-soft);
  border-color: rgba(15, 107, 70, 0.28);
  color: var(--primary);
}

.pg3d-action-btn.is-charging-btn {
  background: #ecfdf5;
  border-color: #10b981;
  color: #059669;
}

@media (prefers-reduced-motion: reduce) {
  .pg3d-coach,
  .pg3d-timer-pill.is-urgent,
  .pg3d-stage.is-shaking {
    animation: none;
  }
}
</style>
