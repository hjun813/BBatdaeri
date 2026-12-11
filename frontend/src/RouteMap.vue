<script setup>
import { ref, onMounted, onBeforeUnmount, watch } from "vue";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
import { useApp } from "./store";
const props = defineProps({ detail: Object }),
  s = useApp(),
  element = ref(null),
  error = ref("");
let map,
  overlay,
  alive = true;
function draw() {
  if (!map) return;
  overlay.clearLayers();
  const p = props.detail.plan,
    stops = s.catalog.stops;
  const pins = [
    ["회사", stops[p.workStop]],
    ...props.detail.steps.map((x) => [String(x.step.positionNo), x.place]),
    ["집", stops[p.homeStop]],
  ];
  const coords = pins.map(([label, place]) => [place.lat, place.lng]);
  L.polyline(coords, { color: "#078e58", weight: 3, dashArray: "7 6" }).addTo(
    overlay,
  );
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
  map.fitBounds(L.latLngBounds(coords).pad(0.15), {
    maxZoom: 16,
    padding: [12, 12],
  });
}
onMounted(async () => {
  try {
    await s.loadCatalog();
    if (!alive) return;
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
  map?.remove();
});
</script>
<template>
  <div class="geo-map" ref="element" aria-label="추천 코스 위치 지도"></div>
  <small>{{ error || "점선은 방문 순서를 표시합니다." }}</small>
</template>
