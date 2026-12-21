<script setup>
import { ref, computed, onMounted } from "vue";
import { useRouter } from "vue-router";
import { useApp, useAction, batteries, modes } from "./store";
import Options from "./Options.vue";
const s = useApp(),
  router = useRouter(),
  { busy, error, run } = useAction();
const options = ref({
    category: "MIX",
    availableMin: 180,
    budget: "",
    time: "",
  }),
  open = ref(false),
  spot = ref(false);
const current = computed(() => batteries.find((x) => x[0] === s.battery));
const sample = computed(
  () =>
    s.catalog.places.find(
      (p) =>
        p.region === (s.user?.workStop || "강남역") && p.category === "CAFE",
    ) || s.catalog.places[0],
);
const stats = ref({}),
  picked = ref(false);
onMounted(() =>
  run(async () => {
    await Promise.all([s.loadCatalog(), s.loadDefaults()]);
    if (!picked.value) s.battery = s.defaults.battery;
    if (s.user)
      stats.value = await s.api(
        "/home/summary" + (sample.value ? "?placeId=" + sample.value.id : ""),
      );
  }),
);
function create() {
  run(async () => {
    if (!s.user) return router.push({ path: "/login", query: { next: "/" } });
    if (!s.user.workStop) {
      s.notify("추천에 사용할 회사와 집 위치를 저장해 주세요.");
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
          <b>{{ current[1] }}</b><br />퇴근길에 어디서 충전할까요?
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
          s.user?.workStop
            ? [modes[s.user.transport], s.defaults.commute]
                .filter(Boolean)
                .join(" · ")
            : "예시 동선"
        }}</span><button
          class="chip"
          @click="open = !open"
          :aria-expanded="open"
        >
          가용 시간 {{ options.availableMin / 60 }}시간 · 조건 변경 ⌄
        </button>
      </p>
      <h3>오늘 내 피로도는?</h3>
      <div class="battery-choices">
        <button
          v-for="[n, label, icon] in batteries"
          :class="{ selected: s.battery === n }"
          :aria-pressed="s.battery === n"
          @click="
            picked = true;
            s.battery = n;
          "
        >
          {{ label }} {{ icon }}
        </button>
      </div>
      <div class="taste" aria-label="오늘의 취향">
        <button
          v-for="(label, k) in {
            MIX: '알아서 조합',
            FOOD: '밥·카페',
            CULTURE: '볼거리',
            OUTDOOR: '바람 쐬기',
          }"
          :key="k"
          :aria-pressed="options.category === k"
          @click="options.category = k"
        >
          {{ label }}
        </button>
      </div>
      <small v-if="s.defaults.indoorFirst" class="rain">{{
        s.defaults.forecast
      }}</small>
      <form @submit.prevent="create">
        <Options v-if="open" hide-taste v-model="options" /><button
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
        <p>주말 나들이 코스 AI 추천</p>
        <em>바로가기 →</em>
      </div></RouterLink
    >
    <RouterLink class="card shortcut" to="/records"
      ><span class="shortcut-icon">📊</span>
      <div>
        <h2>월간 충전 기록 조회</h2>
        <p>
          {{
            stats.month?.visits
              ? "이번 달 평균 충전량 +" +
                stats.month.averageCharge +
                "% · " +
                stats.month.visits +
                "회"
              : "이번 달 충전 기록을 확인하세요."
          }}
        </p>
        <em>기록 보기 →</em>
      </div></RouterLink
    >
  </div>
  <section class="featured">
    <div class="listbar">
      <h2>오늘 퇴근길 직장인 추천 충전소 ☕</h2>
      <RouterLink class="text-btn" to="/explore">충전소 둘러보기 →</RouterLink>
    </div>
    <button
      v-if="sample"
      class="card spot"
      @click="spot = !spot"
      :aria-expanded="spot"
    >
      <img
        :src="
          sample?.source === 'DEMO'
            ? '/images/bookshop.webp'
            : '/images/' + (sample?.category || 'CAFE').toLowerCase() + '.webp'
        "
        alt="장소 유형 예시 이미지"
      />
      <div>
        <h3>{{ sample?.name || "독립 서점 & 북카페 쉼표" }}</h3>
        <p>
          {{ sample?.region || "강남역" }} ·
          {{
            sample?.source === "KOPIS"
              ? "KOPIS 공연"
              : sample?.source === "TOUR"
                ? "한국관광공사"
                : sample?.source === "KAKAO"
                  ? "카카오 로컬"
                  : sample?.source === "DEMO"
                    ? "조용한 휴식 · 북카페"
                    : "관람 회차"
          }}
        </p>
        <small v-if="stats.place?.reviews" class="score"
          >★ {{ stats.place.rating }} · 공개 코스 평가
          {{ stats.place.reviews }}건</small
        ><small class="score" v-else>첫 평가를 기다리고 있어요</small>
        <span class="tag">{{
          sample?.source === "DEMO"
            ? "퇴근 후 혼자 쉬기 좋아요"
            : "수집한 장소 정보"
        }}</span>
      </div>
      <b class="arrow">⌄</b>
    </button>
    <p v-if="!sample && s.catalog.live" class="card">
      수집한 장소를 준비하고 있습니다. 충전소 둘러보기에서 수집 상태를
      확인하세요.
    </p>
    <div v-if="spot && sample" class="card spot-details">
      <b>{{ sample?.description || "책과 커피를 함께 즐기는 공간" }}</b>
      <p>
        예상 체류 {{ sample?.stayMin || 45 }}분 · 예상 비용
        {{
          sample.cost < 0 ? "확인 필요" : sample.cost.toLocaleString() + "원"
        }}
      </p>
    </div>
    <p class="note">
      장소 이미지 예시 · 실제 연동 출처와 이동시간 기준은 코스 상세에서
      확인하세요.
    </p>
  </section>
</template>
