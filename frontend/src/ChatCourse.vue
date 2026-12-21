<script setup>
import { ref, onMounted } from "vue";
import {
  useApp,
  useAction,
  clock,
  planPath,
  courseLink,
  formatDuration,
} from "./store";
import {
  Clock,
  MapPin,
  BookmarkCheck,
  BookmarkPlus,
  ArrowRight,
} from "lucide-vue-next";

const props = defineProps({
  id: { type: String, required: true },
  version: { type: String, required: true },
  source: String,
});
const emit = defineEmits(["loaded"]);

const s = useApp(),
  plan = ref(null),
  saved = ref(false),
  { busy, error, run } = useAction();

onMounted(() =>
  run(async () => {
    const [planData, detail] = await Promise.all([
      s.api(planPath(props.id) + "/versions/" + props.version),
      s.api(planPath(props.id)).catch(() => null),
    ]);
    plan.value = planData;
    saved.value = detail?.confirmation?.planId === props.version;
    if (planData?.steps?.length) {
      emit("loaded", {
        requestId: props.id,
        stepCount: planData.steps.length,
        plan: planData,
        saved: saved.value,
      });
    }
  }),
);

function saveToRecords() {
  if (saved.value) return;
  run(async () => {
    const detail = await s.api(planPath(props.id)).catch(() => null);
    await s.api(planPath(props.id) + "/confirmation", "PUT", {
      planId: props.version,
      expectedPlanId: detail?.confirmation?.planId ?? null,
    });
    saved.value = true;
    s.notify("이 안으로 결재 완료! 월간 충전 기록에 저장했습니다.");
  });
}
</script>

<template>
  <section class="chat-course-card">
    <p v-if="busy && !plan" class="chat-course-loading" role="status">
      추천 코스를 불러오는 중…
    </p>
    <template v-if="plan">
      <div class="chat-course-head">
        <h3>{{ plan.summary }}</h3>
        <div class="chat-course-pills">
          <span class="chat-course-pill">
            <Clock :size="12" :stroke-width="2.2" aria-hidden="true" />
            약 {{ formatDuration(plan.totalMinutes) }}
          </span>
          <span class="chat-course-pill is-soft">
            <MapPin :size="12" :stroke-width="2.2" aria-hidden="true" />
            {{ plan.steps?.length ?? 0 }}곳
          </span>
        </div>
      </div>

      <ol class="chat-timeline">
        <li v-for="step in plan.steps" :key="step.stepNo">
          <span class="chat-timeline-time">{{ clock(step.arriveAt) }}</span>
          <span class="chat-timeline-dot" aria-hidden="true"></span>
          <div class="chat-timeline-body">
            <strong>{{ step.name }}</strong>
            <span v-if="step.recommendationReason">
              {{ step.recommendationReason }}
            </span>
          </div>
        </li>
      </ol>

      <div class="chat-course-actions">
        <button
          type="button"
          class="chat-save-btn"
          :class="{ saved }"
          :disabled="busy || saved"
          @click="saveToRecords"
        >
          <BookmarkCheck v-if="saved" :size="14" :stroke-width="2.2" aria-hidden="true" />
          <BookmarkPlus v-else :size="14" :stroke-width="2.2" aria-hidden="true" />
          <span>{{ saved ? "결재 완료 (기록 저장됨)" : "이 안으로 결재(기록 저장)" }}</span>
        </button>
        <RouterLink class="chat-detail-link" :to="courseLink(id, version, source)">
          <span>상세 보기</span>
          <ArrowRight :size="14" :stroke-width="2.2" aria-hidden="true" />
        </RouterLink>
      </div>
    </template>
    <small v-if="error" class="chat-course-err">{{ error }}</small>
  </section>
</template>
