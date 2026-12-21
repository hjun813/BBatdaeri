<script setup>
defineProps({
  symbol: { type: String, required: true },
  size: { type: [Number, String], default: 18 },
});
</script>

<template>
  <span
    class="toss-emoji"
    aria-hidden="true"
    :style="{ fontSize: typeof size === 'number' ? size + 'px' : size }"
    >{{ symbol }}</span
  >
</template>
