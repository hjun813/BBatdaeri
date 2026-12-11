<script setup>
import { useApp } from "./store";
import { useRoute } from "vue-router";
const s = useApp(),
  route = useRoute();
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
        ><RouterLink class="profile" :to="s.user ? '/account' : '/login'"
          ><span class="avatar">♙</span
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
