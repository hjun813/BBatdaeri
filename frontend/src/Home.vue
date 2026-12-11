<script setup>
import { ref, computed, onMounted } from "vue";
import { useRouter } from "vue-router";
import { useApp, useAction, batteries, modes, seoulDate } from "./store";
import Options from "./Options.vue";
const s = useApp(),
  router = useRouter(),
  { busy, error, run } = useAction();
const options = ref({
    category: "MIX",
    availableMin: 180,
    budget: "",
    time: seoulDate() + "T18:30",
  }),
  open = ref(false),
  spot = ref(false);
const current = computed(() => batteries.find((x) => x[0] === s.battery));
const sample = computed(() =>
  s.catalog.places.find(
    (p) => p.region === (s.user?.workStop || "강남역") && p.category === "CAFE",
  ),
);
onMounted(() => run(() => s.loadCatalog()));
function create() {
  run(async () => {
    if (!s.user) return router.push({ path: "/login", query: { next: "/" } });
    if (!s.user.workStop) {
      s.notify("추천에 사용할 회사와 집 근처 역을 선택해 주세요.");
      return router.push("/commute");
    }
    const o = options.value;
    const d = await s.api("/plans", "POST", {
      title: "퇴근길 충전 코스",
      battery: s.battery,
      category: o.category,
      availableMin: o.availableMin,
      budget: o.budget === "" ? null : Number(o.budget),
      departure: o.time ? o.time + ":00+09:00" : null,
    });
    s.notify("퇴근길 코스를 만들었습니다.");
    router.push("/plans/" + d.plan.id);
  });
}
</script>
<template>
  <div class="home-grid">
    <section class="card hero">
      <div>
        <p>
          {{ s.user ? s.user.nickname + "님, " : "" }}오늘 하루도 고생 많았어요
          ☕
        </p>
        <h1>
          내 퇴근 배터리
          <strong :class="'level l' + s.battery"
            >{{ current[2] }} {{ s.battery }}%</strong
          >
        </h1>
        <p>
          <b>{{ current[1] }}</b
          ><br />퇴근길에 어디서 충전할까요?
        </p>
      </div>
      <img src="/images/mascot.webp" alt="가방을 들고 인사하는 빳대리" />
    </section>
    <section class="card controls">
      <RouterLink class="route-label" to="/commute"
        >현재 설정: 회사 ({{ s.user?.workStop || "강남역" }}) → 집 ({{
          s.user?.homeStop || "판교역"
        }}) <span>›</span></RouterLink
      >
      <p class="chips">
        <span>{{
          s.user?.workStop ? modes[s.user.transport] : "예시 동선"
        }}</span
        ><button class="chip" @click="open = !open" :aria-expanded="open">
          가용 시간 {{ options.availableMin / 60 }}시간 · 조건 변경 ⌄
        </button>
      </p>
      <h3>오늘 내 피로도는?</h3>
      <div class="battery-choices">
        <button
          v-for="[n, label, icon] in batteries"
          :class="{ selected: s.battery === n }"
          :aria-pressed="s.battery === n"
          @click="s.battery = n"
        >
          {{ label }} {{ icon }}
        </button>
      </div>
      <form @submit.prevent="create">
        <Options v-if="open" v-model="options" /><button
          class="primary full"
          :disabled="busy"
        >
          {{ busy ? "불러오는 중…" : "⚡ 오늘 퇴근길 코스 추천받기" }}
        </button>
      </form>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </section>
    <RouterLink class="card shortcut" to="/chat"
      ><span class="shortcut-icon">🤖</span>
      <div>
        <h2>AI 주말 코스 추천받기</h2>
        <p>AI 빳대리와 대화하며 주말 나들이 코스를 준비해요.</p>
        <em>바로가기 →</em>
      </div></RouterLink
    >
    <RouterLink class="card shortcut" to="/records"
      ><span class="shortcut-icon">📊</span>
      <div>
        <h2>월간 충전 기록 조회</h2>
        <p>이번 달 나의 퇴근길과 충전량을 돌아봐요.</p>
        <em>기록 보기 →</em>
      </div></RouterLink
    >
  </div>
  <section class="featured">
    <h2>오늘 퇴근길 직장인 추천 충전소 ☕</h2>
    <button class="card spot" @click="spot = !spot" :aria-expanded="spot">
      <img src="/images/bookshop.webp" alt="따뜻한 조명의 북카페 예시" />
      <div>
        <h3>{{ sample?.name || "독립 서점 & 북카페 쉼표" }}</h3>
        <p>{{ sample?.region || "강남역" }} 인근 · 조용한 휴식 · 북카페</p>
        <span class="tag">퇴근 후 혼자 쉬기 좋아요</span>
      </div>
      <b class="arrow">⌄</b>
    </button>
    <div v-if="spot" class="card spot-details">
      <b>{{ sample?.description || "책과 커피를 함께 즐기는 공간" }}</b>
      <p>
        예상 체류 {{ sample?.stayMin || 45 }}분 · 예상 비용
        {{ (sample?.cost || 6500).toLocaleString() }}원
      </p>
    </div>
    <p class="note">
      시범 장소와 이미지를 사용합니다. 이동시간과 비용은 시연용 추정치입니다.
    </p>
  </section>
</template>
