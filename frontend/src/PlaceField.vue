<script setup>
import { ref, watch } from "vue";
import { Building2, Home, Search, X } from "lucide-vue-next";

const props = defineProps({
  title: String, kind: String, ready: Boolean, station: Object, other: Object, lookup: Function,
});
const emit = defineEmits(["pick"]);
const query = ref(""), results = ref([]), busy = ref(false), searched = ref(false), error = ref("");
let request = 0;
function reset() {
  request++;
  results.value = [];
  busy.value = searched.value = false;
  error.value = "";
}
watch(query, reset, { flush: "sync" });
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
  emit("pick", { name: item.place_name, address: item.road_address_name || item.address_name, lat, lng });
}
function clearStation() {
  reset();
  query.value = "";
  emit("pick", null);
}
</script>

<template>
  <div class="station-box">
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
      <span v-if="station" class="station-box-status">선택 완료</span>
    </div>

    <div class="station-search-box">
      <Search
        :size="16"
        :stroke-width="2"
        class="station-search-icon"
        aria-hidden="true"
      />
      <input
        v-model="query"
        :aria-label="title + ' 장소 검색'"
        :placeholder="title + ' 근처 장소 검색'" :disabled="!ready"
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

    <p v-if="error" role="alert" class="error">{{ error }}</p>
    <p v-if="searched && !results.length" class="note station-note">
      일치하는 역을 찾지 못했어요. 장소 이름을 다시 확인해 주세요.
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

    <div v-if="station" class="selected-station-row">
      <span class="selected-station-chip">
        <strong :title="station.address">{{ station.name }}</strong>
        <button
          type="button"
          class="chip-remove-btn"
          :aria-label="title + ' 장소 선택 해제'"
          @click="clearStation"
        >
          <X :size="13" :stroke-width="2.4" />
        </button>
      </span>
    </div>
  </div>
</template>

<style scoped>
.station-result-item { align-items: flex-start; flex-direction: column; text-align: left; gap: 3px; }
.station-box { min-width: 0; overflow-wrap: anywhere; }
</style>
