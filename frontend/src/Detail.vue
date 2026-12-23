<script setup>
import BookingLinks from "./BookingLinks.vue";
import { ref, computed, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  useApp,
  useAction,
  amount,
  clock,
  states,
  batteries,
  batteryByFatigue,
  modes,
  planPath,
  afterWorkInput,
  formatDuration,
} from "./store";
import Options from "./Options.vue";
import RouteMap from "./RouteMap.vue";
import {
  ArrowLeft,
  ArrowRight,
  SlidersHorizontal,
  RefreshCw,
  Clock,
  MapPin,
  Sparkles,
  Navigation,
  ExternalLink,
  Timer,
  Home as HomeIcon,
  TrainFront,
  CheckCircle2,
  Calendar,
  Star,
  Trash2,
} from "lucide-vue-next";

const s = useApp(),
  router = useRouter(),
  route = useRoute(),
  { busy, error, run } = useAction();
const id = route.params.id,
  base = planPath(id);
const departureSource =
  route.query.source === "commute" ? "commute" : "current";
const detail = ref(null),
  versions = ref([]),
  selected = ref(null);
const editing = ref(false),
  opts = ref({}),
  rating = ref(4),
  memo = ref("");
const chatText = ref(""),
  mapOpen = ref(true),
  tab = ref("ALL");
const placeDetails = ref({});
const brokenImages = ref({});

const categoryLabelMap = {
  CAFE: "카페 · 티타임",
  RESTAURANT: "식사 · 저녁",
  FOOD: "맛집 · 카페",
  CULTURE: "문화 · 전시",
  OUTDOOR: "산책 · 야외",
  ATTRACTION: "도심 명소",
  SHOPPING: "쇼핑 · 몰링",
  MOVIE: "영화",
  PERFORMANCE: "공연",
};

function markBroken(placeId) {
  brokenImages.value = { ...brokenImages.value, [placeId]: true };
}

function stepPhoto(step) {
  if (step.imageUrl && !brokenImages.value[step.placeId]) {
    return step.imageUrl;
  }
  const cat = step.category || "";
  if (cat === "CAFE") return "/images/cafe.webp";
  if (cat === "FOOD" || cat === "RESTAURANT") return "/images/food.webp";
  if (cat === "OUTDOOR") return "/images/outdoor.webp";
  if (step.name?.includes("도서관") || step.name?.includes("서점") || step.name?.includes("북")) {
    return "/images/bookshop.webp";
  }
  return "/images/culture.webp";
}

function stayMinutes(step) {
  if (step.plannedStayMinutes != null) return step.plannedStayMinutes;
  if (!step.arriveAt || !step.leaveAt) return 60;
  const diff = Math.round((Date.parse(step.leaveAt) - Date.parse(step.arriveAt)) / 60000);
  return diff > 0 ? diff : 60;
}

function curationReason(step) {
  const raw = step.recommendationReason || "";
  const isLegacy =
    !raw ||
    raw.includes("이동 부담과 체류시간을 반영한 추천입니다") ||
    raw.includes("앞 장소에서 이어서 방문할 수 있습니다");
  if (!isLegacy) return raw;
  const stay = stayMinutes(step);
  const move = Math.max(1, step.travelMinutesFromPrevious ?? 5);
  const prefix =
    step.stepNo === 1
      ? move <= 5
        ? `출발지에서 약 ${move}분 컷! `
        : `동선 이탈 없이 약 ${move}분이면 도착해요. `
      : `앞 장소에서 약 ${move}분만 이동하면 바로 이어서 들를 수 있어요. `;
  const name = step.name || "";
  if (step.category === "CAFE" || name.includes("카페")) {
    return `${prefix}${stay}분쯤 따뜻한 음료 한 잔하며 조용히 배터리를 채우기 좋은 카페예요.`;
  }
  if (step.category === "FOOD" || step.category === "RESTAURANT") {
    return `${prefix}지친 하루 끝에 든든한 한 끼로 에너지를 채우기 딱 좋은 식사 스팟이에요.`;
  }
  if (step.category === "OUTDOOR") {
    return `${prefix}선선한 바람 쐬며 약 ${stay}분 가볍게 걷기 좋아 머리가 맑아지는 산책 코스예요.`;
  }
  if (name.includes("도서관") || name.includes("서점") || name.includes("북")) {
    return `${prefix}복잡한 소음을 피해 약 ${stay}분 동안 차분히 책과 공간에 몰입하기 좋은 힐링 스팟이에요.`;
  }
  return `${prefix}약 ${stay}분 정도 부담 없이 둘러보며 일상의 리듬을 바꾸기 좋은 여가 스팟이에요.`;
}
const afterWork = computed(() => detail.value?.contextType === "AFTER_WORK");
const canRevise = computed(
  () => afterWork.value && detail.value.state !== "COMPLETED" && selected.value,
);
const shown = computed(() =>
  (selected.value?.steps ?? []).filter((step) => {
    const food = ["FOOD", "RESTAURANT", "CAFE"].includes(step.category);
    return tab.value === "ALL" || (tab.value === "FOOD" ? food : !food);
  }),
);
const tabs = { ALL: "전체 코스", FOOD: "식사만", SIGHT: "볼거리만" };
const weekday = ["", "월", "화", "수", "목", "금", "토", "일"];

function minutes(value) {
  return (
    String(Math.floor(value / 60)).padStart(2, "0") +
    ":" +
    String(value % 60).padStart(2, "0")
  );
}

async function load(planId) {
  const [updated, history] = await Promise.all([
    s.api(base),
    s.listAll(base + "/versions"),
  ]);
  detail.value = updated;
  versions.value = history;
  rating.value = updated.feedback?.satisfaction ?? 4;
  memo.value = updated.feedback?.comment ?? "";
  if (
    planId &&
    history.some((item) => item.planId === planId) &&
    updated.state !== "COMPLETED"
  ) {
    await selectVersion(planId);
  } else {
    selected.value = updated.confirmedPlan ?? updated.savedDraft?.plan ?? updated.latestPlan;
  }
}

async function selectVersion(planId) {
  selected.value = await s.api(base + "/versions/" + planId);
  tab.value = "ALL";
}

function applyRecommendation(result) {
  if (result.outcome !== "PLAN_READY" || !result.plan) {
    s.notify(
      "조건에 맞는 대체 코스가 없어요. 보고 있던 코스를 계속 확인할 수 있습니다.",
    );
    return;
  }
  return load(result.plan.planId);
}

const ratingLabels = {
  1: "다음엔 다른 곳으로",
  2: "조금 아쉬웠어요",
  3: "무난한 퇴근길",
  4: "기분 좋은 충전!",
  5: "완벽한 퇴근 코스!",
};

function openEdit() {
  const conditions = detail.value.conditions;
  const cats = conditions.categories ?? [];
  const shortBreak = selected.value?.extraBudgetMinutes != null;
  const category = shortBreak ? selected.value.steps[0].category : cats.includes("PERFORMANCE")
    ? "PERFORMANCE"
    : cats.includes("MOVIE")
      ? "MOVIE"
      : cats.length === 1
        ? cats[0]
        : "MIX";
  opts.value = {
    battery: batteryByFatigue[conditions.fatigueLevel] ?? 50,
    category: conditions.extraBudgetMinutes != null && category === "FOOD" ? "RESTAURANT" : category,
    availableMin: conditions.availableMinutes,
    extraBudgetMinutes: selected.value?.extraBudgetMinutes ?? conditions.extraBudgetMinutes,
    time: conditions.visitAt?.slice(0, 16) ?? "",
  };
  editing.value = true;
}

function edit() {
  run(async () => {
    const trip = await s.tripFor(id, departureSource);
    const input = afterWorkInput(
      trip,
      opts.value,
      opts.value.battery,
      detail.value.conditions.transport,
    );
    if (
      opts.value.category === "MIX" &&
      detail.value.conditions.categories.length > 1
    ) {
      delete input.preferredCategories;
    }
    const result = await s.api(base, "PATCH", input);
    if (opts.value.extraBudgetMinutes != null && result.outcome === "NO_MATCH") {
      s.notify("바꾼 조건에 맞는 곳이 없어요. 보고 있던 코스는 그대로예요.");
      return;
    }
    editing.value = false;
    if (!result.plan) await load(selected.value?.planId);
    await applyRecommendation(result);
  });
}

function swap(stepNo) {
  run(async () => {
    const trip = await s.tripFor(id, departureSource);
    const result = await s.api(base + "/steps/" + stepNo + "/swap", "POST", {
      basePlanId: selected.value.planId,
      ...trip,
    });
    if (result.outcome === "NO_MATCH") {
      s.notify("이 조건에서 아직 보여드리지 않은 대체 장소가 없어요.");
      return;
    }
    await applyRecommendation(result);
  });
}

function registerDraft() {
  const planId = selected.value.planId;
  run(async () => {
    await s.api(base + "/draft", "PUT", { planId });
    await load();
    s.notify("월간 충전 기록에 초안을 저장했습니다.");
  });
}

function confirmPlan() {
  run(async () => {
    await s.api(base + "/confirmation", "PUT", {
      planId: selected.value.planId,
      expectedPlanId: detail.value.confirmation?.planId ?? null,
    });
    await load();
    s.notify("이 안으로 결재(일정 확정)를 완료했습니다.");
  });
}

function complete() {
  run(async () => {
    await s.api(base + "/completion", "PUT", {
      planId: detail.value.confirmation.planId,
    });
    await load();
    s.notify("이용 완료를 기록했습니다.");
  });
}

function cancelCompletion() {
  if (!window.confirm("이용 완료를 취소하고 확정 일정으로 되돌릴까요?")) return;
  const query = new URLSearchParams({
    expectedCompletedAt: detail.value.confirmation.completedAt,
  });
  run(async () => {
    await s.api(base + "/completion?" + query, "DELETE");
    await load();
    s.notify("이용 완료를 취소했습니다.");
  });
}

function saveReview() {
  run(async () => {
    await s.api(base + "/feedback", detail.value.feedback ? "PATCH" : "PUT", {
      satisfaction: rating.value,
      comment: memo.value.trim() || null,
    });
    await load();
    s.notify("월간 기록에 후기를 반영했습니다.");
  });
}

function removeReview() {
  run(async () => {
    await s.api(base + "/feedback", "DELETE");
    await load();
  });
}

function cancelConfirmation() {
  if (!window.confirm("확정을 취소하고 이 일정을 초안으로 되돌릴까요?")) return;
  const planId = detail.value.confirmation.planId;
  run(async () => {
    const query = new URLSearchParams({ expectedPlanId: planId });
    await s.api(base + "/confirmation?" + query, "DELETE");
    await load(planId);
    s.notify("일정을 초안으로 되돌렸습니다.");
  });
}

function remove() {
  const state = detail.value.state;
  const label = state === "DRAFT"
    ? (detail.value.savedDraft ? "초안" : "추천 코스")
    : state === "CONFIRMED" ? "확정 일정" : "완료 기록";
  const reviewNotice = detail.value.feedback ? " 저장한 후기도 함께 삭제돼요." : "";
  if (!window.confirm(`이 ${label}을 삭제할까요?${reviewNotice}`)) return;
  run(async () => {
    const query = new URLSearchParams({ expectedState: state });
    await s.api(base + "?" + query, "DELETE");
    await router.replace("/records");
    s.notify("삭제했습니다.");
  });
}

function refine() {
  router.push({
    path: "/chat",
    query: {
      plan: id,
      version: selected.value.planId,
      ...(departureSource === "commute" ? { source: departureSource } : {}),
      ...(chatText.value.trim() ? { text: chatText.value.trim() } : {}),
    },
  });
}

function showPlace(step) {
  run(async () => {
    if (placeDetails.value[step.placeId])
      delete placeDetails.value[step.placeId];
    else placeDetails.value[step.placeId] = await s.api("/places/" + step.placeId);
  });
}

onMounted(() =>
  run(() =>
    load(typeof route.query.version === "string" ? route.query.version : null),
  ),
);
</script>

<template>
  <div class="detail-page">
  <RouterLink class="back" to="/records">
    <ArrowLeft :size="15" :stroke-width="2" aria-hidden="true" />
    <span>내 일정</span>
  </RouterLink>
  <p v-if="error" class="error" role="alert">
    {{ error }}
    <button type="button" v-if="!detail" @click="run(() => load())">
      다시 시도
    </button>
  </p>
  <p v-if="!detail && busy" role="status">코스를 불러오는 중…</p>
  <template v-if="detail">
    <div class="titlebar detail-titlebar">
      <div>
        <div class="detail-eyebrow-row">
          <span class="eyebrow">{{ s.user?.nickname }}님의 일정</span>
          <span class="state-badge" :class="'is-' + detail.state.toLowerCase()">
            {{ detail.state === "DRAFT" && !detail.savedDraft ? "추천 코스" : states[detail.state] }}
          </span>
        </div>
        <h1>
          {{ selected?.summary ?? (afterWork ? "퇴근길 충전 코스" : "주말 코스") }}
        </h1>
      </div>
      <div class="filter-row">
        <div v-if="selected && selected.steps.length > 1" class="segments">
          <button
            type="button"
            v-for="(label, key) in tabs"
            :key="key"
            :aria-pressed="key === tab"
            @click="tab = key"
          >
            {{ label }}
          </button>
        </div>
        <button
          type="button"
          v-if="afterWork && detail.state === 'DRAFT'"
          @click="openEdit"
        >
          <SlidersHorizontal :size="15" :stroke-width="2" aria-hidden="true" />
          <span>조건 수정</span>
        </button>
      </div>
    </div>

    <form v-if="editing" class="card editor editor-rich" @submit.prevent="edit">
      <div class="editor-head">
        <h3>추천 조건 수정</h3>
        <button type="button" class="text-btn" @click="editing = false">닫기</button>
      </div>
      <div class="opt-group">
        <span class="opt-label">피로도</span>
        <div class="opt-seg-group" role="radiogroup" aria-label="피로도">
          <button
            type="button"
            role="radio"
            v-for="[value, label] in batteries"
            :key="value"
            class="opt-seg-btn"
            :class="{ active: opts.battery === value }"
            :aria-checked="opts.battery === value"
            @click="opts.battery = value"
          >
            {{ label }}
          </button>
        </div>
      </div>
      <Options v-model="opts" />
      <div class="editor-actions">
        <button type="button" class="outline" @click="editing = false">취소</button>
        <button :disabled="busy" class="primary">조건 반영해 다시 추천</button>
      </div>
    </form>

    <div
      v-if="versions.length > 1 && detail.state !== 'COMPLETED'"
      class="versions"
    >
      <button
        type="button"
        v-for="item in versions"
        :key="item.planId"
        :aria-pressed="selected?.planId === item.planId"
        :class="{ selected: selected?.planId === item.planId }"
        :disabled="busy"
        @click="run(() => selectVersion(item.planId))"
      >
        {{ item.summary }}<span v-if="item.confirmed"> · 확정</span>
      </button>
    </div>

    <div v-if="selected" class="result-grid">
      <div class="detail-main-col">
        <!-- 여가 큐레이션 요약 스탯 바 -->
        <section class="card detail-summary-bar" aria-label="코스 요약">
          <div class="detail-stat">
            <span class="detail-stat-icon"><Timer :size="16" :stroke-width="2" /></span>
            <div>
              <small>{{ selected.extraBudgetMinutes != null ? "퇴근길에 더 쓸 시간" : "총 소요 시간" }}</small>
              <strong>{{ selected.extraBudgetMinutes != null ? `+${selected.extraBudgetMinutes}분` : formatDuration(selected.totalMinutes) }}</strong>
            </div>
          </div>
          <div class="detail-stat">
            <span class="detail-stat-icon"><HomeIcon :size="16" :stroke-width="2" /></span>
            <div>
              <small>{{ selected.estimatedHomeAt ? "예상 귀가" : "추천 스팟" }}</small>
              <strong>
                {{
                  selected.estimatedHomeAt
                    ? clock(selected.estimatedHomeAt) + " 귀가"
                    : selected.steps.length + "곳 코스"
                }}
              </strong>
            </div>
          </div>
          <div class="detail-stat">
            <span class="detail-stat-icon"><TrainFront :size="16" :stroke-width="2" /></span>
            <div>
              <small>
                {{
                  selected.estimatedCostKrw != null && selected.estimatedCostKrw >= 0
                    ? "이동 · 예상 비용"
                    : "이동 수단"
                }}
              </small>
              <strong>
                {{ modes[detail.conditions.transport] || "대중교통" }}
                <template v-if="selected.estimatedCostKrw != null && selected.estimatedCostKrw >= 0">
                  · {{ amount(selected.estimatedCostKrw) }}
                </template>
              </strong>
            </div>
          </div>
        </section>

        <p v-if="!shown.length" class="card">선택한 유형의 장소가 없습니다.</p>
        <div class="timeline detail-timeline">
          <article
            v-for="step in shown"
            :key="step.stepNo"
            class="card step-card-rich"
          >
            <span class="marker">{{ step.stepNo }}</span>

            <div class="step-rich-top">
              <div class="step-photo-wrap">
                <img
                  :src="stepPhoto(step)"
                  :alt="step.name"
                  class="step-photo"
                  loading="lazy"
                  referrerpolicy="no-referrer"
                  @error="markBroken(step.placeId)"
                />
                <span class="step-cat-badge">
                  {{ categoryLabelMap[step.category] || "여가 스팟" }}
                </span>
              </div>

              <div class="step-rich-info">
                <div class="step-time-row">
                  <span class="step-time-pill">
                    <Clock :size="12" :stroke-width="2.2" aria-hidden="true" />
                    {{ clock(step.arriveAt) }} – {{ clock(step.leaveAt) }}
                  </span>
                  <span class="step-meta-chip">약 {{ stayMinutes(step) }}분 체류</span>
                  <span class="step-meta-chip">
                    <MapPin :size="11" :stroke-width="2.1" aria-hidden="true" />
                    이동 약 {{ step.travelMinutesFromPrevious }}분
                  </span>
                </div>

                <h2>{{ step.name }}</h2>

                <div class="step-curation-box">
                  <Sparkles :size="14" :stroke-width="2.1" class="step-curation-icon" aria-hidden="true" />
                  <p>{{ curationReason(step) }}</p>
                </div>

                <ul v-if="placeDetails[step.placeId]?.hours.length" class="step-hours-list">
                  <li
                    v-for="(hours, index) in placeDetails[step.placeId].hours"
                    :key="index"
                  >
                    {{ hours.serviceDate || weekday[hours.weekday] }} ·
                    {{
                      hours.closed
                        ? "휴무"
                        : minutes(hours.startMinute) + "–" + minutes(hours.endMinute)
                    }}
                  </li>
                </ul>
                <p v-else-if="placeDetails[step.placeId]" class="step-hours-note">
                  등록된 운영시간 정보가 없어요. 방문 전 지도에서 영업 여부를 가볍게 확인해 주세요.
                </p>
              </div>
            </div>

            <div class="step-rich-footer">
              <div class="step-footer-left">
                <button
                  type="button"
                  v-if="canRevise"
                  class="step-pill-btn"
                  @click="swap(step.stepNo)"
                  :disabled="busy"
                >
                  <RefreshCw :size="13" :stroke-width="2" aria-hidden="true" />
                  <span>다른 곳으로 교체</span>
                </button>
                <button
                  type="button"
                  class="step-pill-btn"
                  @click="showPlace(step)"
                  :disabled="busy"
                >
                  <Clock :size="13" :stroke-width="2" aria-hidden="true" />
                  <span>{{ placeDetails[step.placeId] ? "운영시간 닫기" : "운영시간 확인" }}</span>
                </button>
              </div>

              <div class="step-footer-right">
                <BookingLinks :session="step.eventSession" trigger-class="step-link-btn is-primary" />
                <a
                  class="step-link-btn"
                  target="_blank"
                  rel="noopener"
                  :href="
                    'https://map.kakao.com/link/to/' +
                    encodeURIComponent(step.name) +
                    ',' +
                    step.latitude +
                    ',' +
                    step.longitude
                  "
                >
                  <Navigation :size="12" :stroke-width="2.1" />
                  <span>카카오 길찾기</span>
                </a>
                <a
                  class="step-link-btn is-muted"
                  target="_blank"
                  rel="noopener"
                  :href="
                    'https://map.naver.com/p/search/' +
                    encodeURIComponent(step.name)
                  "
                >
                  <span>네이버 지도</span>
                  <ExternalLink :size="11" :stroke-width="2" />
                </a>
              </div>
            </div>
          </article>

          <article
            v-if="selected.estimatedHomeAt"
            class="card home-return-card"
            aria-label="귀가 예상"
          >
            <span class="marker is-home" aria-hidden="true">
              <HomeIcon :size="13" :stroke-width="2.2" />
            </span>
            <div class="home-return-body">
              <div class="home-return-top">
                <strong>{{ clock(selected.estimatedHomeAt) }} 귀가 예상</strong>
                <span v-if="selected.returnTravelMinutes != null" class="step-meta-chip">
                  마지막 구간 이동 약 {{ selected.returnTravelMinutes }}분
                </span>
              </div>
              <p>오늘의 충전 코스를 마치고 집으로 돌아가는 동선이에요.</p>
            </div>
          </article>
        </div>
      </div>

      <aside class="detail-aside-col">
        <section class="card detail-route-card">
          <div class="map-head">
            <h2>추천 동선</h2>
            <button type="button" class="text-btn" @click="mapOpen = !mapOpen">
              {{ mapOpen ? "지도 닫기" : "지도 보기 ↗" }}
            </button>
          </div>
          <RouteMap v-if="mapOpen" :steps="selected.steps" />
          <ol class="route-summary-list">
            <li v-for="step in selected.steps" :key="step.stepNo">
              <span class="route-num-dot">{{ step.stepNo }}</span>
              <span class="route-stop-name">{{ step.name }}</span>
              <span class="route-stop-time">{{ clock(step.arriveAt) }}</span>
            </li>
            <li v-if="selected.estimatedHomeAt" class="is-home-row">
              <span class="route-num-dot is-home">
                <HomeIcon :size="11" :stroke-width="2.3" />
              </span>
              <span class="route-stop-name">귀가 예상</span>
              <span class="route-stop-time">{{ clock(selected.estimatedHomeAt) }}</span>
            </li>
          </ol>
          <small class="travel-label detail-travel-note">
            {{ modes[detail.conditions.transport] || "대중교통" }} 기준 이동시간 추정
            <template v-if="selected.returnTravelMinutes != null">
              · 귀가 구간 약 {{ selected.returnTravelMinutes }}분
            </template>
          </small>
        </section>

        <section v-if="canRevise" class="card assistant-card">
          <div class="assistant-head">
            <img
              class="mascot-badge is-sm"
              src="/images/bb_mascot/bb_map.png"
              alt=""
              width="46"
              height="46"
            />
            <p>마음에 드는 장소는 두고, 바꾸고 싶은 부분만 알려주세요.</p>
          </div>
          <form @submit.prevent="refine">
            <input
              v-model="chatText"
              maxlength="1000"
              aria-label="AI 코스 수정 요청"
              placeholder="AI 채팅으로 일정 수정…"
            />
            <button class="send" aria-label="채팅 열기">
              <ArrowRight :size="16" :stroke-width="2.2" />
            </button>
          </form>
        </section>

        <button
          v-if="detail.state === 'DRAFT' && selected.planId !== detail.savedDraft?.plan.planId"
          type="button"
          class="primary full draft-register-btn"
          :disabled="busy"
          @click="registerDraft"
        >
          {{ detail.savedDraft ? "이 코스로 초안 변경" : "초안으로 등록" }}
        </button>
        <button
          type="button"
          v-if="detail.state !== 'COMPLETED' && selected.planId !== detail.confirmation?.planId"
          class="primary full confirm-cta-btn"
          @click="confirmPlan"
          :disabled="busy"
        >
          <CheckCircle2 :size="16" :stroke-width="2.2" aria-hidden="true" />
          <span>{{
            detail.confirmation
              ? "이 안으로 재결재(변경)하기"
              : "이 안으로 결재(확정)하기"
          }}</span>
        </button>

        <section
          v-if="detail.state === 'CONFIRMED'"
          class="card confirmed-status-card"
          aria-label="확정된 일정"
        >
          <div class="confirmed-status-head">
            <span class="confirmed-pill">
              <CheckCircle2 :size="13" :stroke-width="2.4" aria-hidden="true" />
              <span>확정된 일정</span>
            </span>
            <RouterLink to="/records" class="confirmed-records-link">
              <Calendar :size="12" :stroke-width="2" aria-hidden="true" />
              <span>월간 기록</span>
            </RouterLink>
          </div>
          <h3 class="confirmed-status-title">{{ detail.confirmedPlan?.summary }}</h3>
          <p class="confirmed-status-desc">
            일정이 월간 충전 기록에 등록되었어요. 다녀오신 뒤 이용 완료를 눌러 후기를 남겨보세요.
          </p>
          <button
            type="button"
            class="primary full confirmed-complete-btn"
            :disabled="busy"
            @click="complete"
          >
            <CheckCircle2 :size="15" :stroke-width="2.2" aria-hidden="true" />
            <span>{{ busy ? "처리 중…" : "다녀왔어요 · 이용 완료" }}</span>
          </button>
        </section>

        <form
          v-if="detail.state === 'COMPLETED'"
          class="card feedback-card-rich"
          @submit.prevent="saveReview"
        >
          <div class="confirmed-status-head">
            <span class="confirmed-pill is-done">
              <CheckCircle2 :size="13" :stroke-width="2.4" aria-hidden="true" />
              <span>충전 완료</span>
            </span>
            <RouterLink to="/records" class="confirmed-records-link">
              <Calendar :size="12" :stroke-width="2" aria-hidden="true" />
              <span>월간 기록</span>
            </RouterLink>
          </div>
          <h3 class="confirmed-status-title">
            {{ detail.feedback ? "나의 충전 기록" : "다녀온 코스 체크인" }}
          </h3>
          <div class="star-rating-wrap">
            <div class="star-rating-row" role="radiogroup" aria-label="만족도 별점">
              <button
                type="button"
                role="radio"
                v-for="n in 5"
                :key="n"
                class="star-btn"
                :class="{ active: n <= rating }"
                :aria-checked="rating === n"
                :aria-label="n + '점'"
                @click="rating = n"
              >
                <Star
                  :size="22"
                  :stroke-width="1.9"
                  :fill="n <= rating ? '#F59E0B' : 'none'"
                />
              </button>
            </div>
            <span class="star-rating-caption">
              <strong>{{ rating }}점</strong> · {{ ratingLabels[rating] }}
            </span>
          </div>
          <input
            v-model="memo"
            maxlength="500"
            class="feedback-memo-input"
            aria-label="한 줄 후기"
            :placeholder="afterWork ? '오늘 퇴근길은 어땠나요? 한 줄 후기 (선택)' : '이번 코스는 어땠나요? 한 줄 후기 (선택)'"
          />
          <div class="feedback-actions">
            <button class="primary full" :disabled="busy">
              {{ detail.feedback ? "기록 수정하기" : "충전 기록 저장" }}
            </button>
            <button
              v-if="detail.feedback"
              class="text-btn danger feedback-del-btn"
              type="button"
              :disabled="busy"
              @click="removeReview"
            >
              <Trash2 :size="13" :stroke-width="2" aria-hidden="true" />
              <span>후기 삭제</span>
            </button>
          </div>
        </form>
      </aside>
    </div>

    <p v-else class="card">
      아직 추천 코스가 없어요.
      {{
        afterWork
          ? "조건을 바꿔 다시 찾아보세요."
          : "채팅에서 방문 조건을 알려주세요."
      }}
    </p>

    <div class="foot-actions">
      <button
        v-if="detail.state === 'CONFIRMED'"
        type="button"
        class="text-btn"
        @click="cancelConfirmation"
        :disabled="busy"
      >
        초안으로 되돌리기
      </button>
      <button
        v-else-if="detail.state === 'COMPLETED'"
        type="button"
        class="text-btn"
        @click="cancelCompletion"
        :disabled="busy"
      >
        이용 완료 취소
      </button>
      <button
        type="button"
        class="text-btn danger"
        @click="remove"
        :disabled="busy"
      >
        {{ detail.state === "DRAFT" ? (detail.savedDraft ? "초안 삭제" : "추천 삭제") : detail.state === "COMPLETED" ? "완료 기록 삭제" : "일정 삭제" }}
      </button>
    </div>
  </template>
  </div>
</template>
