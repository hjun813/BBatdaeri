<script setup>
import { ref, watch } from "vue";
import { useApp } from "./store";
import { useRoute } from "vue-router";
const s = useApp(),
  route = useRoute();
const alerts = ref([]),
  expanded = ref(false),
  warning = ref("");
watch(
  () => route.fullPath,
  () => (expanded.value = false),
);
async function toggleAlerts() {
  expanded.value = !expanded.value;
  if (!expanded.value) return;
  warning.value = "";
  alerts.value = [];
  try {
    alerts.value = (await s.api("/home/summary")).alerts;
  } catch (e) {
    warning.value = e.message;
  }
}
function ended(a) {
  return Date.parse(a.departure) + a.endMin * 60000 <= Date.now();
}
const nav = [
  ["/", "⌂", "홈"],
  ["/chat", "◌", "AI 주말 코스"],
  ["/records", "▥", "월간 충전 기록"],
];
</script>
<template>
  <header class="top">
    <div class="bar">
      <RouterLink to="/" class="brand"
        >빳대리 <i>ϟ</i><small>Bbattery</small></RouterLink
      >
      <nav class="desktop-nav">
        <RouterLink
          v-for="[path, icon, label] in nav"
          :key="path"
          :to="path"
          :class="{ active: route.path === path }"
          >{{ label }}</RouterLink
        >
      </nav>
      <div class="tools">
        <RouterLink class="outline commute-link" to="/commute"
          >⇄ &nbsp; 출퇴근 동선 설정</RouterLink
        >
        <div class="alerts" v-if="s.user">
          <button
            @click="toggleAlerts"
            aria-label="일정 알림"
            :aria-expanded="expanded"
          >
            <svg
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.6"
              width="20"
              height="20"
            >
              <path d="M5 10a7 7 0 0114 0v5l2 3H3l2-3Z M10 21q2 2 4 0" />
            </svg>
          </button>
          <div v-if="expanded" class="popover card">
            <strong>일정 알림</strong>
            <p v-if="!alerts.length">
              {{ warning || "확정한 일정이 없어요." }}
            </p>
            <RouterLink
              v-for="a in alerts"
              :key="a.id"
              :to="'/plans/' + a.id"
              @click="expanded = false"
              >{{ a.title }} ·
              {{
                ended(a)
                  ? "체크인 가능"
                  : a.departure.slice(5, 16).replace("T", " ") + " 출발"
              }}</RouterLink
            >
          </div>
        </div>
        <RouterLink class="profile" :to="s.user ? '/account' : '/login'"
          ><span class="avatar">{{ s.user?.nickname?.slice(0, 1) || "♙" }}</span
          >{{ s.user ? s.user.nickname + "님" : "로그인" }}</RouterLink
        >
      </div>
    </div>
  </header>
  <main><RouterView :key="route.fullPath" /></main>
  <nav class="mobile-nav">
    <RouterLink
      v-for="[p, icon, label] in [...nav, ['/account', '♙', '마이']]"
      :key="p"
      :to="p"
      :class="{ active: route.path === p }"
      ><b>{{ icon }}</b
      >{{
        p === "/chat" ? "AI 채팅" : p === "/records" ? "충전 기록" : label
      }}</RouterLink
    >
  </nav>
  <div v-if="s.notice" class="toast" role="status">{{ s.notice }}</div>
</template>
