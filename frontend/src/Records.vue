<script setup>
import { ref, computed, onMounted } from "vue";
import {
  useApp,
  useAction,
  seoulDate,
  states,
  clock,
  planPath,
  shortStation,
  formatDuration,
  batteryByFatigue,
  batteryTone,
} from "./store";
import {
  ChevronLeft,
  ChevronRight,
  Plus,
  ArrowRight,
  Clock,
  Calendar,
  Star,
} from "lucide-vue-next";

const s = useApp(),
  { busy, error, run } = useAction();

const today = seoulDate();
const month = ref(today.slice(0, 7)),
  items = ref([]),
  logs = ref([]),
  details = ref({});
const filter = ref(""),
  selected = ref("");

const weekdays = ["일", "월", "화", "수", "목", "금", "토"];

const cells = computed(() => {
  const [y, m] = month.value.split("-").map(Number);
  return [
    ...Array(new Date(y, m - 1, 1).getDay()).fill(null),
    ...Array.from(
      { length: new Date(y, m, 0).getDate() },
      (_, i) => month.value + "-" + String(i + 1).padStart(2, "0"),
    ),
  ];
});

function toSeoulYmd(iso) {
  if (!iso) return "";
  try {
    return new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(
      new Date(iso),
    );
  } catch {
    return "";
  }
}

function itemDate(p) {
  const log = logsByRequest.value.get(p.requestId);
  if (log?.visitDate) return log.visitDate;
  const visitAt = recordConditions(p)?.visitAt;
  if (visitAt) return toSeoulYmd(visitAt);
  return toSeoulYmd(p.createdAt);
}

const logsByRequest = computed(
  () => new Map(logs.value.map((log) => [log.requestId, log])),
);

const dotsByDate = computed(() => {
  const map = new Map();
  const ensure = (date) => {
    if (!map.has(date)) map.set(date, { completed: false, confirmed: false });
    return map.get(date);
  };
  for (const log of logs.value) {
    if (log.visitDate) ensure(log.visitDate).completed = true;
  }
  for (const item of items.value) {
    const date = itemDate(item);
    if (!date) continue;
    const entry = ensure(date);
    if (item.state === "COMPLETED") entry.completed = true;
    else if (item.state === "CONFIRMED") entry.confirmed = true;
  }
  return map;
});

const confirmedCount = computed(
  () => items.value.filter((p) => p.state === "CONFIRMED").length,
);

const filterTabs = computed(() => [
  {
    key: "",
    label: "확정·완료",
    count: items.value.filter((p) => p.state !== "DRAFT").length,
  },
  {
    key: "DRAFT",
    label: "초안",
    count: items.value.filter((p) => p.state === "DRAFT").length,
  },
  {
    key: "CONFIRMED",
    label: "확정",
    count: confirmedCount.value,
  },
  {
    key: "COMPLETED",
    label: "완료",
    count: items.value.filter((p) => p.state === "COMPLETED").length,
  },
]);

const filtered = computed(() =>
  items.value.filter(
    (p) =>
      (filter.value ? p.state === filter.value : p.state !== "DRAFT") &&
      (!selected.value || itemDate(p) === selected.value),
  ),
);

const average = computed(() => {
  const scores = logs.value.flatMap((log) =>
    log.feedback ? [log.feedback.satisfaction] : [],
  );
  return scores.length
    ? (scores.reduce((sum, score) => sum + score, 0) / scores.length).toFixed(
        1,
      ) + "점"
    : "-";
});

function formatVisitStamp(p) {
  const visitAt = recordConditions(p)?.visitAt;
  const iso = visitAt || p.createdAt;
  if (!iso) return "";
  const dt = new Date(iso);
  const parts = new Intl.DateTimeFormat("ko-KR", {
    timeZone: "Asia/Seoul",
    month: "2-digit",
    day: "2-digit",
    weekday: "short",
  }).formatToParts(dt);
  const mm = parts.find((x) => x.type === "month")?.value ?? "";
  const dd = parts.find((x) => x.type === "day")?.value ?? "";
  const wd = parts.find((x) => x.type === "weekday")?.value ?? "";
  const time = visitAt ? " " + clock(visitAt) : "";
  return `${mm}.${dd}(${wd})${time}`;
}

function recordConditions(p) {
  const d = details.value[p.requestId];
  return d?.savedDraft?.conditions ?? d?.conditions;
}

function recordPlan(p) {
  const d = details.value[p.requestId];
  return d?.confirmedPlan ?? d?.savedDraft?.plan ?? d?.latestPlan;
}

function cardTitle(p) {
  const plan = recordPlan(p);
  const steps = plan?.steps ?? [];
  if (steps.length) return steps.map((step) => step.name).join(" → ");
  const logSummary = logsByRequest.value.get(p.requestId)?.summary;
  if (logSummary) return logSummary;
  if (plan?.summary) return plan.summary;
  if (
    p.contextType !== "WEEKEND" &&
    s.commute?.workStation?.name &&
    s.commute?.homeStation?.name
  ) {
    return `${shortStation(s.commute.workStation.name)} → ${shortStation(s.commute.homeStation.name)} 퇴근 코스`;
  }
  return p.contextType === "WEEKEND" ? "주말 충전 코스" : "퇴근길 충전 코스";
}

function cardMeta(p) {
  const plan = recordPlan(p);
  const parts = [];
  if (plan?.totalMinutes) {
    parts.push(`약 ${formatDuration(plan.totalMinutes)}`);
  }
  const fatigue = recordConditions(p)?.fatigueLevel;
  if (fatigue && batteryByFatigue[fatigue]) {
    parts.push(`${batteryTone(batteryByFatigue[fatigue]).label} 모드`);
  }
  if (!parts.length) {
    parts.push(p.contextType === "WEEKEND" ? "AI 주말 코스" : "퇴근길 코스");
  }
  return parts.join(" · ");
}

function cardFeedback(p) {
  return (
    logsByRequest.value.get(p.requestId)?.feedback ??
    details.value[p.requestId]?.feedback ??
    null
  );
}

async function enrichDetails(list) {
  const batchSize = 20;
  for (let offset = 0; offset < list.length; offset += batchSize) {
    const targets = list.slice(offset, offset + batchSize)
      .filter((item) => !details.value[item.requestId]);
    const settled = await Promise.allSettled(
      targets.map((item) => s.api(planPath(item.requestId))),
    );
    settled.forEach((res, idx) => {
      if (res.status === "fulfilled" && res.value) {
        details.value[targets[idx].requestId] = res.value;
      }
    });
  }
}

async function load() {
  const [drafts, list, calendar] = await Promise.all([
    s.listAll("/plan-requests?state=DRAFT"),
    s.listAll("/plan-requests"),
    s.api("/calendar?month=" + month.value),
  ]);
  const dedup = new Map();
  for (const item of [...drafts, ...list]) {
    if (item.state === "DRAFT" && item.draftRegistered !== true) continue;
    dedup.set(item.requestId, item);
  }
  const sorted = Array.from(dedup.values()).sort((a, b) => {
    const priority = Number(b.state === "CONFIRMED") - Number(a.state === "CONFIRMED");
    return priority || Date.parse(b.createdAt) - Date.parse(a.createdAt);
  });
  items.value = sorted;
  logs.value = calendar.items;
  enrichDetails(sorted);
}

onMounted(() => run(load));

function move(delta) {
  run(async () => {
    const [y, m] = month.value.split("-").map(Number);
    const d = new Date(y, m - 1 + delta, 1);
    month.value =
      d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0");
    selected.value = "";
    await load();
  });
}

</script>

<template>
  <div class="records-page">
  <div class="titlebar">
    <div>
      <span class="eyebrow">나의 충전소</span>
      <h1>월간 충전 기록</h1>
    </div>
    <RouterLink class="primary records-new-btn" to="/">
      <Plus :size="15" :stroke-width="2.3" aria-hidden="true" />
      <span>새 일정 만들기</span>
    </RouterLink>
  </div>

  <p v-if="error" class="error" role="alert">
    {{ error }}
    <button type="button" @click="run(load)">다시 시도</button>
  </p>

  <div class="records-grid">
    <!-- 좌측 고정 컬럼 (w: 380px, sticky) -->
    <aside class="records-sidebar">
      <!-- 1. 월간 충전 요약 미니 카드 -->
      <section class="card records-summary-card" aria-label="월간 충전 요약">
        <div class="summary-stats">
          <div class="summary-stat">
            <span>완료한 충전</span>
            <strong>{{ logs.length }}<em>회</em></strong>
          </div>
          <div class="summary-stat">
            <span>예정된 일정</span>
            <strong>{{ confirmedCount }}<em>건</em></strong>
          </div>
          <div class="summary-stat">
            <span>평균 만족도</span>
            <strong>{{ average }}</strong>
          </div>
        </div>
      </section>

      <!-- 2. 캘린더 카드 -->
      <section class="card calendar-card">
        <div class="monthbar">
          <button
            type="button"
            aria-label="이전 달"
            @click="move(-1)"
            :disabled="busy"
          >
            <ChevronLeft :size="17" :stroke-width="2.1" />
          </button>
          <h2>{{ month.replace("-", "년 ") }}월</h2>
          <button
            type="button"
            aria-label="다음 달"
            @click="move(1)"
            :disabled="busy"
          >
            <ChevronRight :size="17" :stroke-width="2.1" />
          </button>
        </div>

        <div class="calendar">
          <b
            v-for="(d, idx) in weekdays"
            :key="d"
            :class="{ 'is-sun': idx === 0, 'is-sat': idx === 6 }"
          >
            {{ d }}
          </b>
          <template v-for="(d, i) in cells" :key="i">
            <button
              type="button"
              v-if="d"
              @click="selected = selected === d ? '' : d"
              class="cal-cell"
              :class="{
                'is-today': d === today,
                'is-selected': selected === d,
              }"
            >
              <span class="cal-num">{{ +d.slice(-2) }}</span>
              <span class="cal-dots" aria-hidden="true">
                <i v-if="dotsByDate.get(d)?.completed" class="dot is-completed"></i>
                <i v-if="dotsByDate.get(d)?.confirmed" class="dot is-confirmed"></i>
              </span>
            </button>
            <span v-else class="cal-empty"></span>
          </template>
        </div>

        <div class="cal-legend">
          <span><i class="dot is-completed"></i>완료</span>
          <span><i class="dot is-confirmed"></i>확정</span>
        </div>
      </section>
    </aside>

    <!-- 우측 내 일정 리스트 -->
    <section class="records-list-col">
      <div class="records-list-head">
        <div class="records-list-title">
          <h2>{{ selected ? selected.slice(5).replace("-", "월 ") + "일 일정" : "내 일정" }}</h2>
          <button
            v-if="selected"
            type="button"
            class="text-btn records-clear-date"
            @click="selected = ''"
          >
            전체 날짜 보기
          </button>
        </div>

        <!-- 빠른 탭 필터 -->
        <div class="filter-tabs" role="tablist" aria-label="일정 상태 필터">
          <button
            type="button"
            role="tab"
            v-for="tab in filterTabs"
            :key="tab.key"
            :aria-selected="filter === tab.key"
            :class="{ active: filter === tab.key }"
            @click="filter = tab.key"
          >
            <span>{{ tab.label }}</span>
            <small>{{ tab.count }}</small>
          </button>
        </div>
      </div>

      <div v-if="filtered.length" class="record-list">
        <article
          v-for="p in filtered"
          :key="p.requestId"
          class="card record-card"
        >
          <!-- 상단 행: 상태 뱃지 + 예정 일시 -->
          <div class="record-card-top">
            <div class="record-card-top-left">
              <span class="state-badge" :class="'is-' + p.state.toLowerCase()">
                {{ states[p.state] }}
              </span>
              <span class="record-stamp">
                <Calendar :size="12" :stroke-width="2" aria-hidden="true" />
                {{ formatVisitStamp(p) }}
              </span>
            </div>
          </div>

          <!-- 중단 본문: 코스 제목 + 소요시간/피로도 메타 -->
          <RouterLink class="record-card-body" :to="'/plans/' + p.requestId">
            <h3>{{ cardTitle(p) }}</h3>
            <p class="record-card-meta">
              <Clock :size="13" :stroke-width="2" aria-hidden="true" />
              <span>{{ cardMeta(p) }}</span>
              <span v-if="cardFeedback(p)" class="record-rating">
                <Star :size="12" :stroke-width="2.2" aria-hidden="true" />
                {{ cardFeedback(p).satisfaction }}점
              </span>
            </p>
          </RouterLink>

          <!-- 하단 액션 -->
          <div class="record-card-actions">
            <RouterLink class="record-detail-link" :to="'/plans/' + p.requestId">
              <span>상세 보기</span>
              <ArrowRight :size="14" :stroke-width="2.2" aria-hidden="true" />
            </RouterLink>
          </div>
        </article>
      </div>

      <div v-else-if="!busy" class="card records-empty">
        <h3>
          {{
            filter === "DRAFT"
              ? (selected ? "선택한 날짜에 초안이 없어요." : "등록한 초안이 아직 없어요.")
              : (selected ? "선택한 날짜에 확정된 일정이 없어요." : "확정된 일정이 아직 없어요.")
          }}
        </h3>
        <p v-if="filter === 'DRAFT'">추천 코스 상세보기에서 초안으로 등록할 수 있어요.</p>
        <p v-else>홈에서 퇴근 코스를 추천받고 마음에 드는 코스를 확정해 보세요.</p>
        <RouterLink to="/" class="text-btn">
          홈으로 이동
          <ArrowRight :size="14" :stroke-width="2.2" aria-hidden="true" />
        </RouterLink>
      </div>
    </section>
  </div>
  </div>
</template>
