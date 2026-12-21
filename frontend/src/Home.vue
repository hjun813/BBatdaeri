<script setup>
import { ref, computed } from "vue";
import { useRouter } from "vue-router";
import { useApp, useAction, batteries, clock } from "./store";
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
  result = ref(null),
  confirmedPlanId = ref(null);
const current = computed(() => batteries.find((x) => x[0] === s.battery));
const picks = computed(() => result.value?.options ?? []);
const displayedPlans = computed(() => confirmedPlanId.value
  ? picks.value.filter((plan) => plan.planId === confirmedPlanId.value)
  : picks.value);

function currentLocation() {
  if (!window.isSecureContext || !navigator.geolocation) {
    throw Error("현재 위치는 HTTPS 또는 localhost에서 사용할 수 있어요.");
  }
  return new Promise((resolve, reject) => {
    navigator.geolocation.getCurrentPosition(
      ({ coords: { latitude, longitude } }) => resolve({ latitude, longitude }),
      ({ code }) => reject(Error(code === 1
        ? "브라우저에서 위치 접근을 허용한 뒤 다시 시도해 주세요."
        : "현재 위치를 확인하지 못했어요. 위치 서비스를 확인한 뒤 다시 시도해 주세요.")),
      { timeout: 10000 },
    );
  });
}

function create() {
  run(async () => {
    if (!s.user) return router.push({ path: "/login", query: { next: "/" } });
    const origin = await currentLocation();
    const commute = await s.api("/users/me/commute").catch((failure) => {
      if (failure.status !== 404) throw failure;
      return null;
    });
    const home = commute?.homeStation;
    const o = options.value;
    const recommendation = await s.api("/plan-requests?optionCount=3", "POST", {
      contextType: "AFTER_WORK",
      fatigueLevel: { 20: "HIGH", 50: "MEDIUM", 90: "LOW" }[s.battery],
      origin,
      returnTo: home ? { latitude: home.latitude, longitude: home.longitude } : null,
      transport: commute?.transport ?? "WALK",
      availableMinutes: o.availableMin,
      budgetLimitKrw: o.budget === "" ? null : Number(o.budget),
      visitAt: o.time ? o.time + ":00+09:00" : null,
      preferredCategories: o.category === "MIX" ? [] : [o.category],
    }, { "Idempotency-Key": crypto.randomUUID() });
    result.value = recommendation;
    confirmedPlanId.value = null;
  });
}

function choose(planId) {
  run(async () => {
    const { confirmation } = await s.api(
      `/plan-requests/${result.value.requestId}/confirmation`,
      "PUT",
      { planId, expectedPlanId: null },
    );
    confirmedPlanId.value = confirmation.planId;
    s.notify("선택한 코스를 확정했어요.");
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
      <p class="route-label">현재 위치에서 출발</p>
      <p class="chips">
        <button class="chip" @click="open = !open" :aria-expanded="open">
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
      <p v-if="error && !result" class="error" role="alert">{{ error }}</p>
    </section>
    <section v-if="result" class="card recommendations" aria-labelledby="recommendation-title">
      <h2 id="recommendation-title">{{ confirmedPlanId ? "확정한 코스" : "내 주변 추천 코스" }}</h2>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <p v-if="!picks.length" role="status">조건에 맞는 코스가 없어요. 활동이나 가용 시간을 바꿔 다시 찾아보세요.</p>
      <div v-else class="recommendation-grid">
        <article v-for="plan in displayedPlans" :key="plan.planId" class="recommendation-option">
          <h3>{{ plan.summary }}</h3>
          <p>약 {{ plan.totalMinutes }}분<span v-if="plan.estimatedHomeAt"> · {{ clock(plan.estimatedHomeAt) }} 귀가 예상</span></p>
          <ol>
            <li v-for="step in plan.steps" :key="step.stepNo">
              {{ step.name }} <span>· {{ clock(step.arriveAt) }} 도착 예상</span>
            </li>
          </ol>
          <button v-if="!confirmedPlanId" class="primary full" :disabled="busy" @click="choose(plan.planId)">
            이 코스로 확정
          </button>
        </article>
      </div>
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
</template>

<style scoped>
.recommendations { grid-column: 1 / -1; }
.recommendation-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 15rem), 1fr));
  gap: 1rem;
}
.recommendation-option {
  display: flex;
  flex-direction: column;
  border: 1px solid #ddd7cd;
  border-radius: 1rem;
  padding: 1rem;
}
.recommendation-option ol { padding-left: 1.25rem; }
.recommendation-option li span { font-size: 0.875rem; }
.recommendation-option button { margin-top: auto; }
</style>
