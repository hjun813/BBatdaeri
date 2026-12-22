<script setup>
import { ref, onMounted, onBeforeUnmount, watch } from "vue";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
import { clock, formatDuration, shortStation } from "./store";
import { Crosshair, Plus, Minus } from "lucide-vue-next";

const props = defineProps({
  places: { type: Array, default: () => [] },
  hoveredPlaceId: { type: String, default: null },
  selectedPlaceId: { type: String, default: null },
  commute: { type: Object, default: null },
  transport: { type: String, default: "TRANSIT" },
  activePlan: { type: Object, default: null },
  activePlanIndex: { type: Number, default: 0 },
});

const emit = defineEmits(["select-place", "hover-place"]);

const kakaoKey = (import.meta.env.VITE_KAKAO_MAP_KEY || "").trim();
const mapEl = ref(null);
const tileFailed = ref(false);
const usingKakao = ref(false);

let leafletMap, placeLayer, routeLayer, tileLayer, resizeObserver, resizeTimer;
let kakaoMap;
let kakaoPlaceOverlays = [];
let kakaoRouteObjects = [];
let routeRequestSeq = 0;
const markerMap = new Map();
const routeCache = new Map();
const ROUTE_STORAGE_KEY = "bbattery_route_cache_v1";
const ROUTE_TTL_MS = 24 * 60 * 60 * 1000;
const ROUTE_STORAGE_MAX = 40;

function readStoredRoute(key) {
  try {
    const raw = localStorage.getItem(ROUTE_STORAGE_KEY);
    if (!raw) return null;
    const store = JSON.parse(raw);
    const entry = store?.[key];
    if (!entry || Date.now() > entry.expiresAt) return null;
    return entry.data;
  } catch {
    return null;
  }
}

function writeStoredRoute(key, data) {
  try {
    const raw = localStorage.getItem(ROUTE_STORAGE_KEY);
    const store = raw ? JSON.parse(raw) : {};
    const now = Date.now();
    // Prune expired entries
    for (const k of Object.keys(store)) {
      if (!store[k] || now > store[k].expiresAt) delete store[k];
    }
    const keys = Object.keys(store);
    if (keys.length >= ROUTE_STORAGE_MAX) {
      keys
        .sort((a, b) => (store[a].savedAt || 0) - (store[b].savedAt || 0))
        .slice(0, keys.length - ROUTE_STORAGE_MAX + 1)
        .forEach((oldKey) => delete store[oldKey]);
    }
    store[key] = { data, savedAt: now, expiresAt: now + ROUTE_TTL_MS };
    localStorage.setItem(ROUTE_STORAGE_KEY, JSON.stringify(store));
  } catch {
    // Ignore storage quota / private mode errors
  }
}

function loadKakaoSdk(key) {
  if (window.kakao?.maps?.Map) return Promise.resolve(window.kakao);
  return new Promise((resolve, reject) => {
    const existing = document.querySelector('script[data-kakao-maps="1"]');
    if (existing) {
      existing.addEventListener("load", () => window.kakao.maps.load(() => resolve(window.kakao)));
      existing.addEventListener("error", reject);
      return;
    }
    const script = document.createElement("script");
    script.dataset.kakaoMaps = "1";
    script.src = `https://dapi.kakao.com/v2/maps/sdk.js?appkey=${encodeURIComponent(key)}&autoload=false`;
    script.async = true;
    script.onload = () => {
      if (window.kakao?.maps?.load) {
        window.kakao.maps.load(() => resolve(window.kakao));
      } else {
        reject(new Error("Kakao Maps SDK load failed"));
      }
    };
    script.onerror = reject;
    document.head.appendChild(script);
  });
}

function routeMeta(transport) {
  if (transport === "WALK") {
    return { color: "#10B981", style: "shortdot", label: "도보 경로" };
  }
  if (transport === "CAR") {
    return { color: "#0F6B46", style: "solid", label: "자차 경로" };
  }
  return { color: "#2563EB", style: "dash", label: "대중교통 동선" };
}

function buildTransitCurve(waypoints) {
  if (waypoints.length < 2) return waypoints;
  const curved = [];
  for (let i = 0; i < waypoints.length - 1; i++) {
    const [lat1, lng1] = waypoints[i];
    const [lat2, lng2] = waypoints[i + 1];
    const dLat = lat2 - lat1;
    const dLng = lng2 - lng1;
    // Slight perpendicular offset for a clean metro/transit arc feel
    const ctrlLat = (lat1 + lat2) / 2 - dLng * 0.14;
    const ctrlLng = (lng1 + lng2) / 2 + dLat * 0.14;
    const steps = 28;
    for (let s = 0; s <= steps; s++) {
      if (i > 0 && s === 0) continue;
      const t = s / steps;
      const inv = 1 - t;
      curved.push([
        inv * inv * lat1 + 2 * inv * t * ctrlLat + t * t * lat2,
        inv * inv * lng1 + 2 * inv * t * ctrlLng + t * t * lng2,
      ]);
    }
  }
  return curved;
}

async function fetchRouteData(waypoints, transport) {
  if (waypoints.length < 2) {
    return { totalSeconds: 0, segments: [] };
  }
  const mode = transport || "TRANSIT";
  const key =
    "route:" +
    mode +
    ":" +
    waypoints.map(([lat, lng]) => `${lng.toFixed(4)},${lat.toFixed(4)}`).join(";");
  if (routeCache.has(key)) return routeCache.get(key);

  const stored = readStoredRoute(key);
  if (stored?.segments?.length) {
    routeCache.set(key, stored);
    return stored;
  }

  // 1. Primary: Backend TMAP / ODsay API (real Korean transit / pedestrian / car routes)
  try {
    const res = await fetch("/api/v1/routes/path", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        transport: mode,
        waypoints: waypoints.map(([latitude, longitude]) => ({ latitude, longitude })),
      }),
    });
    if (res.ok) {
      const data = await res.json();
      if (Array.isArray(data?.segments) && data.segments.length) {
        routeCache.set(key, data);
        writeStoredRoute(key, data);
        return data;
      }
    }
  } catch {
    // Fall back to public routing below
  }

  // 2. Fallback: Public OSRM / Transit curve (never persisted to localStorage)
  const rMeta = routeMeta(mode);
  const coords = await fetchRoadPath(waypoints, mode);
  return {
    totalSeconds: 0,
    segments: [{ mode, label: rMeta.label, color: rMeta.color, coords }],
  };
}

function flattenSegments(segments) {
  const all = [];
  for (const seg of segments) {
    if (Array.isArray(seg.coords)) all.push(...seg.coords);
  }
  return all;
}

async function fetchRoadPath(waypoints, transport) {
  if (waypoints.length < 2) return waypoints;
  if (transport === "TRANSIT") {
    return buildTransitCurve(waypoints);
  }
  const mode = transport === "WALK" ? "foot" : "driving";
  const key =
    mode +
    ":" +
    waypoints.map(([lat, lng]) => `${lng.toFixed(5)},${lat.toFixed(5)}`).join(";");
  if (routeCache.has(key)) return routeCache.get(key);

  const coordStr = waypoints
    .map(([lat, lng]) => `${lng.toFixed(6)},${lat.toFixed(6)}`)
    .join(";");
  const endpoint =
    mode === "foot"
      ? `https://routing.openstreetmap.de/routed-foot/route/v1/foot/${coordStr}?overview=full&geometries=geojson`
      : `https://router.project-osrm.org/route/v1/driving/${coordStr}?overview=full&geometries=geojson`;
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 5000);
  try {
    const res = await fetch(endpoint, { signal: controller.signal });
    if (!res.ok) return waypoints;
    const data = await res.json();
    const coords = data?.routes?.[0]?.geometry?.coordinates;
    if (Array.isArray(coords) && coords.length >= 2) {
      const latLngs = coords.map(([lng, lat]) => [lat, lng]);
      routeCache.set(key, latLngs);
      return latLngs;
    }
  } catch {
    // Graceful fallback to direct coordinates
  } finally {
    clearTimeout(timeout);
  }
  return waypoints;
}

function shortLine(lineName) {
  if (!lineName) return "";
  return lineName.replace(/^수도권\s*/, "").replace(/^서울\s*/, "");
}

function stationTitle(station) {
  if (!station?.name) return "";
  const base = shortStation(station.name);
  return base.endsWith("역") ? base : base + "역";
}

function stepThumb(step) {
  const matched = props.places.find((p) => p.placeId === step.placeId);
  if (matched?.imageUrl) return matched.imageUrl;
  const cat = step.category || "";
  if (cat === "CAFE") return "/images/cafe.webp";
  if (cat === "FOOD" || cat === "RESTAURANT") return "/images/food.webp";
  if (cat === "OUTDOOR") return "/images/outdoor.webp";
  if (step.name?.includes("서점") || step.name?.includes("북"))
    return "/images/bookshop.webp";
  return "/images/culture.webp";
}

function stepCategoryText(step) {
  const map = {
    RESTAURANT: "저녁 식사",
    FOOD: "식사·카페",
    CAFE: "카페",
    CULTURE: "문화·전시",
    OUTDOOR: "산책 코스",
    MOVIE: "영화",
    PERFORMANCE: "공연",
  };
  return map[step.category] || "충전 스팟";
}

function escapeHtml(str) {
  return String(str ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function anchorCardHtml(role, station) {
  const name = escapeHtml(stationTitle(station));
  const line = escapeHtml(shortLine(station?.lineName));
  return `<div class="mt-anchor-card ${role === "출발" ? "is-start" : "is-end"}">
    <span class="mt-anchor-dot"></span>
    <div class="mt-anchor-text">
      <strong>${role}: ${name}</strong>
      ${line ? `<small>(${line})</small>` : ""}
    </div>
  </div>`;
}

function stepRichCardHtml(step) {
  const timeText = step.arriveAt ? clock(step.arriveAt) : "";
  const catText = escapeHtml(stepCategoryText(step));
  const nameText = escapeHtml(step.name);
  const detour =
    props.activePlan?.extraTravelMinutes != null
      ? ` (+${props.activePlan.extraTravelMinutes}분 우회)`
      : "";
  return `<div class="mt-step-rich-card">
    <span class="mt-step-rich-tab">Step ${step.stepNo}</span>
    <div class="mt-step-rich-body">
      <img src="${stepThumb(step)}" alt="" referrerpolicy="no-referrer" class="mt-step-rich-thumb" />
      <div class="mt-step-rich-info">
        <strong>${nameText}</strong>
        <small>${catText}${timeText ? " · " + timeText : ""}${escapeHtml(detour)}</small>
      </div>
    </div>
  </div>`;
}

function pinEmoji(place) {
  const cat = place.foodType || place.category;
  if (cat === "CAFE") return "☕";
  if (cat === "FOOD" || cat === "RESTAURANT") return "🍽️";
  if (cat === "OUTDOOR") return "🌿";
  if (cat === "MOVIE") return "🎬";
  if (cat === "PERFORMANCE") return "🎭";
  return "🎨";
}

function pinClass(place, isActive) {
  const cat = (place.foodType || place.category || "CULTURE").toLowerCase();
  return `mt-pin is-${cat}${isActive ? " is-active" : ""}`;
}

function createPinIcon(place, isActive) {
  return L.divIcon({
    className: "mt-pin-wrapper",
    html: `<div class="${pinClass(place, isActive)}"><span>${pinEmoji(place)}</span></div>`,
    iconSize: isActive ? [40, 40] : [34, 34],
    iconAnchor: isActive ? [20, 20] : [17, 17],
  });
}

/* ==================== KAKAO MAP RENDERERS ==================== */
function clearKakaoPlaces() {
  kakaoPlaceOverlays.forEach((ov) => ov.setMap(null));
  kakaoPlaceOverlays = [];
}

function clearKakaoRoutes() {
  kakaoRouteObjects.forEach((obj) => obj.setMap(null));
  kakaoRouteObjects = [];
}

function fitKakaoBounds(coords) {
  if (!kakaoMap || !coords.length || !window.kakao?.maps) return;
  const bounds = new window.kakao.maps.LatLngBounds();
  coords.forEach(([lat, lng]) => bounds.extend(new window.kakao.maps.LatLng(lat, lng)));
  kakaoMap.setBounds(bounds, 48, 48, 48, window.innerWidth >= 1024 ? 460 : 36);
}

function drawKakaoPlaces() {
  if (!kakaoMap || !window.kakao?.maps) return;
  clearKakaoPlaces();
  const bounds = [];
  for (const place of props.places) {
    const lat = Number(place.latitude);
    const lng = Number(place.longitude);
    if (!Number.isFinite(lat) || !Number.isFinite(lng)) continue;
    const isActive =
      place.placeId === props.hoveredPlaceId ||
      place.placeId === props.selectedPlaceId;
    const el = document.createElement("div");
    el.className = pinClass(place, isActive);
    el.title = place.name;
    el.innerHTML = `<span>${pinEmoji(place)}</span>`;
    el.addEventListener("click", () => emit("select-place", place));
    el.addEventListener("mouseenter", () => emit("hover-place", place.placeId));
    el.addEventListener("mouseleave", () => emit("hover-place", null));
    const overlay = new window.kakao.maps.CustomOverlay({
      position: new window.kakao.maps.LatLng(lat, lng),
      content: el,
      yAnchor: 0.5,
      zIndex: isActive ? 50 : 10,
    });
    overlay.setMap(kakaoMap);
    kakaoPlaceOverlays.push(overlay);
    bounds.push([lat, lng]);
  }
  if (!props.activePlan && bounds.length && !props.selectedPlaceId) {
    fitKakaoBounds(bounds);
  }
}

async function drawKakaoRoutes() {
  if (!kakaoMap || !window.kakao?.maps) return;
  const seq = ++routeRequestSeq;
  clearKakaoRoutes();
  const K = window.kakao.maps;

  const addOverlay = (lat, lng, html, zIndex = 30) => {
    const ov = new K.CustomOverlay({
      position: new K.LatLng(lat, lng),
      content: html,
      yAnchor: 0.5,
      zIndex,
    });
    ov.setMap(kakaoMap);
    kakaoRouteObjects.push(ov);
  };

  const drawKakaoSegments = (segments) => {
    for (const seg of segments) {
      if (!seg.coords || seg.coords.length < 2) continue;
      const path = seg.coords.map(([lat, lng]) => new K.LatLng(lat, lng));
      const isWalk = seg.mode === "WALK";
      const halo = new K.Polyline({
        path,
        strokeWeight: isWalk ? 8 : 10,
        strokeColor: "#FFFFFF",
        strokeOpacity: 0.95,
      });
      const line = new K.Polyline({
        path,
        strokeWeight: isWalk ? 4.5 : 6,
        strokeColor: seg.color || "#0F6B46",
        strokeStyle: isWalk ? "shortdot" : "solid",
        strokeOpacity: 0.95,
      });
      halo.setMap(kakaoMap);
      line.setMap(kakaoMap);
      kakaoRouteObjects.push(halo, line);
    }
  };

  if (props.activePlan?.steps?.length) {
    const waypoints = [];
    if (props.commute?.workStation) {
      waypoints.push([props.commute.workStation.latitude, props.commute.workStation.longitude]);
    }
    props.activePlan.steps.forEach((step) => waypoints.push([step.latitude, step.longitude]));
    if (props.commute?.homeStation) {
      waypoints.push([props.commute.homeStation.latitude, props.commute.homeStation.longitude]);
    }
    const activeMode = props.transport || props.commute?.transport || "TRANSIT";
    const routeData = await fetchRouteData(waypoints, activeMode);
    if (seq !== routeRequestSeq || !kakaoMap) return;

    drawKakaoSegments(routeData.segments);
    const roadCoords = flattenSegments(routeData.segments);

    if (props.commute?.workStation) {
      const w = props.commute.workStation;
      addOverlay(w.latitude, w.longitude, anchorCardHtml("출발", w), 40);
    }
    props.activePlan.steps.forEach((step) => {
      addOverlay(step.latitude, step.longitude, stepRichCardHtml(step), 60);
    });
    if (props.commute?.homeStation) {
      const h = props.commute.homeStation;
      addOverlay(h.latitude, h.longitude, anchorCardHtml("도착", h), 40);
    }
    if (roadCoords.length >= 2) {
      const mid = roadCoords[Math.floor(roadCoords.length / 2)];
      addOverlay(
        mid[0],
        mid[1],
        `<div class="mt-callout-pill is-primary"><small>추천 코스 ${props.activePlanIndex + 1} 선택 시</small><strong>${escapeHtml(formatDuration(props.activePlan.totalMinutes))}</strong></div>`,
        55,
      );
      fitKakaoBounds(roadCoords);
    }
    return;
  }

  if (props.commute?.workStation && props.commute?.homeStation) {
    const w = props.commute.workStation;
    const h = props.commute.homeStation;
    const waypoints = [
      [w.latitude, w.longitude],
      [h.latitude, h.longitude],
    ];
    const activeMode = props.transport || props.commute?.transport || "TRANSIT";
    const rMeta = routeMeta(activeMode);
    const routeData = await fetchRouteData(waypoints, activeMode);
    if (seq !== routeRequestSeq || !kakaoMap) return;

    drawKakaoSegments(routeData.segments);
    const roadCoords = flattenSegments(routeData.segments);
    addOverlay(w.latitude, w.longitude, anchorCardHtml("출발", w), 40);
    addOverlay(h.latitude, h.longitude, anchorCardHtml("도착", h), 40);
    if (roadCoords.length >= 2) {
      const mid = roadCoords[Math.floor(roadCoords.length / 2)];
      const mins = routeData.totalSeconds > 0 ? Math.max(1, Math.round(routeData.totalSeconds / 60)) : 0;
      const topText = mins ? `${rMeta.label} · 약 ${formatDuration(mins)}` : rMeta.label;
      const bottomText = props.places.length > 0 ? `동선 주변 ${props.places.length}곳` : "평소 퇴근 동선";
      addOverlay(
        mid[0],
        mid[1],
        `<div class="mt-callout-pill is-light"><small>${escapeHtml(topText)}</small><strong>${escapeHtml(bottomText)}</strong></div>`,
        35,
      );
    }
    fitKakaoBounds(roadCoords);
  }
}

/* ==================== LEAFLET MAP RENDERERS ==================== */
function drawLeafletPlaces() {
  if (!placeLayer) return;
  placeLayer.clearLayers();
  markerMap.clear();
  const bounds = [];

  for (const place of props.places) {
    const lat = Number(place.latitude);
    const lng = Number(place.longitude);
    if (!Number.isFinite(lat) || !Number.isFinite(lng)) continue;
    const isActive =
      place.placeId === props.hoveredPlaceId ||
      place.placeId === props.selectedPlaceId;
    const marker = L.marker([lat, lng], {
      icon: createPinIcon(place, isActive),
      zIndexOffset: isActive ? 900 : 100,
    });
    marker.bindTooltip(place.name, {
      direction: "top",
      offset: [0, -18],
      className: "mt-tooltip",
    });
    marker.on("click", () => emit("select-place", place));
    marker.on("mouseover", () => emit("hover-place", place.placeId));
    marker.on("mouseout", () => emit("hover-place", null));
    marker.addTo(placeLayer);
    markerMap.set(place.placeId, { marker, place });
    bounds.push([lat, lng]);
  }

  if (!props.activePlan && bounds.length && !props.selectedPlaceId) {
    fitSmartBounds(bounds);
  }
}

async function drawLeafletRoutes() {
  if (!routeLayer) return;
  const seq = ++routeRequestSeq;
  routeLayer.clearLayers();

  if (props.activePlan?.steps?.length) {
    const waypoints = [];
    if (props.commute?.workStation) {
      waypoints.push([props.commute.workStation.latitude, props.commute.workStation.longitude]);
    }
    props.activePlan.steps.forEach((step) => waypoints.push([step.latitude, step.longitude]));
    if (props.commute?.homeStation) {
      waypoints.push([props.commute.homeStation.latitude, props.commute.homeStation.longitude]);
    }

    const roadCoords = await fetchRoadPath(waypoints, props.commute?.transport);
    if (seq !== routeRequestSeq || !routeLayer) return;

    if (roadCoords.length >= 2) {
      L.polyline(roadCoords, { color: "#FFFFFF", weight: 10, opacity: 0.96, lineCap: "round", lineJoin: "round" }).addTo(routeLayer);
      L.polyline(roadCoords, { color: "#0F6B46", weight: 5.5, opacity: 0.96, lineCap: "round", lineJoin: "round" }).addTo(routeLayer);
      L.polyline(roadCoords, { color: "#6EE7B7", weight: 2.5, opacity: 0.9, dashArray: "6 12", className: "mt-route-flow" }).addTo(routeLayer);
    }

    if (props.commute?.workStation) {
      const w = props.commute.workStation;
      L.marker([w.latitude, w.longitude], {
        icon: L.divIcon({ className: "mt-pin-wrapper", html: anchorCardHtml("출발", w), iconSize: [148, 44], iconAnchor: [24, 22] }),
        zIndexOffset: 750,
      }).addTo(routeLayer);
    }

    props.activePlan.steps.forEach((step) => {
      L.marker([step.latitude, step.longitude], {
        icon: L.divIcon({ className: "mt-pin-wrapper", html: stepRichCardHtml(step), iconSize: [190, 68], iconAnchor: [28, 42] }),
        zIndexOffset: 1000,
      }).addTo(routeLayer);
    });

    if (props.commute?.homeStation) {
      const h = props.commute.homeStation;
      L.marker([h.latitude, h.longitude], {
        icon: L.divIcon({ className: "mt-pin-wrapper", html: anchorCardHtml("도착", h), iconSize: [148, 44], iconAnchor: [24, 22] }),
        zIndexOffset: 750,
      }).addTo(routeLayer);
    }

    if (roadCoords.length >= 2) {
      const mid = roadCoords[Math.floor(roadCoords.length / 2)];
      L.marker(mid, {
        interactive: false,
        icon: L.divIcon({
          className: "mt-pin-wrapper",
          html: `<div class="mt-callout-pill is-primary"><small>추천 코스 ${props.activePlanIndex + 1} 선택 시</small><strong>${escapeHtml(formatDuration(props.activePlan.totalMinutes))}</strong></div>`,
          iconSize: [132, 44],
          iconAnchor: [66, 22],
        }),
        zIndexOffset: 900,
      }).addTo(routeLayer);
      fitSmartBounds(roadCoords);
    }
    return;
  }

  if (props.commute?.workStation && props.commute?.homeStation) {
    const w = props.commute.workStation;
    const h = props.commute.homeStation;
    const waypoints = [[w.latitude, w.longitude], [h.latitude, h.longitude]];
    const roadCoords = await fetchRoadPath(waypoints, props.commute.transport);
    if (seq !== routeRequestSeq || !routeLayer) return;

    L.polyline(roadCoords, { color: "#FFFFFF", weight: 9, opacity: 0.92, lineCap: "round", lineJoin: "round" }).addTo(routeLayer);
    L.polyline(roadCoords, { color: "#0F6B46", weight: 4.5, opacity: 0.85, lineCap: "round", lineJoin: "round" }).addTo(routeLayer);

    L.marker(waypoints[0], {
      icon: L.divIcon({ className: "mt-pin-wrapper", html: anchorCardHtml("출발", w), iconSize: [148, 44], iconAnchor: [24, 22] }),
      zIndexOffset: 700,
    }).addTo(routeLayer);
    L.marker(waypoints[1], {
      icon: L.divIcon({ className: "mt-pin-wrapper", html: anchorCardHtml("도착", h), iconSize: [148, 44], iconAnchor: [24, 22] }),
      zIndexOffset: 700,
    }).addTo(routeLayer);

    if (props.places.length && roadCoords.length >= 2) {
      const mid = roadCoords[Math.floor(roadCoords.length / 2)];
      L.marker(mid, {
        interactive: false,
        icon: L.divIcon({
          className: "mt-pin-wrapper",
          html: `<div class="mt-callout-pill is-light"><small>동선 주변</small><strong>충전 장소 ${props.places.length}곳</strong></div>`,
          iconSize: [122, 42],
          iconAnchor: [61, 21],
        }),
        zIndexOffset: 680,
      }).addTo(routeLayer);
    }
    fitSmartBounds(roadCoords);
  }
}

function fitSmartBounds(coords) {
  if (!leafletMap || !coords.length) return;
  const isDesktop = window.innerWidth >= 1024;
  leafletMap.fitBounds(coords, {
    maxZoom: 15,
    paddingTopLeft: isDesktop ? [460, 48] : [36, 36],
    paddingBottomRight: [48, 48],
  });
}

function drawPlaces() {
  if (usingKakao.value) drawKakaoPlaces();
  else drawLeafletPlaces();
}

function drawRoutes() {
  if (usingKakao.value) drawKakaoRoutes();
  else drawLeafletRoutes();
}

function updateActiveStates() {
  if (usingKakao.value) {
    drawKakaoPlaces();
    return;
  }
  for (const [id, entry] of markerMap.entries()) {
    const isActive =
      id === props.hoveredPlaceId || id === props.selectedPlaceId;
    entry.marker.setIcon(createPinIcon(entry.place, isActive));
    entry.marker.setZIndexOffset(isActive ? 950 : 100);
  }
}

function recenter() {
  const coords = props.places
    .map((p) => [Number(p.latitude), Number(p.longitude)])
    .filter(([lat, lng]) => Number.isFinite(lat) && Number.isFinite(lng));
  if (usingKakao.value && kakaoMap) {
    if (coords.length) fitKakaoBounds(coords);
    else kakaoMap.setCenter(new window.kakao.maps.LatLng(37.5326, 127.0246));
    return;
  }
  if (!leafletMap) return;
  if (coords.length) fitSmartBounds(coords);
  else leafletMap.setView([37.5326, 127.0246], 12);
}

function zoomIn() {
  if (usingKakao.value && kakaoMap) kakaoMap.setLevel(Math.max(1, kakaoMap.getLevel() - 1));
  else leafletMap?.zoomIn();
}

function zoomOut() {
  if (usingKakao.value && kakaoMap) kakaoMap.setLevel(Math.min(13, kakaoMap.getLevel() + 1));
  else leafletMap?.zoomOut();
}

function initLeaflet() {
  leafletMap = L.map(mapEl.value, {
    center: [37.5326, 127.0246],
    zoom: 12,
    zoomControl: false,
    attributionControl: true,
  });

  tileLayer = L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
    maxZoom: 19,
    attribution:
      '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
  })
    .on("tileerror", () => {
      tileFailed.value = true;
    })
    .addTo(leafletMap);

  routeLayer = L.layerGroup().addTo(leafletMap);
  placeLayer = L.layerGroup().addTo(leafletMap);
  drawRoutes();
  drawPlaces();

  if (typeof ResizeObserver !== "undefined" && mapEl.value) {
    resizeObserver = new ResizeObserver(() => {
      leafletMap?.invalidateSize();
    });
    resizeObserver.observe(mapEl.value);
  }
  resizeTimer = setTimeout(() => leafletMap?.invalidateSize(), 280);
}

onMounted(async () => {
  if (kakaoKey) {
    try {
      const K = await loadKakaoSdk(kakaoKey);
      usingKakao.value = true;
      kakaoMap = new K.maps.Map(mapEl.value, {
        center: new K.maps.LatLng(37.5326, 127.0246),
        level: 6,
      });
      drawRoutes();
      drawPlaces();
      if (typeof ResizeObserver !== "undefined" && mapEl.value) {
        resizeObserver = new ResizeObserver(() => {
          kakaoMap?.relayout();
        });
        resizeObserver.observe(mapEl.value);
      }
      return;
    } catch {
      usingKakao.value = false;
    }
  }
  initLeaflet();
});

watch(() => props.places, drawPlaces, { deep: true });
watch(() => [props.hoveredPlaceId, props.selectedPlaceId], updateActiveStates);
watch(
  () => props.selectedPlaceId,
  (id) => {
    if (!id) return;
    const place = props.places.find((p) => p.placeId === id);
    if (!place) return;
    const lat = Number(place.latitude);
    const lng = Number(place.longitude);
    if (!Number.isFinite(lat) || !Number.isFinite(lng)) return;
    const isDesktop = window.innerWidth >= 1024;
    const offsetLng = isDesktop ? lng - 0.018 : lng;
    if (usingKakao.value && kakaoMap && window.kakao?.maps) {
      kakaoMap.panTo(new window.kakao.maps.LatLng(lat, offsetLng));
    } else if (leafletMap) {
      leafletMap.flyTo([lat, offsetLng], Math.max(leafletMap.getZoom(), 14), {
        duration: 0.45,
      });
    }
  },
);
watch(() => [props.commute, props.transport, props.activePlan, props.activePlanIndex, props.places.length], drawRoutes, {
  deep: true,
});

onBeforeUnmount(() => {
  clearTimeout(resizeTimer);
  resizeObserver?.disconnect();
  clearKakaoPlaces();
  clearKakaoRoutes();
  leafletMap?.remove();
});
</script>

<template>
  <div class="explore-map-root" :class="{ 'is-osm-soft': !usingKakao }">
    <div ref="mapEl" class="explore-map-canvas" aria-label="서울 충전 장소 지도"></div>
    <p v-if="tileFailed && !usingKakao" class="mt-map-notice">
      배경 지도 타일을 불러오지 못했어요. 네트워크 연결을 확인해 주세요.
    </p>
    <div class="mt-map-controls" aria-label="지도 조작">
      <button type="button" class="mt-map-btn" aria-label="내 지역 중심으로 보기" @click="recenter">
        <Crosshair :size="16" :stroke-width="1.9" />
      </button>
      <div class="mt-map-zoom">
        <button type="button" class="mt-map-btn" aria-label="확대" @click="zoomIn">
          <Plus :size="16" :stroke-width="2" />
        </button>
        <button type="button" class="mt-map-btn" aria-label="축소" @click="zoomOut">
          <Minus :size="16" :stroke-width="2" />
        </button>
      </div>
    </div>
  </div>
</template>
