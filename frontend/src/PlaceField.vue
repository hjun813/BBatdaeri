<script setup>
import { nextTick, onMounted, onUnmounted, ref, watch } from "vue";
import { Building2, Home, MapPin, Search, X } from "lucide-vue-next";

const props = defineProps({
  title: String, kind: String, ready: Boolean, station: Object, other: Object, lookup: Function,
});
const emit = defineEmits(["pick"]);
const field = ref(null), input = ref(null), changeButton = ref(null);
const editing = ref(false);
const query = ref(""), results = ref([]), busy = ref(false), searched = ref(false), error = ref("");
let request = 0;
function reset() {
  request++;
  results.value = [];
  busy.value = searched.value = false;
  error.value = "";
}
watch(query, reset, { flush: "sync" });
function dismiss() {
  reset();
  if (props.station) {
    query.value = "";
    editing.value = false;
  }
}
function dismissOutside(event) {
  if (!field.value?.contains(event.target)) dismiss();
}
function dismissOnBlur(event) {
  if (event.relatedTarget && !field.value?.contains(event.relatedTarget)) dismiss();
}
function dismissOnEscape() {
  dismiss();
  nextTick(() => (changeButton.value ?? input.value)?.focus());
}
function editStation() {
  editing.value = true;
  nextTick(() => input.value?.focus());
}
onMounted(() => document.addEventListener("pointerdown", dismissOutside));
onUnmounted(() => document.removeEventListener("pointerdown", dismissOutside));

function search() {
  if (!props.ready || busy.value || !query.value.trim()) return;
  reset();
  const id = request;
  busy.value = true;
  props.lookup(query.value.trim(), (data, failure) => {
    if (id !== request) return;
    busy.value = false;
    error.value = failure || "";
    searched.value = !failure;
    results.value = data;
  });
}
function pick(item) {
  const lat = Number(item.y), lng = Number(item.x);
  if (props.other?.lat === lat && props.other.lng === lng) {
    error.value = "직장과 집을 서로 다른 위치로 선택해 주세요.";
    return;
  }
  query.value = "";
  editing.value = false;
  emit("pick", { name: item.place_name, address: item.road_address_name || item.address_name, lat, lng });
  nextTick(() => changeButton.value?.focus());
}
function clearStation() {
  reset();
  query.value = "";
  emit("pick", null);
  nextTick(() => input.value?.focus());
}
</script>

<template>
  <div ref="field" class="station-box" @focusout="dismissOnBlur" @keydown.esc.prevent="dismissOnEscape">
    <div class="station-box-head">
      <span class="station-box-label">
        <Building2
          v-if="kind === 'work'"
          :size="15"
          :stroke-width="2.1"
          aria-hidden="true"
        />
        <Home v-else :size="15" :stroke-width="2.1" aria-hidden="true" />
        <span>{{ title }} 근처 장소</span>
      </span>
    </div>

    <div class="place-search">
      <div v-if="station && !editing" class="station-search-box">
        <MapPin :size="16" class="selected-place-icon" aria-hidden="true" />
        <strong class="selected-place-name" :title="station.name">{{ station.name }}</strong>
        <button
          ref="changeButton"
          type="button"
          class="station-search-btn"
          :aria-label="title + ' 장소 변경'"
          :disabled="!ready"
          @click="editStation"
        >
          변경
        </button>
        <button
          type="button"
          class="chip-remove-btn"
          :aria-label="title + ' 장소 선택 해제'"
          @click="clearStation"
        >
          <X :size="13" :stroke-width="2.4" />
        </button>
      </div>
      <div v-else class="station-search-box">
        <Search
          :size="16"
          :stroke-width="2"
          class="station-search-icon"
          aria-hidden="true"
        />
        <input
          ref="input"
          v-model="query"
          :aria-label="title + ' 장소 검색'"
          :placeholder="title + ' 근처 장소 검색'"
          :disabled="!ready"
          maxlength="80"
          @keydown.enter.prevent="search"
        />
        <button
          type="button"
          class="station-search-btn"
          :disabled="!ready || busy || !query.trim()"
          @click="search"
        >
          {{ busy ? "검색 중" : "검색" }}
        </button>
      </div>

      <div v-if="error || searched" class="place-results">
        <p v-if="error" role="alert" class="error">{{ error }}</p>
        <p v-else-if="!results.length" role="status" class="note station-note">
          일치하는 장소를 찾지 못했어요. 장소 이름을 다시 확인해 주세요.
        </p>
        <div v-if="results.length" class="station-results">
          <button
            v-for="item in results"
            :key="item.id"
            class="station-result-item"
            type="button"
            @click="pick(item)"
          >
            <strong>{{ item.place_name }}</strong>
            <span class="station-result-line">{{ item.road_address_name || item.address_name }}</span>
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.place-search { position: relative; }
.station-search-box { height: 42px; }
.selected-place-icon { flex: none; color: var(--primary); }
.selected-place-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
}
.station-search-btn { white-space: nowrap; }
.chip-remove-btn { flex: none; }
.place-results {
  position: absolute;
  inset: calc(100% + 6px) 0 auto;
  z-index: 2;
  padding: 6px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: #fff;
  box-shadow: 0 8px 24px rgba(25, 31, 40, 0.14);
}
.place-results p { margin: 4px; }
.station-result-item { align-items: flex-start; flex-direction: column; text-align: left; gap: 3px; }
.station-box { min-width: 0; overflow-wrap: anywhere; }
</style>
