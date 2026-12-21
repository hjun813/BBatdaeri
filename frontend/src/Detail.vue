<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from "vue";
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
  route = useRoute(),
  id = route.params.id,
  base = "/plans/" + id,
  { busy, error, run } = useAction();
const visible = ref(false);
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
const tab = ref("ALL"),
  now = ref(Date.now());
const timer = setInterval(() => (now.value = Date.now()), 15000);
onBeforeUnmount(() => clearInterval(timer));
const readyToVisit = computed(
  () =>
    detail.value &&
    now.value >=
      Date.parse(p.value.departure) +
        detail.value.steps.at(-1).step.endMin * 60000,
);
const shown = computed(() =>
  detail.value?.steps.filter(
    (x) =>
      tab.value === "ALL" ||
      (tab.value === "FOOD"
        ? ["FOOD", "CAFE"].includes(x.place.category)
        : ["CULTURE", "OUTDOOR"].includes(x.place.category)),
  ),
);
function naver(place) {
  const mode = { WALK: "walk", CAR: "car", TRANSIT: "public" }[
    p.value.transport
  ];
  return (
    "nmap://route/" +
    mode +
    "?dlat=" +
    place.lat +
    "&dlng=" +
    place.lng +
    "&dname=" +
    encodeURIComponent(place.name) +
    "&appname=" +
    encodeURIComponent(location.origin)
  );
}
function load(d, version) {
  tab.value = "ALL";
  detail.value = d;
  v.value = version || d.plan.version;
  if (d.feedback) {
    rating.value = d.feedback.rating;
    memo.value = d.feedback.memo;
    day.value = d.feedback.visitDate;
  }
}
onMounted(() =>
  run(async () => {
    const initial = await s.api(base);
    const selected = Number(route.query.version);
    if (
      selected &&
      initial.plan.state === "DRAFT" &&
      initial.versions.some((item) => item.version === selected)
    )
      load(await s.api(base + "?version=" + selected), selected);
    else load(initial);
    visible.value = (await s.api(base + "/visibility")).visible;
  }),
);
function share() {
  run(async () => {
    visible.value = (
      await s.api(base + "/visibility", "PUT", { visible: !visible.value })
    ).visible;
    s.notify(
      visible.value ? "코스를 익명으로 공유했습니다." : "공유를 해제했습니다.",
    );
  });
}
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
        <h1>
          {{
            p.title === "퇴근길 충전 코스"
              ? { 20: "방전 직전!", 50: "조금 지친", 90: "가뿐한" }[p.battery] +
                " " +
                detail.author +
                "님을 위한 "
              : ""
          }}{{ p.title }} ⚡
        </h1>
      </div>
      <div class="filter-row">
        <div class="segments">
          <button
            v-for="(label, k) in {
              ALL: '전체 코스',
              FOOD: '식사만',
              SIGHT: '볼거리만',
            }"
            :aria-pressed="k === tab"
            @click="tab = k"
          >
            {{ label }}
          </button>
        </div>
        <button v-if="p.state === 'DRAFT'" @click="openEdit">
          ⚙ 조건 수정
        </button>
      </div>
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
    <p class="notice-line" v-if="detail.routeInfo.method === 'FALLBACK'">
      AI 제안 대신 조건을 확인한 대안을 보여 드려요.
    </p>
    <p class="notice-line" v-if="p.battery === 90 && detail.steps.length === 1">
      한 곳에 머무르는 대안입니다. 시간과 이동 조건을 확인해 주세요.
    </p>
    <p class="notice-line" v-if="tab !== 'ALL'">
      선택한 유형만 표시합니다. 합계와 확정은 전체 코스 기준입니다.
    </p>
    <div class="result-grid">
      <div>
        <p class="card" v-if="!shown.length">
          이 유형의 장소가 없습니다. 다른 탭을 선택해 주세요.
        </p>
        <div class="timeline">
          <article
            class="card step-card"
            v-for="{ step, place, reason } in shown"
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
              <p class="why" v-if="reason">{{ reason }}</p>
              <small>{{
                {
                  KAKAO: "카카오 로컬",
                  KOFA: "한국영상자료원",
                  MOVIEGLU: "MovieGlu 영화 상영 회차",
                  OCTO: "OCTO 전시 입장 회차",
                  TOUR: "한국관광공사",
                  KOPIS: "공연예술통합전산망",
                  DEMO: "시범 장소",
                }[place.source]
              }}</small>
              <img
                class="place-thumb"
                :src="'/images/' + place.category.toLowerCase() + '.webp'"
                alt="장소 유형 예시"
              /><small
                >이동 {{ step.moveMin }}분 · 체류
                {{ step.endMin - step.startMin }}분 ·
                {{ amount(place.cost) }}</small
              >
            </div>
            <div class="step-actions">
              <a
                v-if="place.bookingUrl"
                class="outline"
                :href="place.bookingUrl"
                target="_blank"
                rel="noopener"
                >예매처 열기 ↗</a
              >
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
                >↗ 카카오 길찾기</a
              >
              <a class="outline" :href="naver(place)">네이버 지도 앱</a>
              <a
                class="text-btn web-map"
                target="_blank"
                rel="noopener"
                :href="
                  'https://map.naver.com/p/search/' +
                  encodeURIComponent(place.name)
                "
                >네이버 지도 웹 ↗</a
              >
            </div>
          </article>
        </div>
        <div class="card total">
          총 {{ summary.totalMin }}분 <i>·</i> 귀가 예정
          {{ clock(p.departure, summary.totalMin) }} <i>·</i>
          {{ amount(summary.cost) }}
          <b class="boost" :title="detail.routeInfo.chargeSource"
            >예상 충전량 +{{ detail.routeInfo.expectedCharge }}%</b
          >
          <small
            v-if="
              detail.routeInfo.provider === 'ESTIMATE' && p.transport !== 'WALK'
            "
            >교통비 미포함</small
          >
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
            <li>
              <span class="route-symbol" title="출발">▥</span>{{ p.workStop }}
            </li>
            <li v-for="{ step, place } in detail.steps">
              <span class="route-symbol">{{ step.positionNo }}</span
              >{{ place.name }}
            </li>
            <li>
              <span class="route-symbol" title="도착">⌂</span>{{ p.homeStop }}
            </li>
          </ol>
          <small class="travel-label"
            ><svg
              viewBox="0 0 24 24"
              width="16"
              height="16"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path
                v-if="p.transport === 'WALK'"
                d="M13 4a1.5 1.5 0 1 0 3 0 1.5 1.5 0 1 0-3 0M6 13l1-4 5-2 3 4 4 1M12 8l-2 6 5 2 1 6M10 14l-2 5-4 2"
              />
              <path
                v-else-if="p.transport === 'CAR'"
                d="M3 12l3-7h12l3 7v6H3zM3 12h18M6 15h2m8 0h2M5 18v2m14-2v2"
              />
              <path
                v-else
                d="M6 3h12q2 0 2 3v10q0 2-2 2H6q-2 0-2-2V6q0-3 2-3M4 11h16M8 14h1m6 0h1M8 18l-3 3m11-3 3 3"
              /></svg
            >{{
              { WALK: "도보", CAR: "자차", TRANSIT: "대중교통" }[p.transport]
            }}
            · 마지막 귀가 구간 약 {{ summary.returnMin }}분</small
          >
        </section>
        <section
          v-if="p.state === 'DRAFT' && v === p.version"
          class="card assistant-card"
        >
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
    <section class="card" v-if="p.state !== 'DRAFT' && !readyToVisit">
      <strong>일정을 확정했어요.</strong>
      <p>마지막 장소의 방문이 끝나면 체크인을 할 수 있습니다.</p>
    </section>
    <form
      v-if="p.state !== 'DRAFT' && readyToVisit"
      class="card feedback"
      @submit.prevent="saveReview"
    >
      <h2>
        {{
          detail.feedback
            ? "나의 충전 기록 · +" + detail.feedback.chargedPercent + "%"
            : "다녀온 코스 체크인"
        }}
      </h2>
      <div class="field-grid">
        <label
          >방문일<input
            type="date"
            v-model="day"
            :max="seoulDate()"
            :min="p.departure.slice(0, 10)"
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
    <section v-if="p.state === 'COMPLETED'" class="card">
      <h2>코스 익명 공유</h2>
      <p>방문한 장소의 순서와 상대 소요시간만 공개합니다.</p>
      <button @click="share" :disabled="busy">
        {{ visible ? "공유 해제" : "익명으로 공유하기" }}
      </button>
      <RouterLink class="text-btn" to="/explore">공유 코스 보기 →</RouterLink>
    </section>
    <div class="foot-actions">
      <span
        >{{
          detail.routeInfo.provider === "TMAP"
            ? "TMAP 경로 조회"
            : "좌표 기반 이동시간 추정"
        }}
        · {{ detail.routeInfo.forecast }}</span
      ><button class="text-btn danger" @click="remove" :disabled="busy">
        일정 삭제
      </button>
    </div></template
  >
</template>
