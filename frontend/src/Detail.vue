<script setup>
import { ref, computed, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  useApp,
  useAction,
  amount,
  clock,
  states,
  seoulDate,
  batteries,
} from "./store";
import Options from "./Options.vue";
import RouteMap from "./RouteMap.vue";
const s = useApp(),
  router = useRouter(),
  id = useRoute().params.id,
  base = "/plans/" + id,
  { busy, error, run } = useAction();
const detail = ref(),
  v = ref(0),
  editing = ref(false),
  opts = ref({}),
  rating = ref(4),
  memo = ref(""),
  day = ref(seoulDate()),
  chatText = ref(""),
  mapOpen = ref(false);
const p = computed(() => detail.value?.plan),
  summary = computed(() =>
    detail.value?.versions.find((x) => x.version === v.value),
  );
function load(d, version) {
  detail.value = d;
  v.value = version || d.plan.version;
  if (d.feedback) {
    rating.value = d.feedback.rating;
    memo.value = d.feedback.memo;
    day.value = d.feedback.visitDate;
  }
}
onMounted(() => run(async () => load(await s.api(base))));
function changeVersion(n) {
  run(async () => load(await s.api(base + "?version=" + n), +n));
}
function openEdit() {
  opts.value = {
    ...p.value,
    time: p.value.departure.slice(0, 16),
    budget: p.value.budget ?? "",
  };
  editing.value = true;
}
function edit() {
  run(async () => {
    const o = opts.value;
    load(
      await s.api(base, "PATCH", {
        ...o,
        budget: o.budget === "" ? null : Number(o.budget),
        departure: o.time + ":00+09:00",
      }),
    );
    editing.value = false;
    s.notify("일정 조건을 수정했습니다.");
  });
}
function swap(n) {
  run(async () => {
    load(
      await s.api(base + "/steps/" + n + "/swap", "POST", {
        expectedVersion: p.value.version,
      }),
    );
    s.notify("장소와 이후 일정을 갱신했습니다.");
  });
}
function confirmPlan() {
  run(async () => {
    load(
      await s.api(base + "/confirmation", "PUT", {
        version: v.value,
        expectedVersion: p.value.version,
      }),
    );
    s.notify("이 코스로 일정을 확정했습니다.");
  });
}
function saveReview() {
  run(async () => {
    load(
      await s.api(base + "/feedback", "PUT", {
        rating: rating.value,
        memo: memo.value,
        visitDate: day.value,
      }),
    );
    s.notify("월간 기록에 반영했습니다.");
  });
}
function remove() {
  if (window.confirm("이 일정과 연결된 충전 기록을 삭제할까요?"))
    run(async () => {
      await s.api(base, "DELETE");
      s.notify("일정을 삭제했습니다.");
      router.replace("/records");
    });
}
function refine() {
  router.push({
    path: "/chat",
    query: {
      plan: id,
      version: p.value.version,
      ...(chatText.value ? { text: chatText.value } : {}),
    },
  });
}
const link = (place) =>
  "https://map.kakao.com/link/to/" +
  encodeURIComponent(place.name) +
  "," +
  place.lat +
  "," +
  place.lng;
</script>
<template>
  <RouterLink class="back" to="/records">← 내 일정</RouterLink>
  <p v-if="error" class="error" role="alert">
    {{ error }}
    <button v-if="!detail" @click="run(async () => load(await s.api(base)))">
      다시 시도
    </button>
  </p>
  <p v-if="!detail && busy">코스를 불러오는 중…</p>
  <template v-if="detail"
    ><div class="titlebar">
      <div>
        <span class="eyebrow"
          >{{ detail.author }}님의 일정 · {{ states[p.state] }}</span
        >
        <h1>{{ p.title }} ⚡</h1>
      </div>
      <button v-if="p.state === 'DRAFT'" @click="openEdit">⚙ 조건 수정</button>
    </div>
    <form v-if="editing" class="card editor" @submit.prevent="edit">
      <label
        >일정 이름<input v-model="opts.title" required maxlength="100" /></label
      ><label
        >배터리<select v-model.number="opts.battery">
          <option v-for="[n, label] in batteries" :value="n">
            {{ n }}% · {{ label }}
          </option>
        </select></label
      ><Options v-model="opts" /><button :disabled="busy" class="primary">
        조건 반영
      </button>
      <button type="button" @click="editing = false">취소</button>
    </form>
    <div
      v-if="p.state === 'DRAFT' && detail.versions.length > 1"
      class="versions"
    >
      <button
        v-for="item in detail.versions"
        :class="{ selected: v === item.version }"
        @click="changeVersion(item.version)"
        :disabled="busy"
      >
        추천안 {{ item.version }}
      </button>
    </div>
    <div class="result-grid">
      <div>
        <div class="timeline">
          <article
            class="card step-card"
            v-for="{ step, place } in detail.steps"
            :key="place.id"
          >
            <span class="marker">{{ step.positionNo }}</span>
            <div>
              <span class="eyebrow"
                >{{ clock(p.departure, step.startMin) }} –
                {{ clock(p.departure, step.endMin) }} ·
                {{ step.positionNo }}번째 충전</span
              >
              <h2>{{ place.name }}</h2>
              <p>{{ place.description }}</p>
              <img
                class="place-thumb"
                :src="'/images/' + place.category.toLowerCase() + '.webp'"
                alt="장소 유형 예시"
              /><small
                >이동 {{ step.moveMin }}분 · 체류 {{ place.stayMin }}분 ·
                {{ amount(place.cost) }}</small
              >
            </div>
            <div class="step-actions">
              <button
                v-if="p.state === 'DRAFT' && v === p.version"
                @click="swap(step.positionNo)"
                :disabled="busy"
              >
                ⟳ 장소 교체</button
              ><a
                class="outline"
                :href="link(place)"
                target="_blank"
                rel="noopener"
                >↗ 길찾기 열기</a
              >
            </div>
          </article>
        </div>
        <div class="card total">
          총 {{ summary.totalMin }}분 <i>·</i> 귀가 예정
          {{ clock(p.departure, summary.totalMin) }} <i>·</i>
          {{ amount(summary.cost) }}
        </div>
      </div>
      <aside>
        <section class="card">
          <div class="map-head">
            <h2>추천 퇴근 동선</h2>
            <button class="text-btn" @click="mapOpen = !mapOpen">
              {{ mapOpen ? "지도 닫기" : "지도 보기 ↗" }}
            </button>
          </div>
          <RouteMap v-if="mapOpen" :detail="detail" />
          <p class="note">{{ p.workStop }} 출발 · {{ p.homeStop }} 도착</p>
          <ol class="route-line">
            <li>회사</li>
            <li v-for="{ step, place } in detail.steps">{{ place.name }}</li>
            <li>집</li>
          </ol>
          <small>마지막 귀가 구간 약 {{ summary.returnMin }}분</small>
        </section>
        <section v-if="p.state === 'DRAFT'" class="card assistant-card">
          <img src="/images/mascot.webp" alt="" />
          <p>마음에 드는 장소는 두고, 바꾸고 싶은 부분만 알려주세요.</p>
          <form @submit.prevent="refine">
            <input
              v-model="chatText"
              aria-label="AI 코스 수정 요청"
              placeholder="AI 채팅으로 일정 수정…"
            /><button aria-label="채팅 열기">➜</button>
          </form>
        </section>
        <button
          v-if="p.state === 'DRAFT'"
          class="primary full"
          @click="confirmPlan"
          :disabled="busy"
        >
          ⚡ 이 코스로 퇴근 계획 확정하기
        </button>
      </aside>
    </div>
    <form
      v-if="p.state !== 'DRAFT'"
      class="card feedback"
      @submit.prevent="saveReview"
    >
      <h2>{{ detail.feedback ? "나의 충전 기록" : "다녀온 코스 체크인" }}</h2>
      <div class="field-grid">
        <label
          >방문일<input
            type="date"
            v-model="day"
            :max="seoulDate()"
            required /></label
        ><label
          >만족도<select v-model.number="rating">
            <option v-for="n in 5" :value="n">
              {{ n }}점 · +{{ [20, 28, 35, 43, 50][n - 1] }}%
            </option>
          </select></label
        >
      </div>
      <label
        >한 줄 후기 (선택)<input
          v-model="memo"
          maxlength="240"
          placeholder="어떤 하루였나요?" /></label
      ><button class="primary" :disabled="busy">
        {{ detail.feedback ? "기록 수정" : "충전 기록 저장" }}
      </button>
    </form>
    <div class="foot-actions">
      <span>시범 장소 · 이동시간 및 비용 추정</span
      ><button class="text-btn danger" @click="remove" :disabled="busy">
        일정 삭제
      </button>
    </div></template
  >
</template>
