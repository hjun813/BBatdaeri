<script setup>
import { categories } from "./store";
import { Clock, Sparkles, CalendarClock } from "lucide-vue-next";

defineProps({ choicesOnly: Boolean, scheduleOnly: Boolean });
const model = defineModel({ required: true });

const durations = [
  { value: 120, label: "2시간" },
  { value: 180, label: "3시간" },
  { value: 240, label: "4시간" },
];
const shortBreaks = {
  CAFE: "조용히 앉고 싶어요",
  OUTDOOR: "잠깐 걷고 싶어요",
  RESTAURANT: "든든하게 먹고 싶어요",
};
const extraDurations = [30, 60, 90];

function tomorrowAt18() {
  const d = new Date();
  d.setDate(d.getDate() + 1);
  const ymd = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(d);
  return `${ymd}T18:00`;
}
</script>

<template>
  <div class="opt-stack">
    <div v-if="!scheduleOnly" class="opt-group">
      <span class="opt-label">
        <Sparkles :size="12" :stroke-width="2.1" aria-hidden="true" />
        <span>{{ model.extraBudgetMinutes == null ? "오늘의 취향" : "어떻게 쉬고 싶어요?" }}</span>
      </span>
      <div class="opt-chip-group" role="radiogroup" :aria-label="model.extraBudgetMinutes == null ? '오늘의 취향' : '쉬는 방식'">
        <button
          type="button"
          role="radio"
          v-for="(label, k) in model.extraBudgetMinutes == null ? categories : shortBreaks"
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

    <div v-if="!scheduleOnly && model.extraBudgetMinutes != null" class="opt-group">
      <span class="opt-label">
        <Clock :size="12" :stroke-width="2.1" aria-hidden="true" />
        <span>퇴근길에 더 쓸 시간</span>
      </span>
      <div class="opt-seg-group" role="radiogroup" aria-label="퇴근길에 더 쓸 시간">
        <button
          v-for="duration in extraDurations"
          :key="duration"
          type="button"
          role="radio"
          class="opt-seg-btn"
          :class="{ active: model.extraBudgetMinutes === duration }"
          :aria-checked="model.extraBudgetMinutes === duration"
          @click="model.extraBudgetMinutes = duration"
        >
          +{{ duration }}분
        </button>
      </div>
      <p class="opt-hint">바로 귀가할 때보다 더 쓸 시간이에요. 우회 이동도 포함해요.</p>
    </div>

    <div v-else-if="!scheduleOnly" class="opt-group">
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

    <div v-if="!choicesOnly" class="opt-group">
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
