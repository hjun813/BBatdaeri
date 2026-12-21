<script setup>
import { ref, onMounted, onBeforeUnmount, watch } from "vue";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
import { useApp } from "./store";
const props = defineProps({ detail: Object }),
  s = useApp(),
  element = ref(null),
  error = ref("");
const hasPath = ref(false);
let kakaoMap,
  kakaoObjects = [];
function routes(coords) {
  const lines = [];
  hasPath.value = false;
  for (let i = 1; i < coords.length; i++) {
    const shapes = props.detail.routeInfo.paths?.[i - 1] || [];
    if (!shapes.length)
      lines.push({ points: [coords[i - 1], coords[i]], dash: true });
    else {
      hasPath.value = true;
      for (const segment of shapes)
        lines.push({ points: segment.map((p) => [p.lat, p.lng]), dash: false });
    }
  }
  return lines;
}
async function loadKakao(key) {
  await new Promise((resolve, reject) => {
    const script = document.createElement("script");
    const timeout = setTimeout(() => reject(Error()), 6000);
    script.src =
      "https://dapi.kakao.com/v2/maps/sdk.js?autoload=false&appkey=" +
      encodeURIComponent(key);
    script.onload = () => {
      if (!window.kakao?.maps) {
        reject(Error());
        return;
      }
      window.kakao.maps.load(() => {
        clearTimeout(timeout);
        resolve();
      });
    };
    script.onerror = reject;
    document.head.append(script);
  });
}
function kakaoDraw(coords, pins, lines) {
  const maps = window.kakao.maps;
  const pos = (c) => new maps.LatLng(...c);
  const bounds = new maps.LatLngBounds();
  if (!kakaoMap)
    kakaoMap = new maps.Map(element.value, {
      center: pos(coords[0]),
      level: 5,
    });
  kakaoObjects.forEach((o) => o.setMap(null));
  kakaoObjects = [];
  for (const { points, dash } of lines) {
    const path = points.map(pos);
    path.forEach((x) => bounds.extend(x));
    kakaoObjects.push(
      new maps.Polyline({
        map: kakaoMap,
        path,
        strokeWeight: 4,
        strokeColor: "#078e58",
        strokeStyle: dash ? "shortdash" : "solid",
      }),
    );
  }
  pins.forEach(([name], i) => {
    const content = document.createElement("span");
    content.className = "geo-pin";
    content.textContent = name;
    const position = pos(coords[i]);
    bounds.extend(position);
    kakaoObjects.push(
      new maps.CustomOverlay({ map: kakaoMap, position, content }),
    );
  });
  kakaoMap.setBounds(bounds);
}
let map,
  overlay,
  alive = true;
function draw() {
  if (!map && !kakaoMap) return;
  overlay?.clearLayers();
  const p = props.detail.plan,
    stops = s.catalog.stops;
  const pins = [
    ["회사", props.detail.points?.work || stops[p.workStop]],
    ...props.detail.steps.map((x) => [String(x.step.positionNo), x.place]),
    ["집", props.detail.points?.home || stops[p.homeStop]],
  ];
  const coords = pins.map(([label, place]) => [place.lat, place.lng]);
  const lines = routes(coords);
  if (kakaoMap) return kakaoDraw(coords, pins, lines);
  for (const { points, dash } of lines)
    L.polyline(points, {
      color: "#078e58",
      weight: dash ? 3 : 4,
      dashArray: dash ? "7 6" : undefined,
    }).addTo(overlay);
  pins.forEach(([label, place], i) => {
    const title = document.createElement("span");
    title.textContent = place.name || label;
    L.marker(coords[i], {
      title: title.textContent,
      icon: L.divIcon({
        className: "geo-pin",
        html: label,
        iconSize: [26, 26],
        iconAnchor: [13, 13],
      }),
    })
      .bindTooltip(title)
      .addTo(overlay);
  });
  map.fitBounds(
    L.latLngBounds([...coords, ...lines.flatMap((l) => l.points)]).pad(0.15),
    {
      maxZoom: 16,
      padding: [12, 12],
    },
  );
}
onMounted(async () => {
  try {
    await s.loadCatalog();
    if (!alive) return;
    if (!s.defaults.kakaoMapKey) await s.loadDefaults();
    if (!alive) return;
    if (s.defaults.kakaoMapKey) {
      try {
        await loadKakao(s.defaults.kakaoMapKey);
        if (!alive) return;
        const point = props.detail.points.work;
        kakaoMap = new window.kakao.maps.Map(element.value, {
          center: new window.kakao.maps.LatLng(point.lat, point.lng),
          level: 5,
        });
        draw();
        return;
      } catch {
        if (!alive) return;
        kakaoMap = null;
        error.value = "카카오 지도 연결 실패 · 기본 지도로 표시합니다.";
      }
    }
    map = L.map(element.value, { scrollWheelZoom: false });
    overlay = L.layerGroup().addTo(map);
    L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
      maxZoom: 19,
      attribution:
        '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
    })
      .on(
        "tileerror",
        () =>
          (error.value =
            "배경 지도를 불러오지 못했습니다. 지점과 방문 순서를 표시합니다."),
      )
      .addTo(map);
    draw();
  } catch (e) {
    error.value = e.message;
  }
});
watch(() => props.detail, draw);
onBeforeUnmount(() => {
  alive = false;
  kakaoObjects.forEach((o) => o.setMap(null));
  map?.remove();
});
</script>
<template>
  <div class="geo-map" ref="element" aria-label="추천 코스 위치 지도"></div>
  <small>{{
    error ||
    (hasPath
      ? "실선은 TMAP 경로, 점선은 이동 순서입니다."
      : "점선은 방문 순서를 표시합니다.")
  }}</small>
</template>
