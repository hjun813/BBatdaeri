<script setup>
import BookingLinks from "./BookingLinks.vue";
import MovieGuide from "./MovieGuide.vue";
import { ref, onMounted } from "vue";
import { useApp, useAction, seoulDate, clock } from "./store";
import TossEmoji from "./TossEmoji.vue";
import { Clapperboard } from "lucide-vue-next";

const s = useApp(),
  { busy, error, run } = useAction();
const day = ref(seoulDate()),
  kind = ref("MOVIE"),
  items = ref([]);
const kinds = [
  { value: "MOVIE", label: "영화", emoji: "🎬" },
  { value: "PERFORMANCE", label: "공연", emoji: "🎭" },
];

const selectedDate = ref(day.value);
function selectMovieDate(date) {
  day.value = date;
  run(loadSessions);
}
async function loadSessions() {
  selectedDate.value = day.value;
  items.value = [];
  items.value = await s.api(
    "/event-sessions?" +
      new URLSearchParams({ date: day.value, kind: kind.value }),
  );
}

function change(next) {
  kind.value = next;
  run(loadSessions);
}

onMounted(() => run(loadSessions));
</script>

<template>
  <div>
    <div class="titlebar">
      <h1>영화·공연 회차</h1>
      <img
        class="mascot-badge is-md"
        src="/images/bb_mascot/bb_movie.png"
        alt="빳대리 영화 마스코트"
        width="56"
        height="56"
      />
    </div>
    <nav class="versions explore-tabs" aria-label="회차 종류">
      <button
        type="button"
        v-for="item in kinds"
        :key="item.value"
        :class="{ selected: kind === item.value }"
        :aria-pressed="kind === item.value"
        :disabled="busy"
        @click="change(item.value)"
      >
        <TossEmoji :symbol="item.emoji" :size="16" />
        <span>{{ item.label }}</span>
      </button>
    </nav>
    <form class="card list-item" @submit.prevent="run(loadSessions)">
      <label>
        관람일
        <input type="date" v-model="day" :min="seoulDate()" required />
      </label>
      <button type="submit" :disabled="busy">회차 조회</button>
    </form>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div v-else-if="busy" class="events-grid" style="margin-top: 16px">
      <div v-for="n in 3" :key="n" class="card event-skeleton" aria-hidden="true">
        <div class="event-skeleton-body">
          <div class="skeleton-bar w-70"></div>
          <div class="skeleton-bar w-50"></div>
        </div>
      </div>
    </div>
    <p v-else-if="!items.length && kind !== 'MOVIE'" class="card list-item">
      해당 날짜에 확인된 회차가 없습니다.
    </p>
    <article
      v-for="item in items"
      :key="item.session.sessionId"
      class="card list-item explore-session-card"
    >
      <img
        v-if="item.posterUrl"
        :src="item.posterUrl"
        :alt="item.title"
        class="explore-session-poster"
        loading="lazy"
        referrerpolicy="no-referrer"
      />
      <div class="explore-session-body">
        <h2>{{ clock(item.session.startsAt) }} · {{ item.title }}</h2>
        <p>{{ item.venueName }} · {{ clock(item.session.endsAt) }} 종료</p>
        <BookingLinks :session="item.session" trigger-class="text-btn" />
      </div>
    </article>
    <MovieGuide v-if="kind === 'MOVIE'" :date="selectedDate" @select="selectMovieDate" />
  </div>
</template>
