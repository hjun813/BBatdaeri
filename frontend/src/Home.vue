<script setup>
import { ref, computed, nextTick, onMounted, onBeforeUnmount, watch } from "vue";
import { useRouter } from "vue-router";
import {
  useApp,
  useAction,
  batteryTone,
  clock,
  shortStation,
  formatDuration,
  lineColor,
  resolveTrip,
  afterWorkInput,
  courseLink,
} from "./store";
import Options from "./Options.vue";
import ChargingLoader from "./ChargingLoader.vue";
import ExploreMap from "./ExploreMap.vue";
import BbatteryPlayground from "./BbatteryPlayground.vue";
import {
  ChevronDown,
  ArrowRight,
  ArrowUpRight,
  SlidersHorizontal,
  MapPin,
  Clock,
  Map as MapIcon,
  List as ListIcon,
  TrainFront,
  Car,
  Footprints,
  Coffee,
  Utensils,
  Zap,
  AlertTriangle,
  RefreshCw,
  Compass,
} from "lucide-vue-next";

const s = useApp();
const router = useRouter();
const { busy, error, run } = useAction();

// Commute & after-work recommendation state
const options = ref({ category: "CAFE", extraBudgetMinutes: 30, time: "" });
const filterOpen = ref(false);
const source = ref("current");
const commute = ref(null);
const selectedTransport = ref("TRANSIT");
const result = ref(null);
const activePlanIndex = ref(0);
const resultSource = ref("current");
const resultOrigin = ref(null);
const resultHome = ref(null);
const recommending = ref(false);
const recommendationResults = ref(null);
const mobileView = ref("list"); // 'list' | 'map'
const shownPlaceIds = ref([]);
const lastConditionKey = ref("");

// Smooth battery percentage count-up/down
const displayBattery = ref(s.battery);
let rafId;
watch(
  () => s.battery,
  (target, prev) => {
    cancelAnimationFrame(rafId);
    const startVal = Number.isFinite(displayBattery.value)
      ? displayBattery.value
      : prev ?? target;
    const startTime = performance.now();
    const duration = 340;
    const step = (now) => {
      const progress = Math.min(1, (now - startTime) / duration);
      const eased = 1 - Math.pow(1 - progress, 3);
      displayBattery.value = Math.round(startVal + (target - startVal) * eased);
      if (progress < 1) rafId = requestAnimationFrame(step);
    };
    rafId = requestAnimationFrame(step);
  },
);

onBeforeUnmount(() => {
  cancelAnimationFrame(rafId);
});

const tone = computed(() => batteryTone(s.battery));
const hasCustomOptions = computed(() => !!options.value.time);

const picks = computed(() => (result.value?.options ?? []).slice(0, 3));
const activePlan = computed(() => picks.value[activePlanIndex.value] ?? null);
const shortBreakResult = computed(
  () => result.value?.conditions?.extraBudgetMinutes != null,
);
const nextBudget = computed(() => {
  const cur = result.value?.conditions?.extraBudgetMinutes;
  if (cur === 30) return 60;
  if (cur === 60) return 90;
  if (cur === 90) return 120;
  return null;
});
const directHomeLink = computed(() =>
  resultHome.value
    ? `https://map.kakao.com/link/to/${encodeURIComponent("집")},${resultHome.value.latitude},${resultHome.value.longitude}`
    : null,
);

const userTitle = computed(() =>
  s.user?.nickname ? `${s.user.nickname}님` : "대리님",
);

const restStyles = [
  { key: "CAFE", label: "조용히 앉기", icon: Coffee },
  { key: "OUTDOOR", label: "잠깐 걷기", icon: Footprints },
  { key: "RESTAURANT", label: "든든하게 먹기", icon: Utensils },
];

const extraDurations = [
  { value: 30, label: "+30분", bolt: true },
  { value: 60, label: "+60분", bolt: false },
  { value: 90, label: "+90분", bolt: false },
  { value: 120, label: "+2시간", bolt: false, multi: true },
];

const transportModes = [
  { key: "TRANSIT", label: "대중교통", icon: TrainFront },
  { key: "WALK", label: "도보", icon: Footprints },
  { key: "CAR", label: "자차", icon: Car },
];

const transportLabel = computed(
  () => transportModes.find((m) => m.key === selectedTransport.value)?.label || "대중교통",
);

const batteryStatusBadge = computed(() => {
  if (s.battery < 40) return { text: "방전", warn: true, tone: "low" };
  if (s.battery < 80) return { text: "보통", warn: false, tone: "mid" };
  return { text: "여유", warn: false, tone: "high" };
});

function stationLabel(name) {
  if (commute.value?.isPlace) return name;
  if (!name) return "";
  const clean = shortStation(name);
  return clean.endsWith("역") ? clean : clean + "역";
}

const brokenStepImages = ref({});

function markStepImageBroken(plan) {
  const key = plan?.steps?.[0]?.placeId || plan?.planId;
  if (!key) return;
  brokenStepImages.value = { ...brokenStepImages.value, [key]: true };
}

function stepImage(plan) {
  const first = plan?.steps?.[0];
  const key = first?.placeId || plan?.planId;
  if (first?.imageUrl && !brokenStepImages.value[key]) return first.imageUrl;
  const cat = first?.category || options.value.category;
  if (cat === "CAFE") return "/images/cafe.webp";
  if (cat === "FOOD" || cat === "RESTAURANT") return "/images/food.webp";
  if (cat === "OUTDOOR") return "/images/outdoor.webp";
  return "/images/culture.webp";
}

function courseTitle(plan) {
  const names = (plan?.steps ?? []).map((st) => st.name).filter(Boolean);
  if (names.length === 1) return names[0];
  if (names.length > 1) return names.join(" → ");
  return (plan?.summary || "추천 퇴근 코스").replace(/^\d+\.\s*/, "");
}

function courseReason(plan) {
  const first = plan?.steps?.[0];
  if (first?.recommendationReason) return first.recommendationReason;
  return "퇴근 동선 위에서 부담 없이 들르기 좋은 충전 스팟이에요";
}

const categoryShort = {
  CAFE: "카페",
  RESTAURANT: "식사",
  FOOD: "식사·카페",
  OUTDOOR: "산책",
  CULTURE: "전시",
  MOVIE: "영화",
  PERFORMANCE: "공연",
};

function stepCategoryLabel(plan) {
  const cat = plan?.steps?.[0]?.category || options.value.category;
  return categoryShort[cat] || "충전";
}

const loadingSteps = computed(() => {
  const routeText =
    commute.value?.workStation?.name && commute.value?.homeStation?.name
      ? `${shortStation(commute.value.workStation.name)} → ${shortStation(commute.value.homeStation.name)}`
      : "오늘의";
  const batteryStep =
    options.value.extraBudgetMinutes === 120
      ? "최대 2곳 조합 퇴근 코스를 3가지로 추리는 중입니다"
      : s.battery < 40
        ? `배터리 ${s.battery}%시라니… 역세권 최소 동선으로 추리는 중입니다`
        : s.battery >= 75
          ? `배터리 ${s.battery}%! 여유 있게 즐길 만한 곳을 고르는 중입니다`
          : `배터리 ${s.battery}%에 맞춰 부담 없는 스팟을 찾고 있습니다`;
  return [
    `${routeText} 퇴근길 지도를 펼치는 중입니다`,
    batteryStep,
    "집에 도착할 시각까지 계산하고 있어요",
  ];
});

onMounted(() => {
  if (s.user) {
    run(async () => {
      commute.value = await s.loadCommute();
      if (commute.value?.workStation) source.value = "commute";
      if (commute.value?.transport) selectedTransport.value = commute.value.transport;
    });
  }
});

watch(
  () => s.user?.userId,
  (uid) => {
    if (uid) {
      s.loadCommute()
        .then((c) => {
          commute.value = c;
          if (c?.workStation) source.value = "commute";
          if (c?.transport) selectedTransport.value = c.transport;
        })
        .catch(() => {});
    }
  },
);

function collectPlaceIds(recommendation) {
  const ids = new Set();
  for (const plan of recommendation?.options ?? []) {
    for (const step of plan?.steps ?? []) {
      if (step?.placeId) ids.add(step.placeId);
    }
  }
  return Array.from(ids);
}

function create({ excludeShown = false } = {}) {
  run(async () => {
    if (!s.user) return router.push({ path: "/login", query: { next: "/" } });
    recommending.value = true;
    try {
      if (!commute.value?.homeStation) {
        throw Error("귀가 시간을 계산할 수 있도록 집 근처 역이나 장소를 먼저 저장해 주세요.");
      }
      const departureSource = source.value;
      const chosenOptions = { ...options.value };
      const chosenTransport = selectedTransport.value;
      const stationName =
        departureSource === "commute" ? commute.value?.workStation.name : null;
      const { origin, returnTo, accuracy } = await resolveTrip(
        commute.value,
        departureSource,
      );
      if (departureSource === "current" && accuracy > 1000) {
        throw Error(
          "현재 위치 오차가 약 " +
            Math.ceil(accuracy / 1000) +
            "km예요. 위치를 다시 확인하거나 저장한 직장을 출발지로 선택해 주세요.",
        );
      }
      const trip = { origin, returnTo };
      const chosenBattery = s.battery;
      const conditionKey = JSON.stringify({
        departureSource,
        chosenOptions,
        chosenTransport,
        chosenBattery,
      });
      if (!excludeShown || conditionKey !== lastConditionKey.value) {
        shownPlaceIds.value = [];
      }
      lastConditionKey.value = conditionKey;
      const excluded = excludeShown ? [...shownPlaceIds.value] : [];
      const minCraftDelay = new Promise((resolve) => setTimeout(resolve, 1100));
      let [recommendation] = await Promise.all([
        s.api(
          "/plan-requests?optionCount=3",
          "POST",
          afterWorkInput(trip, chosenOptions, chosenBattery, chosenTransport, excluded),
        ),
        minCraftDelay,
      ]);
      if (excludeShown && excluded.length > 0 && !(recommendation?.options?.length)) {
        shownPlaceIds.value = [];
        recommendation = await s.api(
          "/plan-requests?optionCount=3",
          "POST",
          afterWorkInput(trip, chosenOptions, chosenBattery, chosenTransport, []),
        );
        if (recommendation?.options?.length) {
          s.notify("주변 후보를 모두 살펴봤어요! 처음 후보부터 다시 보여드릴게요.");
        }
      }
      const returnedIds = collectPlaceIds(recommendation);
      if (returnedIds.length) {
        shownPlaceIds.value = Array.from(new Set([...shownPlaceIds.value, ...returnedIds]));
      }
      s.rememberTrip(recommendation.requestId, trip);
      resultSource.value = departureSource;
      resultOrigin.value = { ...origin, accuracy, stationName };
      resultHome.value = returnTo;
      activePlanIndex.value = 0;
      result.value = recommendation;
    } finally {
      recommending.value = false;
    }
    await nextTick();
    recommendationResults.value?.scrollIntoView({ behavior: "smooth", block: "nearest" });
  });
}

function retryWithMoreTime() {
  if (!nextBudget.value) return;
  options.value = {
    ...options.value,
    extraBudgetMinutes: nextBudget.value,
  };
  create();
}
</script>

<template>
  <div class="mindtrip-shell bb-home-shell" :class="'mobile-' + mobileView">
    <!-- 우측 풀-블리드 퇴근 동선 지도 -->
    <div class="mindtrip-map-layer">
      <ExploreMap
        :places="[]"
        :commute="commute"
        :transport="selectedTransport"
        :active-plan="activePlan"
        :active-plan-index="activePlanIndex"
      />
    </div>

    <!-- 좌측 플로팅 빳대리 퇴근 인터랙션 패널 -->
    <section class="mindtrip-panel bb-home-panel" aria-label="빳대리 퇴근길 코스 추천">
      <div class="bb-home-scroll">
        <!-- 1. 상단 출퇴근 동선 헤더 -->
        <header class="bb-route-head">
          <div class="bb-route-head-top">
            <RouterLink to="/place-commute" class="bb-route-title">
              <template v-if="commute">
                <span
                  class="line-dot"
                  :style="{ backgroundColor: lineColor(commute.workStation.lineName) }"
                ></span>
                <span>{{ commute.isPlace ? commute.workStation.name : shortStation(commute.workStation.name) }}</span>
                <ArrowRight :size="16" :stroke-width="2.3" class="bb-route-arrow" />
                <span
                  class="line-dot"
                  :style="{ backgroundColor: lineColor(commute.homeStation.lineName) }"
                ></span>
                <span>{{ commute.isPlace ? commute.homeStation.name : shortStation(commute.homeStation.name) }}</span>
              </template>
              <template v-else>
                <span>출퇴근 동선 설정하기</span>
              </template>
              <ChevronDown :size="18" :stroke-width="2.2" class="bb-route-caret" />
            </RouterLink>

            <button
              type="button"
              class="bb-settings-btn"
              :class="{ active: filterOpen || hasCustomOptions }"
              :aria-expanded="filterOpen"
              aria-label="세부 조건 설정"
              title="출발 위치 · 이동 수단 · 출발 시각"
              @click="filterOpen = !filterOpen"
            >
              <SlidersHorizontal :size="15" :stroke-width="2" />
              <span v-if="hasCustomOptions" class="bb-settings-dot" aria-hidden="true"></span>
            </button>
          </div>
          <p class="bb-route-sub">
            <template v-if="commute">
              평소 귀가 기준 · {{ transportLabel }}
              <span v-if="source === 'current'"> · 현재 위치 출발</span>
            </template>
            <template v-else>
              회사·집 동선을 저장하면 퇴근길 우회 시간을 계산해 드려요
            </template>
          </p>
        </header>

        <!-- 접히는 세부 조건 드로어 -->
        <div class="condition-accordion" :class="{ open: filterOpen }">
          <div class="condition-accordion-inner">
            <div class="bb-advanced-box">
              <div v-if="commute" class="opt-group">
                <span class="opt-label">
                  <MapPin :size="12" :stroke-width="2.1" aria-hidden="true" />
                  <span>출발 위치</span>
                </span>
                <div class="opt-seg-group" role="radiogroup" aria-label="출발 위치">
                  <button
                    type="button"
                    role="radio"
                    class="opt-seg-btn"
                    :class="{ active: source === 'commute' }"
                    :aria-checked="source === 'commute'"
                    @click="source = 'commute'"
                  >
                    {{ commute.isPlace ? commute.workStation.name : stationLabel(commute.workStation.name) }}
                  </button>
                  <button
                    type="button"
                    role="radio"
                    class="opt-seg-btn"
                    :class="{ active: source === 'current' }"
                    :aria-checked="source === 'current'"
                    @click="source = 'current'"
                  >
                    현재 위치 (GPS)
                  </button>
                </div>
              </div>

              <div class="opt-group">
                <span class="opt-label">
                  <TrainFront :size="12" :stroke-width="2.1" aria-hidden="true" />
                  <span>이동 수단</span>
                </span>
                <div class="opt-seg-group" role="radiogroup" aria-label="이동 수단">
                  <button
                    v-for="m in transportModes"
                    :key="m.key"
                    type="button"
                    role="radio"
                    class="opt-seg-btn"
                    :class="{ active: selectedTransport === m.key }"
                    :aria-checked="selectedTransport === m.key"
                    @click="selectedTransport = m.key"
                  >
                    {{ m.label }}
                  </button>
                </div>
              </div>

              <Options v-model="options" schedule-only />
            </div>
          </div>
        </div>

        <!-- 2. 인터랙티브 빳대리 미니게임 & 배터리 설정 카드 -->
        <section class="bb-hero-card" aria-label="빳대리 상호작용 및 배터리 설정">
          <BbatteryPlayground
            v-model:battery="s.battery"
            :category="options.category"
            :user-title="userTitle"
            @approved="s.notify('칼퇴 결재가 승인되었어요!')"
            @charged="(lvl) => s.notify(`배터리가 ${lvl}%로 충전되었어요! ⚡`)"
          />

          <!-- 현재 배터리 잔량 & 슬라이더 -->
          <div class="bb-battery-block">
            <div class="bb-battery-row">
              <span class="bb-battery-title">
                현재 배터리: <strong :style="{ color: tone.color }">{{ displayBattery }}%</strong>
              </span>
              <span class="bb-status-pill" :class="'is-' + batteryStatusBadge.tone">
                <span>{{ batteryStatusBadge.text }}</span>
                <AlertTriangle v-if="batteryStatusBadge.warn" :size="12" :stroke-width="2.3" />
                <Zap v-else-if="batteryStatusBadge.tone === 'high'" :size="12" :stroke-width="2.3" />
              </span>
            </div>

            <div class="bb-slider-wrap">
              <div class="bb-slider-track">
                <div
                  class="bb-slider-fill"
                  :style="{
                    width: s.battery + '%',
                    background: tone.gradient,
                  }"
                ></div>
              </div>
              <input
                type="range"
                min="0"
                max="100"
                step="5"
                v-model.number="s.battery"
                class="bb-slider-input"
                aria-label="나의 잔량 배터리 설정"
              />
            </div>
          </div>

          <!-- 메인 코스 추천 CTA -->
          <button
            type="button"
            class="bb-cta-btn"
            :disabled="busy"
            @click="create()"
          >
            <Zap :size="16" :stroke-width="2.4" />
            <span>{{ recommending ? "퇴근 코스 찾는 중…" : "퇴근 코스 추천 받기" }}</span>
          </button>
        </section>

        <!-- 3. 어떻게 쉴까요? -->
        <section class="bb-pref-section" aria-label="쉬는 방식 선택">
          <h2 class="bb-pref-title">어떻게 쉴까요?</h2>
          <div class="bb-rest-grid" role="radiogroup" aria-label="어떻게 쉴까요?">
            <button
              v-for="item in restStyles"
              :key="item.key"
              type="button"
              role="radio"
              class="bb-rest-pill"
              :class="{ active: options.category === item.key }"
              :aria-checked="options.category === item.key"
              @click="options.category = item.key"
            >
              <component :is="item.icon" :size="15" :stroke-width="2" />
              <span>{{ item.label }}</span>
            </button>
          </div>
        </section>

        <!-- 4. 퇴근길에 더 쓸 시간 (+30분 / +60분 / +90분 / +2시간) -->
        <section class="bb-pref-section" aria-label="퇴근길에 더 쓸 시간">
          <h2 class="bb-pref-title">퇴근길에 더 쓸 시간</h2>
          <div class="bb-time-grid" role="radiogroup" aria-label="퇴근길에 더 쓸 시간">
            <button
              v-for="d in extraDurations"
              :key="d.value"
              type="button"
              role="radio"
              class="bb-time-pill"
              :class="{ active: options.extraBudgetMinutes === d.value }"
              :aria-checked="options.extraBudgetMinutes === d.value"
              @click="options.extraBudgetMinutes = d.value"
            >
              <span>{{ d.label }}</span>
              <Zap
                v-if="d.bolt && options.extraBudgetMinutes === d.value"
                :size="12"
                :stroke-width="2.4"
                class="bb-time-bolt"
              />
            </button>
          </div>
          <p class="bb-pref-hint">
            <template v-if="options.extraBudgetMinutes === 120">
              최대 2곳까지 조합된 여유로운 퇴근 코스를 추천해 드려요
            </template>
            <template v-else>
              평소 퇴근길에 더 쓸 시간 · 우회 이동 포함
            </template>
          </p>
        </section>

        <!-- 에러 알림 -->
        <p v-if="error" class="error bb-home-error" role="alert">{{ error }}</p>

        <!-- 추천 로딩 상태 -->
        <div v-if="recommending" class="bb-result-area">
          <ChargingLoader :steps="loadingSteps" :cards="2" compact />
        </div>

        <!-- 5. 추천 코스 3가지 한 번에 표시 -->
        <section
          v-else-if="result"
          ref="recommendationResults"
          class="bb-result-area"
          aria-label="추천된 퇴근 코스 목록"
        >
          <div class="bb-result-head">
            <h2>빳대리 추천 코스 {{ picks.length }}안</h2>
            <button
              type="button"
              class="bb-refresh-btn"
              :disabled="busy"
              @click="create({ excludeShown: true })"
            >
              <RefreshCw :size="13" :stroke-width="2" :class="{ spin: busy }" />
              <span>다시 추천</span>
            </button>
          </div>

          <!-- 추천 결과 없음 -->
          <div v-if="!picks.length" class="bb-empty-result">
            <p>조건에 맞는 퇴근 코스를 찾지 못했어요. 시간을 조금 늘려서 다시 찾아볼까요?</p>
            <div class="bb-empty-actions">
              <a
                v-if="directHomeLink"
                class="bb-secondary-btn"
                :href="directHomeLink"
                target="_blank"
                rel="noopener noreferrer"
              >
                오늘은 바로 귀가하기
                <ArrowUpRight :size="14" />
              </a>
              <button
                v-if="nextBudget"
                type="button"
                class="bb-primary-sub-btn"
                :disabled="busy"
                @click="retryWithMoreTime"
              >
                {{ nextBudget === 120 ? "+2시간으로 다시 보기" : `+${nextBudget}분으로 다시 보기` }}
              </button>
            </div>
          </div>

          <!-- 추천 코스 3개 동시 표시 (클릭/호버 시 지도 경로 즉시 연동) -->
          <div v-else class="bb-course-list">
            <article
              v-for="(plan, idx) in picks"
              :key="plan.planId"
              class="bb-course-card"
              :class="{ active: activePlanIndex === idx }"
              @mouseenter="activePlanIndex = idx"
              @click="activePlanIndex = idx"
            >
              <div class="bb-course-top-row">
                <div class="bb-course-badges">
                  <span class="bb-rank-badge">추천 {{ idx + 1 }}</span>
                  <span v-if="(plan.steps?.length ?? 0) >= 2" class="bb-multi-badge">
                    {{ plan.steps.length }}곳 코스
                  </span>
                </div>
                <div class="bb-course-meta-line">
                  <template v-if="shortBreakResult && plan.steps?.length">
                    <strong>{{ clock(plan.estimatedHomeAt) }} 귀가</strong>
                    <span>· {{ stepCategoryLabel(plan) }} {{ plan.steps[0].plannedStayMinutes }}분</span>
                    <span>· +{{ plan.extraTravelMinutes }}분</span>
                  </template>
                  <template v-else>
                    <strong>{{ plan.estimatedHomeAt ? clock(plan.estimatedHomeAt) + " 귀가" : "맞춤 코스" }}</strong>
                    <span>· 약 {{ formatDuration(plan.totalMinutes) }}</span>
                  </template>
                </div>
              </div>

              <div class="bb-course-body">
                <img
                  :src="stepImage(plan)"
                  :alt="courseTitle(plan)"
                  class="bb-course-thumb"
                  referrerpolicy="no-referrer"
                  @error="markStepImageBroken(plan)"
                />
                <div class="bb-course-info">
                  <h3>{{ courseTitle(plan) }}</h3>
                  <p>{{ courseReason(plan) }}</p>
                </div>
                <RouterLink
                  class="bb-go-btn"
                  :to="courseLink(result.requestId, plan.planId, resultSource)"
                  @click.stop
                >
                  <Clock :size="13" :stroke-width="2.2" />
                  <span>충전 시작</span>
                </RouterLink>
              </div>
            </article>
          </div>
        </section>

        <!-- 추천 전: 탐색으로 가볍게 연결 -->
        <div v-else class="bb-explore-nudge">
          <RouterLink to="/explore" class="bb-explore-link">
            <Compass :size="15" :stroke-width="2" />
            <span>카페·맛집·영화·공연 직접 둘러보기</span>
            <ArrowRight :size="14" :stroke-width="2" />
          </RouterLink>
        </div>
      </div>
    </section>

    <!-- 모바일 지도/패널 전환 플로팅 버튼 -->
    <button
      type="button"
      class="mobile-map-toggle"
      @click="mobileView = mobileView === 'list' ? 'map' : 'list'"
    >
      <MapIcon v-if="mobileView === 'list'" :size="16" :stroke-width="2" />
      <ListIcon v-else :size="16" :stroke-width="2" />
      <span>{{ mobileView === "list" ? "지도로 보기" : "카드로 보기" }}</span>
    </button>
  </div>
</template>

<style scoped>
.bb-home-panel {
  width: min(468px, 47%);
}

.bb-home-scroll {
  flex: 1;
  overflow-y: auto;
  padding: 20px 20px 26px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

/* 1. Route Header */
.bb-route-head {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.bb-route-head-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.bb-route-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 20px;
  font-weight: 800;
  letter-spacing: -0.03em;
  color: var(--text-primary);
  min-width: 0;
}

.bb-route-title:hover {
  color: var(--primary);
}

.bb-route-arrow,
.bb-route-caret {
  color: var(--text-muted);
  flex-shrink: 0;
}

.bb-route-sub {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--text-muted);
}

.bb-settings-btn {
  position: relative;
  width: 34px;
  height: 34px;
  padding: 0;
  border-radius: 10px;
  border: 1px solid var(--border);
  background: var(--bg);
  color: var(--text-secondary);
  flex-shrink: 0;
  cursor: pointer;
}

.bb-settings-btn:hover,
.bb-settings-btn.active {
  background: var(--accent-soft);
  border-color: rgba(15, 107, 70, 0.28);
  color: var(--primary);
}

.bb-settings-dot {
  position: absolute;
  top: 5px;
  right: 5px;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--primary);
}

.bb-advanced-box {
  padding: 14px;
  border-radius: 14px;
  background: var(--bg);
  border: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  gap: 12px;
}

/* 2. Interactive Hero Card */
.bb-hero-card {
  background: #ffffff;
  border: 1px solid var(--border);
  border-radius: 20px;
  padding: 14px;
  box-shadow: 0 6px 20px rgba(25, 31, 40, 0.05);
  display: flex;
  flex-direction: column;
  gap: 13px;
}

.bb-battery-block {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.bb-battery-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.bb-battery-title {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--text-primary);
}

.bb-battery-title strong {
  font-size: 15px;
  font-weight: 800;
  margin-left: 2px;
}

.bb-status-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 9px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 700;
}

.bb-status-pill.is-low {
  background: #fef2f2;
  color: #dc2626;
}

.bb-status-pill.is-mid {
  background: #fffbeb;
  color: #d97706;
}

.bb-status-pill.is-high {
  background: #ecfdf5;
  color: #059669;
}

.bb-slider-wrap {
  position: relative;
  height: 22px;
  display: flex;
  align-items: center;
}

.bb-slider-track {
  width: 100%;
  height: 10px;
  border-radius: 999px;
  background: #edf0ed;
  overflow: hidden;
}

.bb-slider-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 0.16s ease, background 0.25s ease;
}

.bb-slider-input {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  margin: 0;
  opacity: 0;
  cursor: pointer;
}

.bb-slider-wrap:hover .bb-slider-track {
  box-shadow: 0 0 0 3px rgba(15, 107, 70, 0.08);
}

/* Primary CTA */
.bb-cta-btn {
  width: 100%;
  height: 46px;
  border: 0;
  border-radius: 13px;
  background: linear-gradient(135deg, #22c55e 0%, #10b981 55%, #0f6b46 100%);
  color: #ffffff;
  font-size: 14.5px;
  font-weight: 800;
  letter-spacing: -0.015em;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  cursor: pointer;
  box-shadow: 0 8px 18px rgba(16, 185, 129, 0.28);
}

.bb-cta-btn:hover:not(:disabled) {
  filter: brightness(0.96);
  transform: translateY(-1px);
}

.bb-cta-btn:disabled {
  opacity: 0.65;
  cursor: wait;
}

/* 3 & 4. Simple Preferences */
.bb-pref-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.bb-pref-title {
  font-size: 14px;
  font-weight: 800;
  color: var(--text-primary);
  letter-spacing: -0.02em;
}

.bb-rest-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.bb-rest-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  height: 40px;
  padding: 0 8px;
  border-radius: 12px;
  border: 1px solid var(--border);
  background: #f5f7f6;
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 700;
  cursor: pointer;
  white-space: nowrap;
}

.bb-rest-pill:hover {
  background: #ecf2ee;
  color: var(--text-primary);
}

.bb-rest-pill.active {
  background: var(--accent-soft);
  border-color: rgba(15, 107, 70, 0.32);
  color: var(--primary);
}

.bb-time-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 7px;
}

.bb-time-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 3px;
  height: 39px;
  border-radius: 12px;
  border: 1px solid var(--border);
  background: #f5f7f6;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 700;
  cursor: pointer;
  white-space: nowrap;
}

.bb-time-pill:hover {
  background: #ecf2ee;
  color: var(--text-primary);
}

.bb-time-pill.active {
  background: var(--accent-soft);
  border-color: rgba(15, 107, 70, 0.32);
  color: var(--primary);
}

.bb-time-bolt {
  color: #f59e0b;
}

.bb-pref-hint {
  font-size: 12px;
  color: var(--text-muted);
}

.bb-home-error {
  margin: 0;
}

/* 5. Recommended 3 Courses List */
.bb-result-area {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.bb-result-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.bb-result-head h2 {
  font-size: 15px;
  font-weight: 800;
  color: var(--text-primary);
}

.bb-refresh-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 30px;
  padding: 0 10px;
  border-radius: 999px;
  border: 1px solid var(--border);
  background: #ffffff;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.bb-refresh-btn:hover {
  background: var(--surface-hover);
  color: var(--text-primary);
}

.bb-course-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.bb-course-card {
  background: #ffffff;
  border: 1.5px solid var(--border);
  border-radius: 16px;
  padding: 13px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  cursor: pointer;
  transition: border-color 0.16s ease, box-shadow 0.16s ease, background-color 0.16s ease;
}

.bb-course-card:hover {
  border-color: #c5d6cc;
}

.bb-course-card.active {
  border-color: #10b981;
  background: #f9fefb;
  box-shadow: 0 6px 18px rgba(16, 185, 129, 0.12);
}

.bb-course-top-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 6px;
}

.bb-course-badges {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.bb-rank-badge {
  padding: 2px 7px;
  border-radius: 999px;
  background: var(--accent-soft);
  color: var(--primary);
  font-size: 11px;
  font-weight: 800;
}

.bb-multi-badge {
  padding: 2px 7px;
  border-radius: 999px;
  background: #eff6ff;
  color: #1d4ed8;
  font-size: 11px;
  font-weight: 700;
}

.bb-course-meta-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  font-size: 11.5px;
  color: var(--text-secondary);
}

.bb-course-meta-line strong {
  color: var(--text-primary);
  font-weight: 800;
}

.bb-course-body {
  display: flex;
  align-items: center;
  gap: 10px;
}

.bb-course-thumb {
  width: 50px;
  height: 50px;
  border-radius: 11px;
  object-fit: cover;
  flex-shrink: 0;
  background: var(--surface-subtle);
}

.bb-course-info {
  min-width: 0;
  flex: 1;
}

.bb-course-info h3 {
  font-size: 14px;
  font-weight: 800;
  color: var(--text-primary);
  margin-bottom: 2px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.bb-course-info p {
  font-size: 12px;
  color: var(--text-muted);
  line-height: 1.38;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.bb-go-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  height: 34px;
  padding: 0 11px;
  border-radius: 10px;
  background: linear-gradient(135deg, #22c55e 0%, #10b981 100%);
  color: #ffffff;
  font-size: 12px;
  font-weight: 800;
  white-space: nowrap;
  flex-shrink: 0;
}

.bb-go-btn:hover {
  filter: brightness(0.95);
}

/* Empty Recommendation */
.bb-empty-result {
  background: var(--bg);
  border: 1px solid var(--border);
  border-radius: 16px;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.bb-empty-result p {
  font-size: 13px;
  color: var(--text-secondary);
}

.bb-empty-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.bb-secondary-btn,
.bb-primary-sub-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  height: 36px;
  padding: 0 12px;
  border-radius: 10px;
  font-size: 12.5px;
  font-weight: 700;
  cursor: pointer;
}

.bb-secondary-btn {
  border: 1px solid var(--border-strong);
  background: #ffffff;
  color: var(--text-primary);
}

.bb-primary-sub-btn {
  border: 0;
  background: var(--primary);
  color: #ffffff;
}

/* Subtle Explore Nudge */
.bb-explore-nudge {
  margin-top: auto;
  padding-top: 4px;
}

.bb-explore-link {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 12px 14px;
  border-radius: 14px;
  background: #f6f8f7;
  border: 1px solid var(--border);
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 600;
}

.bb-explore-link:hover {
  background: var(--accent-soft);
  border-color: rgba(15, 107, 70, 0.24);
  color: var(--primary);
}

.bb-explore-link span {
  flex: 1;
}

@media (max-width: 1023px) {
  .bb-home-panel {
    width: auto;
  }
}
</style>
