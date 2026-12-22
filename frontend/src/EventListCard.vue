<script setup>
import BookingLinks from "./BookingLinks.vue";

defineProps({
  title: { type: String, required: true },
  posterUrl: String,
  session: Object,
});
</script>

<template>
  <article class="card list-item explore-session-card">
    <img
      v-if="posterUrl"
      :src="posterUrl"
      alt=""
      class="explore-session-poster"
      loading="lazy"
      referrerpolicy="no-referrer"
    />
    <div class="explore-session-body">
      <h2>{{ title }}</h2>
      <p v-if="$slots.default"><slot /></p>
      <BookingLinks :session="session" trigger-class="text-btn" />
    </div>
  </article>
</template>
