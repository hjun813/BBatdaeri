<script setup>
import { computed, onMounted, ref, watch } from "vue";
import { useApp } from "./store";
import BookingLinks from "./BookingLinks.vue";
import EventListCard from "./EventListCard.vue";
import { loadMovieGuide } from "./movieGuide";

const props = defineProps({ date: String });
defineEmits(["select"]);
const app = useApp();
const guide = ref(null);
const posters = ref({});
const shows = computed(() => guide.value?.screenings.filter(s => s.date === props.date) || []);
const next = computed(() => guide.value?.screenings.find(s => s.date > props.date));
const schedule = "https://www.koreafilm.or.kr/cinematheque/schedule";
const kofaBooking = { bookingLinks: [{ name: "KOFA 시간표·예매", url: schedule }] };

watch(shows, async (screenings, _, onCleanup) => {
  posters.value = {};
  if (!screenings.length) return;

  let current = true;
  onCleanup(() => { current = false; });
  try {
    const query = new URLSearchParams({ date: props.date });
    const images = await app.api(`/movie-guide?${query}`);
    if (current) posters.value = images;
  } catch {
    // Screenings remain usable if the poster lookup fails.
  }
});

onMounted(async () => {
  guide.value = await loadMovieGuide(app.api);
});
</script>

<template>
  <section class="guide mt-section">
    <p v-if="!guide" role="status">영화 정보를 불러오는 중이에요.</p>
    <template v-else>
      <template v-if="date">
        <div class="mt-section-head">
          <h2>시네마테크KOFA · 서울 상암</h2>
          <a class="text-btn" :href="schedule" target="_blank" rel="noopener">시간표·예매 ↗</a>
        </div>
        <div v-if="!shows.length" class="card list-item">
          <p>{{ guide.screenings.length ? "선택한 날짜에 확인된 KOFA 회차가 없어요." : "KOFA 시간표를 불러오지 못했어요." }}</p>
          <button v-if="next" class="text-btn" @click="$emit('select', next.date)">
            다음 상영일 {{ next.date }} 보기 →
          </button>
        </div>
        <EventListCard
          v-for="show in shows"
          :key="show.time + show.room + show.url"
          :title="`${show.time} · ${show.title}`"
          :poster-url="posters[show.url]"
          :session="kofaBooking"
        >
          {{ show.room }} · <a :href="show.url" target="_blank" rel="noopener">영화 정보 ↗</a>
        </EventListCard>
      </template>
      <div class="mt-section-head">
        <h2>메가박스 박스오피스</h2>
        <a class="text-btn" href="https://www.megabox.co.kr/booking" target="_blank" rel="noopener">전체 예매 ↗</a>
      </div>
      <p v-if="guide.savedAt">
        실시간 순위를 불러오지 못해 {{ new Date(guide.savedAt).toLocaleDateString("ko-KR", { timeZone: "Asia/Seoul" }) }} 기준 순위를 표시합니다.
      </p>
      <p v-if="!guide.films.length">영화 순위를 불러오지 못했어요.</p>
      <template v-else-if="date">
        <EventListCard
          v-for="(film, i) in guide.films"
          :key="film.url"
          :title="`${i + 1}. ${film.title}`"
          :poster-url="film.posterUrl"
          :session="{ bookingLinks: [{ name: '메가박스 영화 상세·예매', url: film.url }] }"
        />
      </template>
      <div v-else class="films">
        <article v-for="(film, i) in guide.films" :key="film.url">
          <a :href="film.url" target="_blank" rel="noopener">
            <img :src="film.posterUrl" alt="" loading="lazy" referrerpolicy="no-referrer" />
            <strong>{{ i + 1 }}. {{ film.title }}</strong>
          </a>
          <BookingLinks trigger-class="text-btn" :session="{ bookingLinks: [{ name: '메가박스 영화 상세·예매', url: film.url }] }" />
        </article>
      </div>
    </template>
  </section>
</template>

<style scoped>
.guide .mt-section-head { margin: 24px 0 14px; display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; }
.guide .mt-section-head h2 { font-size: 18px; }
.films { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 16px; }
.films img { display: block; width: 100%; aspect-ratio: 2/2.86; object-fit: cover; border-radius: 14px; margin-bottom: 10px; }
.films strong { display: block; font-size: 15px; overflow-wrap: anywhere; }
.guide .list-item p { margin: 6px 0; }
@media (max-width: 680px) { .films { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
