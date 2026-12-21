<script setup>
import { ref } from "vue";
import { useApp, useAction, lineColor } from "./store";
import { Search, X, Building2, Home } from "lucide-vue-next";

const props = defineProps({
  title: String,
  kind: { type: String, default: "work" },
  placeholder: { type: String, default: "역 이름을 검색하세요 (예: 역삼, 중계)" },
});
const station = defineModel();
const s = useApp(),
  { busy, error, run } = useAction();
const query = ref(""),
  results = ref([]),
  searched = ref(false);

function shortLine(lineName) {
  if (!lineName) return "";
  return lineName.replace(/^수도권\s*/, "").replace(/^서울\s*/, "");
}

function search() {
  run(async () => {
    if (!query.value.trim()) return;
    searched.value = false;
    results.value = await s.api(
      "/stops?" + new URLSearchParams({ query: query.value.trim() }),
    );
    searched.value = true;
  });
}

function pick(result) {
  station.value = result;
  results.value = [];
  searched.value = false;
  query.value = "";
}

function clearStation() {
  station.value = null;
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
        <span>{{ title }} 근처 역</span>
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
        :aria-label="title + ' 역 검색'"
        :placeholder="placeholder"
        maxlength="80"
        @keydown.enter.prevent="search"
      />
      <button
        type="button"
        class="station-search-btn"
        :disabled="busy || !query.trim()"
        @click="search"
      >
        {{ busy ? "검색 중" : "검색" }}
      </button>
    </div>

    <p v-if="error" role="alert" class="error">{{ error }}</p>
    <p v-if="searched && !results.length" class="note station-note">
      일치하는 역을 찾지 못했어요. 역 이름을 다시 확인해 주세요.
    </p>

    <div v-if="results.length" class="station-results">
      <button
        v-for="item in results"
        :key="item.stationId"
        class="station-result-item"
        type="button"
        @click="pick(item)"
      >
        <span class="station-result-left">
          <span
            class="line-dot"
            :style="{ backgroundColor: lineColor(item.lineName) }"
          ></span>
          <strong>{{ item.name }}</strong>
        </span>
        <span class="station-result-line">{{ shortLine(item.lineName) }}</span>
      </button>
    </div>

    <div v-if="station" class="selected-station-row">
      <span class="selected-station-chip">
        <span
          class="line-dot"
          :style="{ backgroundColor: lineColor(station.lineName) }"
        ></span>
        <span v-if="station.lineName" class="selected-station-line">
          {{ shortLine(station.lineName) }}
        </span>
        <strong>{{ station.name }}</strong>
        <button
          type="button"
          class="chip-remove-btn"
          :aria-label="title + ' 역 선택 해제'"
          @click="clearStation"
        >
          <X :size="13" :stroke-width="2.4" />
        </button>
      </span>
    </div>
  </div>
</template>
