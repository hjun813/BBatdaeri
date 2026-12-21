<script setup>
import { ref, computed, onMounted } from "vue";
import { useApp, useAction, seoulDate, states } from "./store";
const s = useApp(),
  { busy, error, run } = useAction(),
  month = ref(seoulDate().slice(0, 7)),
  items = ref([]),
  logs = ref([]),
  filter = ref(""),
  selected = ref(""),
  author = ref("");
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

const filtered = computed(() =>
  items.value.filter(
    (p) =>
      (!filter.value || p.state === filter.value) &&
      (!selected.value ||
        logs.value.some(
          (l) => l.visitDate === selected.value && l.id === p.id,
        )),
  ),
);
async function load() {
  const [list, visits] = await Promise.all([
    s.api("/plans"),
    s.api("/calendar?month=" + month.value),
  ]);
  items.value = list.items;
  author.value = list.author;
  logs.value = visits;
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
  <div class="titlebar">
    <div>
      <span class="eyebrow">나의 충전소</span>
      <h1>월간 충전 기록</h1>
    </div>
    <RouterLink class="outline" to="/">+ 새 일정</RouterLink>
  </div>
  <p v-if="error" class="error">
    {{ error }} <button @click="run(load)">다시 시도</button>
  </p>
  <div class="records-grid">
    <section class="card">
      <div class="monthbar">
        <button aria-label="이전 달" @click="move(-1)" :disabled="busy">
          ‹
        </button>
        <h2>{{ month.replace("-", "년 ") }}월</h2>
        <button aria-label="다음 달" @click="move(1)" :disabled="busy">
          ›
        </button>
      </div>
      <div class="calendar">
        <b v-for="d in '일월화수목금토'">{{ d }}</b><template
          v-for="(d, i) in cells"
          :key="i"
          ><button
            v-if="d"
            @click="selected = selected === d ? '' : d"
            :class="{
              selected: selected === d,
              visited: logs.some((l) => l.visitDate === d),
            }"
          >
            {{ +d.slice(-2)
            }}<small v-if="logs.some((l) => l.visitDate === d)"
              >+{{
                Math.round(
                  logs
                    .filter((l) => l.visitDate === d)
                    .reduce((sum, l) => sum + Number(l.chargedPercent), 0) /
                    logs.filter((l) => l.visitDate === d).length,
                )
              }}%</small
            ></button
          ><span v-else></span
        ></template>
      </div>
      <p class="note">
        이달의 체크인 {{ logs.length }}회 · 평균 충전량
        {{
          logs.length
            ? Math.round(
                logs.reduce((n, l) => n + Number(l.chargedPercent), 0) /
                  logs.length,
              )
            : 0
        }}%
      </p>
    </section>
    <section>
      <div class="listbar">
        <h2>{{ selected ? selected + " 방문" : "내 일정" }}</h2>
        <select aria-label="일정 상태" v-model="filter">
          <option value="">전체 상태</option>
          <option v-for="(v, k) in states" :value="k">{{ v }}</option>
        </select>
      </div>
      <button v-if="selected" class="text-btn" @click="selected = ''">
        날짜 선택 해제</button
      ><RouterLink
        v-for="p in filtered"
        class="card list-item"
        :to="'/plans/' + p.id"
        ><span class="tag">{{ states[p.state] }}</span>
        <h3>{{ p.title }}</h3>
        <p>
          {{ author }} · {{ p.departure.slice(0, 10) }} · {{ p.workStop }} →
          {{ p.homeStop }}
        </p></RouterLink
      >
      <div v-if="!busy && !filtered.length" class="card empty">
        <h3>아직 일정이 없어요.</h3>
        <p>홈에서 오늘의 충전 코스를 만들어 보세요.</p>
        <RouterLink to="/" class="text-btn">홈으로 →</RouterLink>
      </div>
    </section>
  </div>
</template>
