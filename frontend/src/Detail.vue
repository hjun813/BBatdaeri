<script setup>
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
} from "./store";
import Options from "./Options.vue";
import RouteMap from "./RouteMap.vue";
import {
  ArrowLeft,
  ArrowRight,
  SlidersHorizontal,
  RefreshCw,
  Wand2,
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
  mapOpen = ref(false),
  tab = ref("ALL");
const placeDetails = ref({});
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
    selected.value = updated.confirmedPlan ?? updated.latestPlan;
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

function openEdit() {
  const conditions = detail.value.conditions;
  opts.value = {
    battery: batteryByFatigue[conditions.fatigueLevel] ?? 50,
    category:
      conditions.categories.length === 1 ? conditions.categories[0] : "MIX",
    availableMin: conditions.availableMinutes,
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
    editing.value = false;
    if (!result.plan) await load(selected.value?.planId);
    await applyRecommendation(result);
  });
}

function swap(stepNo) {
  run(async () => {
    const trip = await s.tripFor(id, departureSource);
    await applyRecommendation(
      await s.api(base + "/steps/" + stepNo + "/swap", "POST", {
        basePlanId: selected.value.planId,
        ...trip,
      }),
    );
  });
}

function confirmPlan() {
  run(async () => {
    await s.api(base + "/confirmation", "PUT", {
      planId: selected.value.planId,
      expectedPlanId: detail.value.confirmation?.planId ?? null,
    });
    await load();
    s.notify("이 코스로 일정을 확정했습니다.");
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

function remove() {
  if (!window.confirm("이 추천 초안을 삭제할까요?")) return;
  run(async () => {
    await s.api(base, "DELETE");
    await router.replace("/records");
    s.notify("초안을 삭제했습니다.");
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
    <div class="titlebar">
      <div>
        <span class="eyebrow">
          {{ s.user?.nickname }}님의 일정 · {{ states[detail.state] }}
        </span>
        <h1>
          {{ selected?.summary ?? (afterWork ? "퇴근길 충전 코스" : "주말 코스") }}
        </h1>
      </div>
      <div class="filter-row">
        <div v-if="selected" class="segments">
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

    <form v-if="editing" class="card editor" @submit.prevent="edit">
      <label>
        피로도
        <select v-model.number="opts.battery">
          <option v-for="[value, label] in batteries" :key="value" :value="value">
            {{ label }}
          </option>
        </select>
      </label>
      <Options v-model="opts" />
      <button :disabled="busy" class="primary">조건 반영</button>
      <button type="button" @click="editing = false">취소</button>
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
      <div>
        <p v-if="!shown.length" class="card">선택한 유형의 장소가 없습니다.</p>
        <div class="timeline">
          <article
            v-for="step in shown"
            :key="step.stepNo"
            class="card step-card"
          >
            <span class="marker">{{ step.stepNo }}</span>
            <div>
              <span class="eyebrow">
                {{ clock(step.arriveAt) }} – {{ clock(step.leaveAt) }}
              </span>
              <h2>{{ step.name }}</h2>
              <p class="why">{{ step.recommendationReason }}</p>
              <small>이동 약 {{ step.travelMinutesFromPrevious }}분</small>
              <ul v-if="placeDetails[step.placeId]?.hours.length">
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
              <p v-else-if="placeDetails[step.placeId]" class="note">
                등록된 운영시간 정보가 없습니다.
              </p>
            </div>
            <div class="step-actions">
              <button
                type="button"
                v-if="canRevise"
                @click="swap(step.stepNo)"
                :disabled="busy"
              >
                <RefreshCw :size="13" :stroke-width="2" aria-hidden="true" />
                <span>장소 교체</span>
              </button>
              <button type="button" @click="showPlace(step)" :disabled="busy">
                운영시간
              </button>
              <a
                v-if="step.eventSession?.bookingUrl"
                class="outline"
                :href="step.eventSession.bookingUrl"
                target="_blank"
                rel="noopener"
              >
                예매처 열기 ↗
              </a>
              <a
                class="outline"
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
                카카오 길찾기 ↗
              </a>
              <a
                class="text-btn web-map"
                target="_blank"
                rel="noopener"
                :href="
                  'https://map.naver.com/p/search/' +
                  encodeURIComponent(step.name)
                "
              >
                네이버 지도 웹 ↗
              </a>
            </div>
          </article>
        </div>
        <div class="card total">
          총 {{ selected.totalMinutes }}분
          <template v-if="selected.estimatedHomeAt">
            · {{ clock(selected.estimatedHomeAt) }} 귀가 예상
          </template>
          · {{ amount(selected.estimatedCostKrw) }}
        </div>
      </div>

      <aside>
        <section class="card">
          <div class="map-head">
            <h2>추천 동선</h2>
            <button type="button" class="text-btn" @click="mapOpen = !mapOpen">
              {{ mapOpen ? "지도 닫기" : "지도 보기 ↗" }}
            </button>
          </div>
          <RouteMap v-if="mapOpen" :steps="selected.steps" />
          <ol class="route-line">
            <li v-for="step in selected.steps" :key="step.stepNo">
              <span class="route-symbol">{{ step.stepNo }}</span>
              {{ step.name }}
            </li>
          </ol>
          <small class="travel-label">
            {{ modes[detail.conditions.transport] }} 이동시간 추정
            <template v-if="selected.returnTravelMinutes != null">
              · 마지막 귀가 구간 약 {{ selected.returnTravelMinutes }}분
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
          type="button"
          v-if="canRevise && selected.planId !== detail.confirmation?.planId"
          class="primary full"
          @click="confirmPlan"
          :disabled="busy"
        >
          {{
            detail.confirmation
              ? "이 코스로 확정 변경"
              : "이 코스로 퇴근 계획 확정하기"
          }}
        </button>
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

    <section v-if="afterWork && detail.state === 'CONFIRMED'" class="card">
      <strong>확정 일정 · {{ detail.confirmedPlan?.summary }}</strong>
      <p>코스를 다녀왔다면 이용 완료를 기록하세요.</p>
      <button type="button" class="primary" :disabled="busy" @click="complete">
        이용 완료
      </button>
    </section>

    <form
      v-if="afterWork && detail.state === 'COMPLETED'"
      class="card feedback"
      @submit.prevent="saveReview"
    >
      <h2>{{ detail.feedback ? "나의 충전 기록" : "다녀온 코스 체크인" }}</h2>
      <label>
        만족도
        <select v-model.number="rating">
          <option v-for="n in 5" :key="n" :value="n">{{ n }}점</option>
        </select>
      </label>
      <label>
        한 줄 후기 (선택)
        <input v-model="memo" maxlength="500" />
      </label>
      <button class="primary" :disabled="busy">
        {{ detail.feedback ? "기록 수정" : "충전 기록 저장" }}
      </button>
      <button
        v-if="detail.feedback"
        class="text-btn danger"
        type="button"
        :disabled="busy"
        @click="removeReview"
      >
        후기 삭제
      </button>
    </form>

    <div v-if="detail.state === 'DRAFT'" class="foot-actions">
      <button
        type="button"
        class="text-btn danger"
        @click="remove"
        :disabled="busy"
      >
        초안 삭제
      </button>
    </div>
  </template>
  </div>
</template>
