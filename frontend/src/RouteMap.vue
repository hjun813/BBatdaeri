<script setup>
import { ref, onMounted, onBeforeUnmount, watch } from "vue";
import L from "leaflet";
import "leaflet/dist/leaflet.css";

const props = defineProps({
  steps: { type: Array, required: true },
  commute: Boolean,
  transport: { type: String, default: "WALK" },
});

const kakaoKey = (import.meta.env.VITE_KAKAO_MAP_KEY || "").trim();
const element = ref(null);
const tileFailed = ref(false);
const usingKakao = ref(false);

let leafletMap, leafletOverlay;
let kakaoMap, resizeObserver;
let kakaoObjects = [];
let drawSeq = 0;

function loadKakaoSdk(key) {
  if (window.kakao?.maps?.Map) return Promise.resolve(window.kakao);
  return new Promise((resolve, reject) => {
    const existing = document.querySelector('script[data-kakao-maps="1"]');
    if (existing) {
      if (window.kakao?.maps?.load) {
        window.kakao.maps.load(() => resolve(window.kakao));
      } else {
        existing.addEventListener("load", () =>
          window.kakao.maps.load(() => resolve(window.kakao)),
        );
        existing.addEventListener("error", reject);
      }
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

async function fetchRealSegments(waypoints) {
  if (waypoints.length < 2) return [];
  try {
    const res = await fetch("/api/v1/routes/path", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        transport: props.transport || "WALK",
        waypoints: waypoints.map(([latitude, longitude]) => ({
          latitude,
          longitude,
        })),
      }),
    });
    if (res.ok) {
      const data = await res.json();
      if (Array.isArray(data?.segments) && data.segments.length) {
        return data.segments;
      }
    }
  } catch {
    // Fallback to direct line below
  }
  return [{ mode: "WALK", color: "#0F6B46", coords: waypoints }];
}

function escapeHtml(str) {
  return String(str ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function clearKakao() {
  kakaoObjects.forEach((o) => o.setMap(null));
  kakaoObjects = [];
}

async function drawKakao() {
  if (!kakaoMap || !window.kakao?.maps) return;
  const seq = ++drawSeq;
  clearKakao();
  if (!props.steps?.length) return;

  const K = window.kakao.maps;
  const waypoints = props.steps.map((s) => [Number(s.latitude), Number(s.longitude)]);
  const segments = await fetchRealSegments(waypoints);
  if (seq !== drawSeq || !kakaoMap) return;

  const bounds = new K.LatLngBounds();

  for (const seg of segments) {
    if (!Array.isArray(seg.coords) || seg.coords.length < 2) continue;
    const path = seg.coords.map(([lat, lng]) => {
      const pt = new K.LatLng(lat, lng);
      bounds.extend(pt);
      return pt;
    });
    const border = new K.Polyline({
      path,
      strokeWeight: 8,
      strokeColor: "#FFFFFF",
      strokeOpacity: 0.92,
      strokeStyle: "solid",
      zIndex: 3,
    });
    border.setMap(kakaoMap);
    kakaoObjects.push(border);

    const line = new K.Polyline({
      path,
      strokeWeight: 5,
      strokeColor: seg.color || "#0F6B46",
      strokeOpacity: 0.95,
      strokeStyle: seg.mode === "WALK" ? "shortdash" : "solid",
      zIndex: 4,
    });
    line.setMap(kakaoMap);
    kakaoObjects.push(line);
  }

  props.steps.forEach((step) => {
    const pos = new K.LatLng(Number(step.latitude), Number(step.longitude));
    bounds.extend(pos);
    const html = `<div class="rm-kakao-pin">
      <span class="rm-kakao-num">${step.stepNo}</span>
      <span class="rm-kakao-label">${escapeHtml(step.name)}</span>
    </div>`;
    const ov = new K.CustomOverlay({
      position: pos,
      content: html,
      yAnchor: 1.15,
      zIndex: 20 + step.stepNo,
    });
    ov.setMap(kakaoMap);
    kakaoObjects.push(ov);
  });

  if (props.steps.length === 1) {
    kakaoMap.setCenter(
      new K.LatLng(Number(props.steps[0].latitude), Number(props.steps[0].longitude)),
    );
    kakaoMap.setLevel(4);
  } else {
    kakaoMap.setBounds(bounds, 44, 44, 44, 44);
  }
}

async function drawLeaflet() {
  if (!leafletOverlay) return;
  const seq = ++drawSeq;
  leafletOverlay.clearLayers();
  if (!props.steps.length) {
    if (props.commute) leafletMap.setView([37.5665, 126.978], 11, { animate: false });
    return;
  }
  const size = props.commute ? 30 : 26;
  const coordinates = props.steps.map((s) => [Number(s.latitude), Number(s.longitude)]);
  const segments = props.commute ? [] : await fetchRealSegments(coordinates);
  if (seq !== drawSeq || !leafletOverlay) return;

  for (const seg of segments) {
    if (!Array.isArray(seg.coords) || seg.coords.length < 2) continue;
    L.polyline(seg.coords, {
      color: seg.color || "#0F6B46",
      weight: 4,
      dashArray: seg.mode === "WALK" ? "6 6" : undefined,
    }).addTo(leafletOverlay);
  }

  props.steps.forEach((step, index) => {
    const className = props.commute
      ? `geo-pin commute-pin ${step.stepNo === "직장" ? "work-pin" : "home-pin"}`
      : "geo-pin";
    const tooltip = document.createElement("span");
    tooltip.textContent = step.name;
    L.marker(coordinates[index], {
      icon: L.divIcon({ className, html: escapeHtml(step.stepNo), iconSize: [size, size], iconAnchor: [size / 2, size / 2] }),
    }).bindTooltip(tooltip).addTo(leafletOverlay);
  });
  leafletMap.fitBounds(coordinates, { maxZoom: 16, padding: [28, 28] });
}

function draw() {
  if (usingKakao.value) drawKakao();
  else drawLeaflet();
}

function initLeaflet() {
  if (!element.value) return;
  usingKakao.value = false;
  leafletMap = L.map(element.value, { scrollWheelZoom: true });
  leafletOverlay = L.layerGroup().addTo(leafletMap);
  L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
    maxZoom: 19,
    attribution:
      '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
  })
    .on("tileerror", () => {
      tileFailed.value = true;
    })
    .addTo(leafletMap);
  drawLeaflet();
}

onMounted(async () => {
  if (kakaoKey && !props.commute) {
    try {
      const kakao = await loadKakaoSdk(kakaoKey);
      const first = props.steps?.[0];
      kakaoMap = new kakao.maps.Map(element.value, {
        center: new kakao.maps.LatLng(
          first ? Number(first.latitude) : 37.5445,
          first ? Number(first.longitude) : 127.056,
        ),
        level: 5,
      });
      usingKakao.value = true;
      await drawKakao();
      return;
    } catch {
      // Fallback to Leaflet if Kakao SDK blocked
    }
  }
  initLeaflet();
  if (props.commute) {
    resizeObserver = new ResizeObserver(() => leafletMap.invalidateSize({ animate: false }));
    resizeObserver.observe(element.value);
  }
});

watch(
  () => props.steps,
  () => draw(),
  { deep: true },
);

onBeforeUnmount(() => {
  clearKakao();
  resizeObserver?.disconnect();
  leafletMap?.remove();
});
</script>

<template>
  <div ref="element" class="route-map" :aria-label="commute ? '출퇴근 역 지도' : '코스 방문지 지도'"></div>
  <p v-if="tileFailed" class="note">배경 지도를 불러오지 못했습니다.</p>
</template>

<style scoped>
.route-map {
  height: 300px;
  border-radius: 14px;
  overflow: hidden;
  margin: 12px 0 8px;
}

:deep(.rm-kakao-pin) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px 5px 6px;
  border-radius: 9999px;
  background: #FFFFFF;
  border: 1.5px solid #0F6B46;
  box-shadow: 0 6px 16px rgba(15, 107, 70, 0.2);
  white-space: nowrap;
}

:deep(.rm-kakao-num) {
  width: 20px;
  height: 20px;
  border-radius: 9999px;
  background: #0F6B46;
  color: #FFFFFF;
  font-size: 11px;
  font-weight: 800;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

:deep(.rm-kakao-label) {
  font-size: 12px;
  font-weight: 700;
  color: #191F28;
  max-width: 150px;
  overflow: hidden;
  text-overflow: ellipsis;
}
</style>
