<script setup>
import { ref, onMounted } from "vue";
import { useApp, useAction, amount, seoulDate } from "./store";
const s = useApp(),
  { busy, error, run } = useAction(),
  tab = ref("feed"),
  query = ref(""),
  cards = ref([]),
  places = ref({ items: [], jobs: [] }),
  local = ref([]),
  weekday = ref(0),
  stats = ref([]),
  movies = ref([]);
const lastDate = new Date(seoulDate() + "T00:00:00Z");
lastDate.setUTCDate(lastDate.getUTCDate() + 30);
const lastDay = lastDate.toISOString().slice(0, 10);
const day = ref(seoulDate()),
  source = ref("KOFA"),
  schedule = ref(null);
async function loadSessions() {
  schedule.value = null;
  schedule.value = await s.api(
    "/catalog/sessions?source=" +
      source.value +
      "&day=" +
      encodeURIComponent(day.value),
  );
}
const tabs = {
  feed: "공유 코스",
  saved: "내 스크랩",
  places: "장소·공연",
  sessions: "영화·전시 회차",
  stats: "지난주 충전소",
};
async function fetchItems() {
  const q = encodeURIComponent(query.value.trim());
  if (tab.value === "sessions") {
    await loadSessions();
    return;
  }
  if (tab.value === "places") {
    places.value = await s.api("/catalog/discover?q=" + q);
    movies.value = places.value.movies || [];
  } else if (tab.value === "stats") {
    stats.value = await s.api(
      "/feed/weekly?region=" + q + "&weekday=" + weekday.value,
    );
  } else
    cards.value = await s.api(
      "/feed/courses?saved=" + (tab.value === "saved") + "&region=" + q,
    );
}
function change(t) {
  run(async () => {
    tab.value = t;
    query.value = "";
    cards.value = [];
    await fetchItems();
  });
}
function toggle(c) {
  run(async () => {
    await s.api("/feed/courses/" + c.shareId + "/scrap", "PUT", {
      saved: !c.saved,
    });
    await fetchItems();
  });
}
function nearby() {
  run(async () => {
    await s.api("/catalog/nearby", "POST");
    await fetchItems();
    s.notify("회사 주변 장소를 확인했습니다.");
  });
}
onMounted(() => run(fetchItems));
</script>
<template>
  <div class="titlebar"><h1>충전소 둘러보기</h1></div>
  <nav class="versions explore-tabs" aria-label="둘러보기">
    <button
      v-for="(title, t) in tabs"
      :class="{ selected: tab === t }"
      :disabled="busy"
      @click="change(t)"
    >
      {{ title }}
    </button>
  </nav>
  <form
    v-if="tab !== 'stats' && tab !== 'sessions'"
    class="search-row"
    @submit.prevent="run(fetchItems)"
  >
    <input
      v-model="query"
      :aria-label="tab === 'places' ? '장소명 또는 지역' : '지역'"
      :placeholder="
        tab === 'places' ? '장소명 또는 지역 검색' : '지역으로 검색'
      "
      maxlength="40"
    /><button :disabled="busy">검색</button>
  </form>
  <p v-if="error" class="error" role="alert">{{ error }}</p>
  <p v-if="busy" role="status">불러오는 중…</p>
  <section v-if="tab === 'sessions'" class="card list-item">
    <label
      >회차 종류<select
        v-model="source"
        :disabled="busy"
        @change="run(loadSessions)"
      >
        <option value="KOFA">시네마테크KOFA 상영</option>
        <option value="MOVIEGLU">제휴 극장 상영</option>
        <option value="OCTO">전시 입장</option>
      </select></label
    >
    <label
      >관람일<input
        type="date"
        v-model="day"
        :min="seoulDate()"
        :max="lastDay"
        :disabled="busy"
        @change="run(loadSessions)"
    /></label>
    <p v-if="schedule && !schedule.configured">
      연결된 시설이 없습니다. 서버의 회차 연동 설정을 확인해 주세요.
    </p>
    <p v-else-if="schedule && !schedule.items.length">
      해당 날짜에 확인된 회차가 없습니다.
    </p>
    <article v-for="x in schedule?.items" class="list-item">
      <h2>{{ x.startTime }} · {{ x.name }}</h2>
      <p>{{ x.region }} · 예상 {{ x.duration }}분 · {{ amount(x.cost) }}</p>
      <a :href="x.bookingUrl" target="_blank" rel="noopener"
        >시설 예매 페이지 ↗</a
      >
    </article>
  </section>
  <template v-else-if="tab === 'places'"
    ><button
      v-if="places.tour"
      class="outline"
      @click="nearby"
      :disabled="busy"
    >
      회사 주변 관광정보 갱신</button
    ><button
      v-if="places.kakao"
      :disabled="busy"
      @click="run(async () => (local = await s.api('/catalog/local')))"
    >
      카카오 주변 실시간 검색
    </button>
    <p v-for="x in local">
      <a :href="x.url" target="_blank" rel="noopener"
        >{{ x.name }} · {{ x.distance }}m ↗</a
      >
    </p>
    <p class="note">한국관광공사 · 공연예술통합전산망</p>
    <p v-for="j in places.jobs" class="note">
      {{ j.source }} · {{ j.result }} ·
      {{ String(j.checkedAt).replace("T", " ") }}
    </p>
    <p v-if="!busy && !places.items.length" class="card">
      수집된 장소가 없습니다. 연동 키와 수집 상태를 확인해 주세요.
    </p>
    <article v-for="x in places.items" class="card list-item">
      <small
        >{{ x.source === "TOUR" ? "한국관광공사" : "KOPIS" }} ·
        {{ x.region }}</small
      >
      <h2>{{ x.name }}</h2>
      <p>{{ x.description }}</p>
      <p v-if="x.startDate">{{ x.startDate }} ~ {{ x.endDate }}</p>
      <small>{{ amount(x.cost) }}</small>
      <a v-if="x.bookingUrl" :href="x.bookingUrl" target="_blank" rel="noopener"
        >예매처 열기 ↗</a
      >
    </article>
    <section v-if="movies.length" class="card list-item">
      <h2>일별 영화 박스오피스</h2>
      <small>KOBIS · {{ movies[0].day }}</small>
      <p v-for="movie in movies">
        {{ movie.ranking }}위 · {{ movie.name }}
        <small v-if="movie.runtimeMin"
          >{{ movie.genre }} · {{ movie.runtimeMin }}분</small
        >
      </p>
    </section></template
  >
  <template v-else-if="tab === 'stats'"
    ><p class="note">지난 월요일부터 일요일까지 생성된 일정의 추천·방문 건수</p>
    <form class="stats-form" @submit.prevent="run(fetchItems)">
      <input
        v-model="query"
        aria-label="통계 지역"
        placeholder="지역 또는 역 이름"
      /><select
        v-model="weekday"
        aria-label="통계 요일"
        @change="run(fetchItems)"
      >
        <option :value="0">모든 요일</option>
        <option v-for="(d, i) in '월화수목금토일'" :value="i + 1">
          {{ d }}요일
        </option></select
      ><button>조회</button>
    </form>
    <p v-if="!stats.length && !busy" class="card">
      지난주 집계할 일정이 없습니다.
    </p>
    <article class="card list-item" v-for="r in stats">
      <h3>{{ r.name }}</h3>
      <p>
        {{ r.region }} · 추천 {{ r.recommended }}건 · 체크인 {{ r.visited }}건 ·
        완료율 {{ r.completionRate }}%
      </p>
    </article></template
  >
  <template v-else
    ><p v-if="!cards.length && !busy" class="card">
      {{
        tab === "saved"
          ? "스크랩한 코스가 없습니다."
          : "공개된 코스가 없습니다. 방문을 마친 일정에서 익명 공유를 켤 수 있습니다."
      }}
    </p>
    <article v-for="c in cards" :key="c.shareId" class="card list-item">
      <small>익명 코스 · {{ c.steps[0]?.region }}</small>
      <h2>{{ c.steps.map((x) => x.name).join(" → ") }}</h2>
      <ol>
        <li v-for="x in c.steps">
          {{ x.name }} · 체류 {{ x.stayMin }}분
          <small v-if="x.moveMin">이전 장소에서 {{ x.moveMin }}분</small>
        </li>
      </ol>
      <button :disabled="busy" @click="toggle(c)">
        {{ c.saved ? "스크랩 해제" : "스크랩" }}
      </button>
    </article></template
  >
</template>
