<script setup>
import { categories } from "./store";
import { Clock, Sparkles, CalendarClock } from "lucide-vue-next";

defineProps({ hideTaste: Boolean });
const model = defineModel({ required: true });

const durations = [
  { value: 120, label: "2시간" },
  { value: 180, label: "3시간" },
  { value: 240, label: "4시간" },
];

function tomorrowAt18() {
  const d = new Date();
  d.setDate(d.getDate() + 1);
  const ymd = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(d);
  return `${ymd}T18:00`;
}
</script>

<template>
  <div class="opt-stack">
    <div v-if="!hideTaste" class="opt-group">
      <span class="opt-label">
        <Sparkles :size="12" :stroke-width="2.1" aria-hidden="true" />
        <span>오늘의 취향</span>
      </span>
      <div class="opt-chip-group" role="radiogroup" aria-label="오늘의 취향">
        <button
          type="button"
          role="radio"
          v-for="(label, k) in categories"
          :key="k"
          class="opt-chip"
          :class="{ active: model.category === k }"
          :aria-checked="model.category === k"
          @click="model.category = k"
        >
          {{ label }}
        </button>
      </div>
    </div>

    <div class="opt-group">
      <span class="opt-label">
        <Clock :size="12" :stroke-width="2.1" aria-hidden="true" />
        <span>가용 시간</span>
      </span>
      <div class="opt-seg-group" role="radiogroup" aria-label="가용 시간">
        <button
          type="button"
          role="radio"
          v-for="d in durations"
          :key="d.value"
          class="opt-seg-btn"
          :class="{ active: model.availableMin === d.value }"
          :aria-checked="model.availableMin === d.value"
          @click="model.availableMin = d.value"
        >
          {{ d.label }}
        </button>
      </div>
    </div>

    <div class="opt-group">
      <div class="opt-label-row">
        <span class="opt-label">
          <CalendarClock :size="12" :stroke-width="2.1" aria-hidden="true" />
          <span>출발 일시</span>
        </span>
        <div class="opt-quick-presets">
          <button
            type="button"
            class="opt-preset-btn"
            :class="{ active: !model.time }"
            @click="model.time = ''"
          >
            오늘 자동
          </button>
          <button
            type="button"
            class="opt-preset-btn"
            :class="{ active: model.time === tomorrowAt18() }"
            @click="model.time = tomorrowAt18()"
          >
            내일 18:00
          </button>
        </div>
      </div>
      <input
        type="datetime-local"
        v-model="model.time"
        class="opt-datetime-input"
        aria-label="출발 일시"
      />
      <p class="opt-hint">
        {{ model.time ? "지정한 출발 시각 기준으로 코스와 회차를 맞춥니다." : "비워두면 오늘 18:00 또는 현재 시각 중 늦은 시각으로 계산해요." }}
      </p>
    </div>
  </div>
</template>
