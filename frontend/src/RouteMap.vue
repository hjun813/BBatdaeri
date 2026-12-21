<script setup>
import { ref, onMounted, onBeforeUnmount, watch } from "vue";
import L from "leaflet";
import "leaflet/dist/leaflet.css";

const props = defineProps({ steps: { type: Array, required: true } });
const element = ref(null), tileFailed = ref(false);
let map, overlay;

function draw() {
  if (!overlay || !props.steps.length) return;
  overlay.clearLayers();
  const coordinates = props.steps.map((step) => [step.latitude, step.longitude]);
  L.polyline(coordinates, { color: "#0F6B46", weight: 3, dashArray: "7 6" }).addTo(overlay);
  props.steps.forEach((step, index) => {
    const tooltip = document.createElement("span");
    tooltip.textContent = step.name;
    L.marker(coordinates[index], {
      icon: L.divIcon({ className: "geo-pin", html: String(step.stepNo), iconSize: [26, 26], iconAnchor: [13, 13] }),
    }).bindTooltip(tooltip).addTo(overlay);
  });
  map.fitBounds(coordinates, { maxZoom: 16, padding: [24, 24] });
}

onMounted(() => {
  map = L.map(element.value, { scrollWheelZoom: false });
  overlay = L.layerGroup().addTo(map);
  L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
    maxZoom: 19,
    attribution: '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
  }).on("tileerror", () => { tileFailed.value = true; }).addTo(map);
  draw();
});
watch(() => props.steps, draw);
onBeforeUnmount(() => map?.remove());
</script>

<template>
  <div ref="element" class="route-map" aria-label="코스 방문지 지도"></div>
  <p class="note">{{ tileFailed ? "배경 지도를 불러오지 못했습니다." : "점선은 방문지 간 직선 연결입니다." }}</p>
</template>
<style scoped>
.route-map {
  height: 300px;
  border-radius: 14px;
  overflow: hidden;
  margin: 12px 0 8px;
}
</style>
