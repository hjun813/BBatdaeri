<script setup>
import { ref, onMounted, onBeforeUnmount, watch } from "vue";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
import { Crosshair, Plus, Minus } from "lucide-vue-next";

const props = defineProps({
  places: { type: Array, default: () => [] },
  hoveredPlaceId: { type: String, default: null },
  selectedPlaceId: { type: String, default: null },
  commute: { type: Object, default: null },
  activePlan: { type: Object, default: null },
});

const emit = defineEmits(["select-place", "hover-place"]);

const mapEl = ref(null);
const tileFailed = ref(false);
let map, placeLayer, routeLayer, tileLayer, resizeObserver, resizeTimer;
let routeRequestSeq = 0;
const markerMap = new Map();
const routeCache = new Map();

async function fetchRoadPath(waypoints, transport) {
  if (waypoints.length < 2) return waypoints;
  const profile = transport === "WALK" ? "foot" : "driving";
  const key =
    profile +
    ":" +
    waypoints.map(([lat, lng]) => `${lng.toFixed(5)},${lat.toFixed(5)}`).join(";");
  if (routeCache.has(key)) return routeCache.get(key);

  const coordStr = waypoints
    .map(([lat, lng]) => `${lng.toFixed(6)},${lat.toFixed(6)}`)
    .join(";");
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 4500);
  try {
    const res = await fetch(
      `https://router.project-osrm.org/route/v1/${profile}/${coordStr}?overview=full&geometries=geojson`,
      { signal: controller.signal },
    );
    if (!res.ok) return waypoints;
    const data = await res.json();
    const coords = data?.routes?.[0]?.geometry?.coordinates;
    if (Array.isArray(coords) && coords.length >= 2) {
      const latLngs = coords.map(([lng, lat]) => [lat, lng]);
      routeCache.set(key, latLngs);
      return latLngs;
    }
  } catch {
    // Graceful fallback to direct coordinates if routing service is unreachable
  } finally {
    clearTimeout(timeout);
  }
  return waypoints;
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

function drawPlaces() {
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

async function drawRoutes() {
  if (!routeLayer) return;
  const seq = ++routeRequestSeq;
  routeLayer.clearLayers();

  // 1. Active Recommended Course Route (Real road geometry via OSRM)
  if (props.activePlan?.steps?.length) {
    const waypoints = [];
    if (props.commute?.workStation) {
      const w = props.commute.workStation;
      waypoints.push([w.latitude, w.longitude]);
    }
    props.activePlan.steps.forEach((step) => {
      waypoints.push([step.latitude, step.longitude]);
    });
    if (props.commute?.homeStation) {
      const h = props.commute.homeStation;
      waypoints.push([h.latitude, h.longitude]);
    }

    const roadCoords = await fetchRoadPath(waypoints, props.commute?.transport);
    if (seq !== routeRequestSeq || !routeLayer) return;

    if (roadCoords.length >= 2) {
      L.polyline(roadCoords, {
        color: "#FFFFFF",
        weight: 10,
        opacity: 0.96,
        lineCap: "round",
        lineJoin: "round",
      }).addTo(routeLayer);
      L.polyline(roadCoords, {
        color: "#0F6B46",
        weight: 5.5,
        opacity: 0.96,
        lineCap: "round",
        lineJoin: "round",
      }).addTo(routeLayer);
      L.polyline(roadCoords, {
        color: "#6EE7B7",
        weight: 2.5,
        opacity: 0.9,
        dashArray: "6 12",
        className: "mt-route-flow",
      }).addTo(routeLayer);
    }

    if (props.commute?.workStation) {
      const w = props.commute.workStation;
      L.marker([w.latitude, w.longitude], {
        icon: L.divIcon({
          className: "mt-pin-wrapper",
          html: `<div class="mt-station-pin is-work">회사</div>`,
          iconSize: [44, 24],
          iconAnchor: [22, 12],
        }),
        zIndexOffset: 700,
      }).addTo(routeLayer);
    }

    props.activePlan.steps.forEach((step) => {
      L.marker([step.latitude, step.longitude], {
        icon: L.divIcon({
          className: "mt-pin-wrapper",
          html: `<div class="mt-step-pill"><span class="mt-step-num">${step.stepNo}</span><span class="mt-step-name">${step.name}</span></div>`,
          iconSize: [140, 32],
          iconAnchor: [20, 16],
        }),
        zIndexOffset: 1000,
      }).addTo(routeLayer);
    });

    if (props.commute?.homeStation) {
      const h = props.commute.homeStation;
      L.marker([h.latitude, h.longitude], {
        icon: L.divIcon({
          className: "mt-pin-wrapper",
          html: `<div class="mt-station-pin is-home">집</div>`,
          iconSize: [36, 24],
          iconAnchor: [18, 12],
        }),
        zIndexOffset: 700,
      }).addTo(routeLayer);
    }

    if (roadCoords.length >= 2) {
      fitSmartBounds(roadCoords);
    }
    return;
  }

  // 2. Default Commute Preview Line (Real road geometry via OSRM)
  if (props.commute?.workStation && props.commute?.homeStation) {
    const w = props.commute.workStation;
    const h = props.commute.homeStation;
    const waypoints = [
      [w.latitude, w.longitude],
      [h.latitude, h.longitude],
    ];
    const roadCoords = await fetchRoadPath(waypoints, props.commute.transport);
    if (seq !== routeRequestSeq || !routeLayer) return;

    L.polyline(roadCoords, {
      color: "#FFFFFF",
      weight: 9,
      opacity: 0.92,
      lineCap: "round",
      lineJoin: "round",
    }).addTo(routeLayer);
    L.polyline(roadCoords, {
      color: "#0F6B46",
      weight: 4.5,
      opacity: 0.85,
      lineCap: "round",
      lineJoin: "round",
    }).addTo(routeLayer);

    L.marker(waypoints[0], {
      icon: L.divIcon({
        className: "mt-pin-wrapper",
        html: `<div class="mt-station-pin is-work">회사</div>`,
        iconSize: [44, 24],
        iconAnchor: [22, 12],
      }),
      zIndexOffset: 650,
    }).addTo(routeLayer);
    L.marker(waypoints[1], {
      icon: L.divIcon({
        className: "mt-pin-wrapper",
        html: `<div class="mt-station-pin is-home">집</div>`,
        iconSize: [36, 24],
        iconAnchor: [18, 12],
      }),
      zIndexOffset: 650,
    }).addTo(routeLayer);

    fitSmartBounds(roadCoords);
  }
}

function fitSmartBounds(coords) {
  if (!map || !coords.length) return;
  const isDesktop = window.innerWidth >= 1024;
  map.fitBounds(coords, {
    maxZoom: 15,
    paddingTopLeft: isDesktop ? [560, 48] : [36, 36],
    paddingBottomRight: [48, 48],
  });
}

function updateActiveStates() {
  for (const [id, entry] of markerMap.entries()) {
    const isActive =
      id === props.hoveredPlaceId || id === props.selectedPlaceId;
    entry.marker.setIcon(createPinIcon(entry.place, isActive));
    entry.marker.setZIndexOffset(isActive ? 950 : 100);
  }
}

function recenter() {
  if (!map) return;
  const coords = props.places
    .map((p) => [Number(p.latitude), Number(p.longitude)])
    .filter(([lat, lng]) => Number.isFinite(lat) && Number.isFinite(lng));
  if (coords.length) {
    fitSmartBounds(coords);
  } else {
    map.setView([37.5326, 127.0246], 12);
  }
}

function zoomIn() {
  map?.zoomIn();
}

function zoomOut() {
  map?.zoomOut();
}

onMounted(() => {
  map = L.map(mapEl.value, {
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
    .addTo(map);

  routeLayer = L.layerGroup().addTo(map);
  placeLayer = L.layerGroup().addTo(map);
  drawRoutes();
  drawPlaces();

  if (typeof ResizeObserver !== "undefined" && mapEl.value) {
    resizeObserver = new ResizeObserver(() => {
      map?.invalidateSize();
    });
    resizeObserver.observe(mapEl.value);
  }
  resizeTimer = setTimeout(() => map?.invalidateSize(), 280);
});

watch(() => props.places, drawPlaces, { deep: true });
watch(() => [props.hoveredPlaceId, props.selectedPlaceId], updateActiveStates);
watch(
  () => props.selectedPlaceId,
  (id) => {
    if (!id || !map) return;
    const entry = markerMap.get(id);
    if (!entry) return;
    const lat = Number(entry.place.latitude);
    const lng = Number(entry.place.longitude);
    if (Number.isFinite(lat) && Number.isFinite(lng)) {
      const isDesktop = window.innerWidth >= 1024;
      const offsetLng = isDesktop ? lng - 0.018 : lng;
      map.flyTo([lat, offsetLng], Math.max(map.getZoom(), 14), {
        duration: 0.45,
      });
    }
  },
);
watch(() => [props.commute, props.activePlan], drawRoutes, { deep: true });

onBeforeUnmount(() => {
  clearTimeout(resizeTimer);
  resizeObserver?.disconnect();
  map?.remove();
});
</script>

<template>
  <div class="explore-map-root is-osm-soft">
    <div ref="mapEl" class="explore-map-canvas" aria-label="서울 충전 장소 지도"></div>
    <p v-if="tileFailed" class="mt-map-notice">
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
