<script setup>
import { categories } from "./store";
const model = defineModel({ required: true });
</script>
<template>
  <div class="field-grid">
    <label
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
      >예산 상한 (선택)<input
        type="number"
        min="0"
        max="2147483647"
        v-model="model.budget"
        placeholder="제한 없음 · 원" /></label
    ><label
      >출발 일시 (한국 시간)<input type="datetime-local" v-model="model.time"
    /></label>
  </div>
</template>
