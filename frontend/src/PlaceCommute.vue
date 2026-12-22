<script setup>
import { computed, reactive, ref, onMounted, onBeforeUnmount } from "vue";
import { useApp } from "./store";

const key = import.meta.env.VITE_KAKAO_MAP_KEY?.trim();
import { useRouter } from "vue-router";
const s = useApp(), router = useRouter();
const busy = ref(true);
const storage = "bbattery.placeCommute." + s.user.userId;
const labels = ["직장", "집"];
const selected = ref([null, null]);

import PlaceField from "./PlaceField.vue";
import { ArrowRight, TrainFront, Car, Footprints, Check } from "lucide-vue-next";

const transportOptions = [
  { key: "TRANSIT", label: "대중교통", icon: TrainFront },
  { key: "CAR", label: "자차", icon: Car },
  { key: "WALK", label: "도보·자전거", icon: Footprints },
];

const avoidOptions = [
  { key: "WAITING", label: "웨이팅 긴 곳", apiCategory: "FOOD" },
  { key: "NOISY_BAR", label: "시끄러운 술집", apiCategory: "RESTAURANT" },
  { key: "TRANSFERS", label: "환승 많은 동선", apiCategory: null },
  { key: "OUTDOOR_COLD", label: "야외/추운 곳", apiCategory: "OUTDOOR" },
];


const form = reactive({ transport: "TRANSIT", avoidTags: [] });
const activeTransport = computed(
  () =>
    transportOptions.find((t) => t.key === form.transport) ?? transportOptions[0],
);


function toggleAvoidTag(key) {
  if (key === "NONE") {
    form.avoidTags = [];
    return;
  }
  if (form.avoidTags.includes(key)) {
    form.avoidTags = form.avoidTags.filter((k) => k !== key);
  } else {
    form.avoidTags = [...form.avoidTags, key];
  }
}


const snapshot = computed(() => JSON.stringify({ places: selected.value, ...form }));
const initial = ref("");
const isCommuteDirty = computed(() => snapshot.value !== initial.value);
const canSaveCommute = computed(() => !busy.value && selected.value.every(Boolean) && (isCommuteDirty.value || !s.commute?.isPlace));

const canvas = ref(null), ready = ref(false), error = ref(""), message = ref("");
const mapPanel = ref(null);
let panelObserver;
let maps, map, places, observer, timer, script, disposed = false;
let pins = [];

onMounted(() => {
  const panel = mapPanel.value;
  panelObserver = new ResizeObserver(([entry]) => {
    if (getComputedStyle(panel).alignSelf !== "stretch" || entry.contentRect.height === 0) return;
    panel.style.setProperty("--place-map-height", `${entry.contentRect.height}px`);
    panelObserver.disconnect();
  });
  panelObserver.observe(panel);
});

onMounted(async () => {
  try {
    const [profile] = await Promise.all([
      s.api("/users/me/place-commute").catch(e => {
        if (e.code !== "COMMUTE_NOT_FOUND") throw e;
        return null;
      }),
      s.loadCommute(),
    ]);
    if (disposed) return;
    let data = profile;
    if (!profile) {
      initial.value = snapshot.value;
      try { data = JSON.parse(localStorage.getItem(storage)); } catch { return; }
      if (!data) return;
      message.value = "이전에 선택한 장소입니다. 저장하면 추천에 적용돼요.";
    }
    const points = data.places ?? data;
    if (!Array.isArray(points) || points.length !== 2 ||
        !points.every(p => p?.name && Number.isFinite(p.lat) && Number.isFinite(p.lng))) return;
    selected.value = points;
    if (transportOptions.some(t => t.key === data.transport)) form.transport = data.transport;
    if (Array.isArray(data.avoidTags)) form.avoidTags = data.avoidTags;
    if (profile) initial.value = snapshot.value;
    draw();
  } catch (e) {
    message.value = e.message;
  } finally {
    busy.value = false;
  }
});

function draw() {
  if (!map) return;
  pins.forEach(pin => pin.setMap(null));
  pins = [];
  const bounds = new maps.LatLngBounds();
  let position;
  selected.value.forEach((place, index) => {
    if (!place) return;
    position = new maps.LatLng(place.lat, place.lng);
    bounds.extend(position);
    pins.push(new maps.CustomOverlay({
      map, position, xAnchor: 0.5, yAnchor: 0.5,
      content: '<b style="background:' + (index ? "#334155" : "#0f6b46") +
        ';color:white;display:grid;place-items:center;width:28px;height:28px;border-radius:50%;font-size:11px;line-height:1;white-space:nowrap">' + labels[index] + '</b>',
    }));
  });
  if (pins.length === 2) map.setBounds(bounds, 50, 50, 50, 50);
  else if (position) {
    map.setLevel(3);
    map.setCenter(position);
  }
}

function failed() {
  if (!disposed) error.value = "카카오맵을 열 수 없어요. 네트워크와 JavaScript 키, 등록 도메인을 확인해 주세요.";
}
function initialize() {
  if (disposed) return;
  try {
    maps = window.kakao.maps;
    maps.load(() => {
      if (disposed) return;
      try {
        places = new maps.services.Places();
        map = new maps.Map(canvas.value, { center: new maps.LatLng(37.5665, 126.978), level: 7 });
        observer = new ResizeObserver(() => { map.relayout(); draw(); });
        observer.observe(canvas.value);
        clearTimeout(timer);
        error.value = "";
        ready.value = true;
      } catch { failed(); }
    });
  } catch { failed(); }
}
onMounted(() => {
  if (!key) {
    error.value = "frontend/.env에 VITE_KAKAO_MAP_KEY를 설정하고 개발 서버를 다시 시작해 주세요.";
    return;
  }
  timer = setTimeout(failed, 15000);
  if (window.kakao?.maps) return initialize();
  script = document.createElement("script");
  script.src = "https://dapi.kakao.com/v2/maps/sdk.js?autoload=false&libraries=services&appkey=" + encodeURIComponent(key);
  script.onload = initialize;
  script.onerror = failed;
  document.head.appendChild(script);
});
onBeforeUnmount(() => {
  disposed = true;
  clearTimeout(timer);
  panelObserver?.disconnect();
  observer?.disconnect();
  script?.remove();

});

function lookup(keyword, callback) {
  places.keywordSearch(keyword, (data, status) => {
    if (disposed) return;
    if (status === maps.services.Status.OK) callback(data);
    else if (status === maps.services.Status.ZERO_RESULT) callback([]);
    else callback([], "검색하지 못했어요. 다시 시도해 주세요.");
  });
}

function choose(index, place) {
  selected.value[index] = place;
  message.value = "";
  draw();
}
async function save() {
  if (!canSaveCommute.value) return;
  busy.value = true;
  try {
    await s.api("/users/me/place-commute", "PUT", JSON.parse(snapshot.value));
    try { localStorage.removeItem(storage); } catch {}
    await s.loadCommute();
    if (disposed) return;
    initial.value = snapshot.value;
    s.notify("장소 동선을 저장하고 추천에 적용했습니다.");
    router.push("/");
  } catch (e) {
    message.value = e.message;
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <div class="commute-layout">
  <section class="card commute-card">
    <div class="commute-header">
      <span class="eyebrow">퇴근길 맞춤 기준</span>
      <h1>출퇴근 동선 설정</h1>
      <p>카카오맵에서 직장과 집 근처 장소를 검색해 동선을 설정해 보세요.</p>
    </div>

    <div class="commute-preview" aria-live="polite">
      <div class="preview-node">
        <span class="preview-role">직장</span>
        <div class="preview-station">
          <strong :title="selected[0]?.name">{{ selected[0]?.name || "미선택" }}</strong>
        </div>
      </div>

      <div class="preview-connector" aria-hidden="true">
        <span class="preview-line"></span>
        <span class="preview-mode-pill">
          <component :is="activeTransport.icon" :size="13" :stroke-width="2.1" />
          <span>{{ activeTransport.label }}</span>
        </span>
        <span class="preview-line"></span>
        <ArrowRight :size="14" :stroke-width="2.2" class="preview-arrow" />
      </div>

      <div class="preview-node is-right">
        <span class="preview-role">집</span>
        <div class="preview-station">
          <strong :title="selected[1]?.name">{{ selected[1]?.name || "미선택" }}</strong>
        </div>
      </div>
    </div>

    <form class="commute-form" :inert="busy" @submit.prevent="save">
      <div class="station-fields">
        <PlaceField v-for="(label, i) in labels" :key="label"
          :title="label" :kind="i ? 'home' : 'work'" :station="selected[i]"
          :ready="ready" :lookup="lookup" :other="selected[1-i]"
          @pick="choose(i, $event)" />
      </div>

      <div class="commute-section">
        <span class="commute-section-label">주 이동 수단</span>
        <div class="transport-grid" role="radiogroup" aria-label="주 이동 수단">
          <button
            type="button"
            role="radio"
            v-for="opt in transportOptions"
            :key="opt.key"
            class="transport-card"
            :class="{ active: form.transport === opt.key }"
            :aria-checked="form.transport === opt.key"
            @click="form.transport = opt.key"
          >
            <component :is="opt.icon" :size="20" :stroke-width="1.9" aria-hidden="true" />
            <span>{{ opt.label }}</span>
          </button>
        </div>
      </div>

      <div class="commute-section">
        <div class="commute-section-head">
          <span class="commute-section-label">피하고 싶은 장소</span>
          <small class="note">여러 개 선택할 수 있어요</small>
        </div>
        <div class="avoid-chips" role="group" aria-label="피하고 싶은 장소">
          <button
            type="button"
            class="avoid-chip"
            :class="{ active: form.avoidTags.length === 0 }"
            :aria-pressed="form.avoidTags.length === 0"
            @click="toggleAvoidTag('NONE')"
          >
            <Check
              v-if="form.avoidTags.length === 0"
              :size="13"
              :stroke-width="2.5"
              aria-hidden="true"
            />
            <span>선택 안 함</span>
          </button>
          <button
            type="button"
            v-for="opt in avoidOptions"
            :key="opt.key"
            class="avoid-chip"
            :class="{ active: form.avoidTags.includes(opt.key) }"
            :aria-pressed="form.avoidTags.includes(opt.key)"
            @click="toggleAvoidTag(opt.key)"
          >
            <Check
              v-if="form.avoidTags.includes(opt.key)"
              :size="13"
              :stroke-width="2.5"
              aria-hidden="true"
            />
            <span>{{ opt.label }}</span>
          </button>
        </div>
      </div>

      <button :disabled="!canSaveCommute" class="primary full commute-save-btn">
        {{
           isCommuteDirty
              ? "동선 저장하기"
              : !s.commute?.isPlace ? "이 동선으로 추천받기" : "변경된 내용이 없어요"
        }}
      </button>
    </form>
    <p v-if="message" class="note" role="status">{{ message }}</p>
  </section>
  <aside ref="mapPanel" class="station-map">
    <div ref="canvas" class="route-map"></div>
    <p v-if="!ready" class="note" role="status">{{ error || "카카오맵을 불러오는 중…" }}</p>
  </aside>
  </div>
</template>

<style scoped>
.route-map { position: absolute; inset: 0; border-radius: 14px; overflow: hidden; }
.station-map { position: relative; justify-content: center; }
.station-map p { position: absolute; inset-inline: 12px; overflow-wrap: anywhere; }
.preview-node { max-width: 100%; }
.preview-station { min-width: 0; max-width: 100%; }
.preview-station strong { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

@media (width > 700px) {
  .commute-preview {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    row-gap: 4px;
  }

  .preview-node {
    display: contents;
  }

  .preview-role {
    grid-area: 1 / 1;
  }

  .preview-station {
    grid-area: 2 / 1;
  }

  .preview-node.is-right .preview-role {
    grid-column: 2;
    justify-self: end;
  }

  .preview-node.is-right .preview-station {
    grid-column: 2;
    justify-self: end;
    text-align: right;
  }

  .preview-connector {
    grid-area: 1 / 1 / 2 / -1;
    position: relative;
    margin-inline: 58px;
    padding-inline: 14px;
  }

  .preview-arrow {
    position: absolute;
    inset-inline-end: 0;
  }
}

@container (width > 960px) {
  .commute-layout {
    max-width: 1304px;
  }

  .station-map {
    width: 100%;
    height: var(--place-map-height, auto);
    aspect-ratio: auto;
    margin-top: 0;
    align-self: stretch;
  }
}
</style>
