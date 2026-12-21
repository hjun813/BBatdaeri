<script setup>
import { categories } from "./store";
defineProps({ hideTaste: Boolean });
const model = defineModel({ required: true });
</script>
<template>
  <div class="field-grid">
    <label v-if="!hideTaste"
      >오늘의 취향<select v-model="model.category">
        <option v-for="(label, k) in categories" :key="k" :value="k">
          {{ label }}
        </option>
      </select></label
    ><label
      >가용 시간<select v-model.number="model.availableMin">
        <option v-for="n in [120, 180, 240]" :value="n">
          {{ n / 60 }}시간
        </option>
      </select></label
    ><label
      >출발 일시 · 비우면 오늘 오후 6시 또는 현재 시각 중 늦은 시각 (한국 시간)<input
        type="datetime-local"
        v-model="model.time"
    /></label>
  </div>
</template>
