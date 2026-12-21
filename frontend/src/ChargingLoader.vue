<script setup>
import { ref, onMounted, onBeforeUnmount } from "vue";
import { Zap } from "lucide-vue-next";

const props = defineProps({
  steps: {
    type: Array,
    default: () => [
      "퇴근 동선을 확인하고 있어요",
      "현재 배터리 상태에 딱 맞는 충전 장소를 찾는 중...",
      "귀가 시간을 고려해 최적 코스를 조합하고 있어요",
    ],
  },
  cards: { type: Number, default: 3 },
  compact: { type: Boolean, default: false },
});

const stepIndex = ref(0);
let timer;

onMounted(() => {
  timer = setInterval(() => {
    stepIndex.value = (stepIndex.value + 1) % props.steps.length;
  }, 800);
});

onBeforeUnmount(() => clearInterval(timer));
</script>

<template>
  <div class="charging-loader" :class="{ 'is-compact': compact }" role="status" aria-live="polite">
    <div class="charging-banner">
      <img
        class="mascot-badge is-floating"
        :src="compact ? '/images/bb_mascot/bb_coffee.png' : '/images/bb_mascot/bb_map.png'"
        alt=""
        width="46"
        height="46"
      />
      <div class="charging-battery" aria-hidden="true">
        <div class="charging-battery-shell">
          <div class="charging-battery-fill"></div>
          <Zap :size="14" :stroke-width="2.4" class="charging-bolt" />
        </div>
        <span class="charging-battery-cap"></span>
      </div>
      <div class="charging-copy">
        <strong class="charging-title">{{ steps[stepIndex] }}</strong>
        <div class="charging-dots" aria-hidden="true">
          <span
            v-for="(_, i) in steps"
            :key="i"
            :class="{ active: i === stepIndex }"
          ></span>
        </div>
      </div>
    </div>

    <div
      v-if="cards > 0"
      class="charging-skeleton-grid"
      :style="{ '--skeleton-cols': cards }"
      aria-hidden="true"
    >
      <div v-for="n in cards" :key="n" class="card charging-skeleton-card">
        <div class="skeleton-row">
          <span class="skeleton-bar w-24"></span>
          <span class="skeleton-bar w-20"></span>
        </div>
        <div class="skeleton-bar w-70"></div>
        <div class="skeleton-bar w-90"></div>
        <div class="skeleton-box"></div>
        <div class="skeleton-row is-footer">
          <span class="skeleton-bar w-50"></span>
          <span class="skeleton-bar w-20"></span>
        </div>
      </div>
    </div>
  </div>
</template>
