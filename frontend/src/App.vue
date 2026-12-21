<script setup>
import { ref, computed, watch } from "vue";
import { useApp, clock, planPath, shortStation } from "./store";
import { useRoute } from "vue-router";
import BbatteryAgentWidget from "./BbatteryAgentWidget.vue";
import {
  ArrowLeftRight,
  Bell,
  Home,
  Sparkles,
  CalendarDays,
  Clapperboard,
  CheckCircle2,
  User,
  ChevronLeft,
  ChevronRight,
  Plus,
} from "lucide-vue-next";

const s = useApp(),
  route = useRoute();
const alerts = ref([]),
  expanded = ref(false),
  collapsed = ref(false),
  warning = ref("");

const isBusy = computed(() => s.routeLoading || s.activeRequests > 0);
const isFullBleed = computed(() => route.path === "/");
const progressVisible = ref(false);
const progressWidth = ref(0);
let progressTimer, finishTimer;

watch(
  isBusy,
  (loading) => {
    clearTimeout(finishTimer);
    clearInterval(progressTimer);
    if (loading) {
      progressVisible.value = true;
      if (progressWidth.value < 18) progressWidth.value = 18;
      progressTimer = setInterval(() => {
        if (progressWidth.value < 86) {
          progressWidth.value = Math.min(
            86,
            progressWidth.value + (90 - progressWidth.value) * 0.18,
          );
        }
      }, 120);
    } else if (progressVisible.value) {
      progressWidth.value = 100;
      finishTimer = setTimeout(() => {
        progressVisible.value = false;
        progressWidth.value = 0;
      }, 240);
    }
  },
  { immediate: true },
);

watch(
  () => route.fullPath,
  () => (expanded.value = false),
);

watch(
  () => s.user?.userId,
  (userId) => {
    if (userId) s.loadCommute().catch(() => {});
  },
  { immediate: true },
);

const commuteBadge = computed(() => {
  const work = s.commute?.workStation?.name;
  const home = s.commute?.homeStation?.name;
  if (!work || !home) return "";
  return `${shortStation(work)} → ${shortStation(home)}`;
});

async function toggleAlerts() {
  expanded.value = !expanded.value;
  if (!expanded.value) return;
  warning.value = "";
  alerts.value = [];
  try {
    const { items } = await s.api("/plan-requests?state=CONFIRMED&limit=5");
    alerts.value = await Promise.all(
      items.map(({ requestId }) => s.api(planPath(requestId))),
    );
  } catch (e) {
    warning.value = e.message;
  }
}

const nav = [
  { path: "/", label: "홈 · 탐색", mobileLabel: "탐색", icon: Home },
  { path: "/chat", label: "AI 주말 코스", mobileLabel: "AI 코스", icon: Sparkles },
  { path: "/records", label: "월간 충전 기록", mobileLabel: "충전 기록", icon: CalendarDays },
  { path: "/explore", label: "영화·공연", mobileLabel: "영화·공연", icon: Clapperboard },
  { path: "/commute", label: "출퇴근 동선", mobileLabel: "동선", icon: ArrowLeftRight },
];
</script>

<template>
  <!-- 상단 라우트 & API 진행 로딩 바 -->
  <div
    class="top-progress-track"
    :class="{ visible: progressVisible }"
    aria-hidden="true"
  >
    <div
      class="top-progress-bar"
      :style="{ width: progressWidth + '%' }"
    ></div>
  </div>

  <div class="app-shell" :class="{ 'is-collapsed': collapsed }">
    <!-- Mindtrip 스타일 좌측 슬림 사이드바 레일 (Desktop) -->
    <aside class="sidebar-rail" aria-label="사이드바 내비게이션">
      <div class="rail-top">
        <RouterLink to="/" class="brand" aria-label="빳대리 홈">
          <img
            v-if="!collapsed"
            src="/images/bb_logo.png"
            alt="빳대리"
            class="brand-logo-img"
          />
          <img
            v-else
            src="/images/bb_mascot/bb_basic.png"
            alt="빳대리"
            class="brand-logo-mini"
            width="32"
            height="32"
          />
        </RouterLink>
        <button
          type="button"
          class="rail-collapse-btn"
          :aria-label="collapsed ? '사이드바 펼치기' : '사이드바 접기'"
          @click="collapsed = !collapsed"
        >
          <ChevronRight v-if="collapsed" :size="16" :stroke-width="2" />
          <ChevronLeft v-else :size="16" :stroke-width="2" />
        </button>
      </div>

      <nav class="rail-nav" aria-label="주요 메뉴">
        <RouterLink
          v-for="item in nav"
          :key="item.path"
          :to="item.path"
          class="rail-link"
          :class="{ active: route.path === item.path }"
          :title="collapsed ? item.label : undefined"
        >
          <component :is="item.icon" :size="19" :stroke-width="1.8" class="rail-icon" />
          <span v-if="!collapsed" class="rail-label">{{ item.label }}</span>
          <span
            v-if="!collapsed && item.path === '/commute' && commuteBadge"
            class="rail-mini-badge"
          >
            {{ commuteBadge }}
          </span>
        </RouterLink>
      </nav>

      <div class="rail-cta-wrap">
        <RouterLink
          to="/chat"
          class="rail-cta-btn"
          :title="collapsed ? '새 주말 코스' : undefined"
        >
          <Plus :size="16" :stroke-width="2.2" />
          <span v-if="!collapsed">새 주말 코스</span>
        </RouterLink>
      </div>

      <div class="rail-bottom">
        <div class="alerts rail-alerts" v-if="s.user">
          <button
            type="button"
            class="rail-link rail-btn-full"
            @click="toggleAlerts"
            aria-label="일정 알림"
            :aria-expanded="expanded"
            :title="collapsed ? '일정 알림' : undefined"
          >
            <Bell :size="19" :stroke-width="1.8" class="rail-icon" />
            <span v-if="!collapsed" class="rail-label">일정 알림</span>
          </button>
          <div v-if="expanded" class="popover rail-popover card">
            <strong>일정 알림</strong>
            <p v-if="!alerts.length">
              {{ warning || "확정한 일정이 없어요." }}
            </p>
            <RouterLink
              v-for="a in alerts"
              :key="a.requestId"
              :to="'/plans/' + a.requestId"
              @click="expanded = false"
            >
              {{ a.confirmedPlan?.summary }} · {{ clock(a.conditions.visitAt) }} 출발
            </RouterLink>
          </div>
        </div>

        <RouterLink
          class="rail-profile"
          :to="s.user ? '/account' : '/login'"
          :title="collapsed ? (s.user ? s.user.nickname + '님' : '로그인') : undefined"
        >
          <span class="avatar" aria-hidden="true">
            <template v-if="s.user?.nickname">{{ s.user.nickname.slice(0, 1) }}</template>
            <User v-else :size="15" :stroke-width="1.8" />
          </span>
          <span v-if="!collapsed" class="rail-profile-meta">
            <strong>{{ s.user ? s.user.nickname + "님" : "로그인" }}</strong>
            <small>{{ commuteBadge || "출퇴근 동선 설정" }}</small>
          </span>
        </RouterLink>
      </div>
    </aside>

    <!-- 모바일 상단 콤팩트 헤더 -->
    <header class="mobile-top">
      <RouterLink to="/" class="brand" aria-label="빳대리 홈">
        <img
          src="/images/bb_logo.png"
          alt="빳대리"
          class="brand-logo-img is-mobile"
        />
      </RouterLink>
      <div class="mobile-top-actions">
        <RouterLink v-if="commuteBadge" to="/commute" class="mobile-route-chip">
          {{ commuteBadge }}
        </RouterLink>
        <RouterLink class="profile" :to="s.user ? '/account' : '/login'">
          <span class="avatar" aria-hidden="true">
            <template v-if="s.user?.nickname">{{ s.user.nickname.slice(0, 1) }}</template>
            <User v-else :size="15" :stroke-width="1.8" />
          </span>
        </RouterLink>
      </div>
    </header>

    <!-- 메인 콘텐츠 영역 -->
    <div class="shell-main" :class="{ 'is-fullbleed': isFullBleed }">
      <main
        :class="{
          'is-fullbleed-main': isFullBleed,
          'is-workspace': route.path === '/chat',
        }"
      >
        <RouterView v-slot="{ Component }">
          <Transition name="page-slide" mode="out-in">
            <component :is="Component" :key="route.fullPath" />
          </Transition>
        </RouterView>
      </main>

      <footer
        v-if="!isFullBleed && route.path !== '/chat'"
        class="site-footer"
      >
        <div class="footer-inner">
          <div class="footer-brand-col">
            <RouterLink to="/" class="footer-brand" aria-label="빳대리 홈">
              <img
                src="/images/bb_logo.png"
                alt="빳대리"
                class="brand-logo-img is-footer"
              />
            </RouterLink>
            <p class="footer-tagline">지친 퇴근길, 나를 채우는 작은 충전소</p>
          </div>
          <nav class="footer-links" aria-label="푸터 메뉴">
            <RouterLink to="/">홈 · 탐색</RouterLink>
            <RouterLink to="/chat">AI 주말 코스</RouterLink>
            <RouterLink to="/records">월간 충전 기록</RouterLink>
            <RouterLink to="/commute">동선 설정</RouterLink>
          </nav>
          <p class="footer-copy">© 2026 Bbattery. All rights reserved.</p>
        </div>
      </footer>
    </div>
  </div>

  <!-- 모바일 하단 탭바 -->
  <nav class="mobile-nav" aria-label="모바일 메뉴">
    <RouterLink
      v-for="item in nav.slice(0, 3)"
      :key="item.path"
      :to="item.path"
      :class="{ active: route.path === item.path }"
    >
      <component :is="item.icon" :size="20" :stroke-width="1.8" />
      <span>{{ item.mobileLabel }}</span>
    </RouterLink>
    <RouterLink
      to="/account"
      :class="{ active: route.path === '/account' || route.path === '/commute' }"
    >
      <User :size="20" :stroke-width="1.8" />
      <span>마이</span>
    </RouterLink>
  </nav>

  <BbatteryAgentWidget />

  <Transition name="toast-slide">
    <div v-if="s.notice" class="toast" role="status">
      <CheckCircle2 :size="17" :stroke-width="2" aria-hidden="true" />
      <span>{{ s.notice }}</span>
    </div>
  </Transition>
</template>
