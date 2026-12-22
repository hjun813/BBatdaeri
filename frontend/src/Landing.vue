<script setup>
import { ref, computed } from "vue";
import { useRouter } from "vue-router";
import { useApp, batteryTone } from "./store";
import {
  Zap,
  ArrowRight,
  MapPin,
  Sparkles,
  CalendarCheck2,
  Clock,
  TrainFront,
  Coffee,
  Utensils,
  Trees,
  Ticket,
  BookOpen,
  CheckCircle2,
  ChevronRight,
} from "lucide-vue-next";

const s = useApp();
const router = useRouter();

// Interactive hero battery simulator
const demoBattery = ref(25);
const demoTone = computed(() => batteryTone(demoBattery.value));

const demoScenario = computed(() => {
  if (demoBattery.value < 40) {
    return {
      mascot: "/images/bb_mascot/bb_zero.png",
      badge: "방전 직전 · 최소 동선",
      title: "역삼역 조용한 핸드드립 카페",
      meta: "18:54 귀가 · 카페 25분 · 우회 +2분",
      reason: "체력 소모가 적은 역세권 2분 거리 스팟으로 골랐어요.",
      thumb: "/images/cafe.webp",
      quip: "배터리가 간당해요… 집 가는 길에 딱 25분만 쉬어가요 🪫",
    };
  }
  if (demoBattery.value < 75) {
    return {
      mascot: "/images/bb_mascot/bb_coffee.png",
      badge: "보통 · 기분 전환",
      title: "석촌호수 산책 → 따뜻한 라멘 한 그릇",
      meta: "19:35 귀가 · 산책+식사 55분 · 우회 +5분",
      reason: "퇴근 동선 위에서 가볍게 걷고 든든하게 충전할 수 있어요.",
      thumb: "/images/food.webp",
      quip: "적당히 지친 오늘, 가벼운 기분 전환 코스 어때요? ☕",
    };
  }
  return {
    mascot: "/images/bb_mascot/bb_basic.png",
    badge: "여유 · 저녁 탐방",
    title: "잠실 저녁 전시 → 루프탑 디저트 바",
    meta: "20:20 귀가 · 전시+카페 90분 · 우회 +7분",
    reason: "컨디션 좋은 날엔 평소 가보고 싶던 문화 스팟을 즐겨보세요.",
    thumb: "/images/culture.webp",
    quip: "오늘 컨디션 최고! 퇴근 후 제대로 충전해 볼까요? ⚡",
  };
});

const themes = [
  {
    key: "CAFE",
    title: "조용히 앉아 쉬기",
    sub: "감성 카페 · 티하우스",
    img: "/images/cafe.webp",
    icon: Coffee,
  },
  {
    key: "FOOD",
    title: "든든하게 한 끼",
    sub: "혼밥 맛집 · 로컬 식당",
    img: "/images/food.webp",
    icon: Utensils,
  },
  {
    key: "OUTDOOR",
    title: "바람 쐬며 걷기",
    sub: "호수 공원 · 야경 산책",
    img: "/images/outdoor.webp",
    icon: Trees,
  },
  {
    key: "CULTURE",
    title: "퇴근 후 문화생활",
    sub: "전시 · 공연 · 영화 회차",
    img: "/images/culture.webp",
    icon: Ticket,
  },
  {
    key: "BOOK",
    title: "혼자만의 몰입",
    sub: "독립 서점 · 북카페",
    img: "/images/bookshop.webp",
    icon: BookOpen,
  },
];

function startApp() {
  if (s.user) {
    router.push("/");
  } else {
    router.push("/signup");
  }
}

function browseAsGuest() {
  try {
    sessionStorage.setItem("bb_guest_browse", "1");
  } catch {
    /* ignore */
  }
  router.push("/");
}

function scrollToSection(id) {
  document.getElementById(id)?.scrollIntoView({ behavior: "smooth" });
}
</script>

<template>
  <div class="ld-page">
    <!-- Sticky Header -->
    <header class="ld-header">
      <div class="ld-header-inner">
        <RouterLink to="/welcome" class="ld-brand" aria-label="빳대리">
          <img src="/images/bb_logo.png" alt="빳대리" class="ld-logo" />
        </RouterLink>

        <nav class="ld-nav" aria-label="서비스 안내">
          <button type="button" class="ld-nav-link" @click="scrollToSection('ld-features')">
            기능 소개
          </button>
          <button type="button" class="ld-nav-link" @click="scrollToSection('ld-how')">
            이용 방법
          </button>
          <button type="button" class="ld-nav-link" @click="scrollToSection('ld-themes')">
            충전 테마
          </button>
          <RouterLink to="/explore" class="ld-nav-link">장소 둘러보기</RouterLink>
        </nav>

        <div class="ld-header-actions">
          <template v-if="s.user">
            <RouterLink to="/account" class="ld-btn-ghost">
              {{ s.user.nickname }}님
            </RouterLink>
            <RouterLink to="/" class="ld-btn-primary">
              <span>내 퇴근길 홈</span>
              <ArrowRight :size="15" :stroke-width="2.3" />
            </RouterLink>
          </template>
          <template v-else>
            <RouterLink to="/login" class="ld-btn-ghost">로그인</RouterLink>
            <RouterLink to="/signup" class="ld-btn-primary">
              <span>무료로 시작하기</span>
            </RouterLink>
          </template>
        </div>
      </div>
    </header>

    <!-- Hero Section -->
    <section class="ld-hero">
      <div class="ld-hero-grid">
        <div class="ld-hero-copy">
          <span class="ld-eyebrow">
            <Zap :size="13" :stroke-width="2.5" />
            <span>직장인 퇴근길 맞춤 충전 코스</span>
          </span>

          <h1 class="ld-hero-title">
            퇴근 후 방전된 하루,<br />
            집 가는 길에 <em>30분만</em> 충전하세요
          </h1>

          <p class="ld-hero-desc">
            직장에서 집으로 향하는 평소 출퇴근 동선과 오늘의 남은 체력(배터리)에 맞춰
            우회 시간은 줄이고 만족도는 높인 저녁 코스를 10초 만에 추천해 드려요.
          </p>

          <div class="ld-hero-ctas">
            <button type="button" class="ld-cta-main" @click="startApp">
              <Zap :size="17" :stroke-width="2.4" />
              <span>{{ s.user ? "퇴근 코스 추천받기" : "무료로 시작하기" }}</span>
              <ArrowRight :size="16" :stroke-width="2.3" />
            </button>
            <RouterLink v-if="!s.user" to="/login" class="ld-cta-sub">
              이미 계정이 있어요 · 로그인
            </RouterLink>
            <button v-else type="button" class="ld-cta-sub" @click="router.push('/explore')">
              장소 둘러보기
            </button>
          </div>

          <div class="ld-hero-trust">
            <div class="ld-trust-item">
              <CheckCircle2 :size="15" :stroke-width="2.2" />
              <span>출퇴근 동선 우회 10분 이내</span>
            </div>
            <div class="ld-trust-item">
              <CheckCircle2 :size="15" :stroke-width="2.2" />
              <span>실시간 공연·영화 회차 연동</span>
            </div>
            <div class="ld-trust-item">
              <CheckCircle2 :size="15" :stroke-width="2.2" />
              <span>AI 빳대리 맞춤 코스 대화</span>
            </div>
          </div>
        </div>

        <!-- Interactive Live Preview Card -->
        <div class="ld-hero-visual">
          <div class="ld-preview-card">
            <div class="ld-preview-top">
              <div class="ld-route-pill">
                <span class="ld-dot"></span>
                <strong>역삼</strong>
                <ArrowRight :size="13" :stroke-width="2.3" />
                <span class="ld-dot"></span>
                <strong>잠실(송파구청)</strong>
              </div>
              <span class="ld-preview-tag">
                <TrainFront :size="12" :stroke-width="2.2" />
                <span>대중교통</span>
              </span>
            </div>

            <div class="ld-mascot-stage">
              <div class="ld-mascot-bubble">{{ demoScenario.quip }}</div>
              <div class="ld-mascot-row">
                <img
                  :src="demoScenario.mascot"
                  alt="빳대리 마스코트"
                  class="ld-mascot-img"
                />
                <div class="ld-battery-box">
                  <div class="ld-battery-head">
                    <span>오늘 남은 배터리</span>
                    <strong :style="{ color: demoTone.color }">{{ demoBattery }}%</strong>
                  </div>
                  <div class="ld-slider-track">
                    <div
                      class="ld-slider-fill"
                      :style="{ width: demoBattery + '%', background: demoTone.gradient }"
                    ></div>
                    <input
                      v-model.number="demoBattery"
                      type="range"
                      min="10"
                      max="95"
                      step="5"
                      class="ld-slider-input"
                      aria-label="체험용 배터리 조절"
                    />
                  </div>
                  <div class="ld-battery-hint">
                    <span>슬라이더를 움직여 추천 변화를 체험해 보세요</span>
                  </div>
                </div>
              </div>
            </div>

            <div class="ld-preview-result">
              <div class="ld-res-top">
                <span class="ld-res-badge">{{ demoScenario.badge }}</span>
                <span class="ld-res-meta">{{ demoScenario.meta }}</span>
              </div>
              <div class="ld-res-body">
                <img :src="demoScenario.thumb" :alt="demoScenario.title" class="ld-res-thumb" />
                <div class="ld-res-info">
                  <strong>{{ demoScenario.title }}</strong>
                  <p>{{ demoScenario.reason }}</p>
                </div>
              </div>
            </div>
          </div>

          <button type="button" class="ld-guest-link" @click="browseAsGuest">
            <span>로그인 없이 홈 화면 먼저 둘러보기</span>
            <ChevronRight :size="14" :stroke-width="2.2" />
          </button>
        </div>
      </div>
    </section>

    <!-- Core Features Bento Grid -->
    <section id="ld-features" class="ld-section">
      <div class="ld-container">
        <div class="ld-section-head">
          <span class="ld-sec-eyebrow">WHY BBATTERY</span>
          <h2>퇴근 후 고민하는 시간까지 아껴드려요</h2>
          <p>멀리 돌아가지 않아도, 지친 날에도 부담 없이 들를 수 있는 동선만 추려냅니다.</p>
        </div>

        <div class="ld-bento">
          <article class="ld-bento-card is-wide">
            <div class="ld-bento-text">
              <span class="ld-bento-icon">
                <MapPin :size="18" :stroke-width="2.1" />
              </span>
              <h3>평소 퇴근길에서 벗어나지 않는 코스</h3>
              <p>
                직장과 집 위치를 한 번만 저장해 두면, 평소 귀가 시간 대비 우회 시간이 가장 적은
                카페·맛집·산책 코스를 3가지 대안으로 한눈에 비교해 드려요.
              </p>
              <div class="ld-bento-pills">
                <span>+30분 가볍게</span>
                <span>+60분 여유롭게</span>
                <span>예상 귀가 시각 자동 계산</span>
              </div>
            </div>
            <img src="/images/bb_mascot/bb_map.png" alt="지도 빳대리" class="ld-bento-mascot" />
          </article>

          <article class="ld-bento-card">
            <div class="ld-bento-text">
              <span class="ld-bento-icon is-amber">
                <Sparkles :size="18" :stroke-width="2.1" />
              </span>
              <h3>AI 빳대리와 자연스러운 코스 대화</h3>
              <p>
                “오늘 비 오는데 조용한 국물 맛집이랑 북카페 추천해 줘”처럼 말하면 취향에 맞춰
                실시간으로 코스를 다시 짜드려요.
              </p>
            </div>
            <img src="/images/bb_mascot/bb_coffee.png" alt="커피 빳대리" class="ld-bento-mascot is-sm" />
          </article>

          <article class="ld-bento-card">
            <div class="ld-bento-text">
              <span class="ld-bento-icon is-indigo">
                <CalendarCheck2 :size="18" :stroke-width="2.1" />
              </span>
              <h3>공연·영화 회차 & 월간 충전 캘린더</h3>
              <p>
                퇴근 후 바로 입장 가능한 상영·공연 회차까지 연결하고, 완료한 코스는 월간 충전
                기록으로 차곡차곡 쌓아보세요.
              </p>
            </div>
            <img src="/images/bb_mascot/bb_movie.png" alt="영화 빳대리" class="ld-bento-mascot is-sm" />
          </article>
        </div>
      </div>
    </section>

    <!-- 3-Step How It Works -->
    <section id="ld-how" class="ld-section is-alt">
      <div class="ld-container">
        <div class="ld-section-head">
          <span class="ld-sec-eyebrow">HOW IT WORKS</span>
          <h2>딱 3단계면 오늘 저녁 계획 끝</h2>
        </div>

        <div class="ld-steps">
          <div class="ld-step-card">
            <span class="ld-step-num">01</span>
            <h3>출퇴근 동선 등록</h3>
            <p>직장과 집 근처 역이나 장소를 저장하고 대중교통·자차·도보 중 주 이동 수단을 고르세요.</p>
          </div>
          <div class="ld-step-card">
            <span class="ld-step-num">02</span>
            <h3>오늘 배터리 & 쉬는 방식 선택</h3>
            <p>남은 체력과 더 쓸 시간(+30분~+2시간)을 고르면 빳대리가 최적의 스팟을 계산해요.</p>
          </div>
          <div class="ld-step-card">
            <span class="ld-step-num">03</span>
            <h3>3안 중 선택하고 바로 출발</h3>
            <p>예상 귀가 시각과 지도 동선을 보고 마음에 드는 코스로 확정하면 월간 기록까지 자동 저장돼요.</p>
          </div>
        </div>
      </div>
    </section>

    <!-- Theme Gallery -->
    <section id="ld-themes" class="ld-section">
      <div class="ld-container">
        <div class="ld-section-head">
          <span class="ld-sec-eyebrow">RECHARGE THEMES</span>
          <h2>오늘 기분에 맞는 충전 방식을 골라보세요</h2>
        </div>

        <div class="ld-theme-grid">
          <RouterLink
            v-for="t in themes"
            :key="t.key"
            to="/explore"
            class="ld-theme-card"
          >
            <img :src="t.img" :alt="t.title" class="ld-theme-img" />
            <div class="ld-theme-overlay">
              <span class="ld-theme-icon">
                <component :is="t.icon" :size="15" :stroke-width="2.1" />
              </span>
              <strong>{{ t.title }}</strong>
              <small>{{ t.sub }}</small>
            </div>
          </RouterLink>
        </div>
      </div>
    </section>

    <!-- Final CTA Banner -->
    <section class="ld-cta-section">
      <div class="ld-container">
        <div class="ld-cta-banner">
          <div class="ld-cta-banner-copy">
            <h2>오늘 퇴근길, 집만 가지 말고 잠깐 충전해 볼까요?</h2>
            <p>가입은 30초면 충분해요. 지금 바로 나만의 퇴근길 코스를 받아보세요.</p>
          </div>
          <div class="ld-cta-banner-actions">
            <button type="button" class="ld-banner-btn" @click="startApp">
              <Zap :size="16" :stroke-width="2.4" />
              <span>{{ s.user ? "홈으로 이동하기" : "지금 무료로 시작하기" }}</span>
            </button>
          </div>
        </div>
      </div>
    </section>

    <!-- Footer -->
    <footer class="ld-footer">
      <div class="ld-container ld-footer-inner">
        <div class="ld-footer-brand">
          <img src="/images/bb_logo.png" alt="빳대리" class="ld-footer-logo" />
          <p>직장인의 퇴근길 에너지를 채워주는 맞춤 충전 코스 플래너</p>
        </div>
        <div class="ld-footer-links">
          <RouterLink to="/explore">장소 둘러보기</RouterLink>
          <RouterLink to="/login">로그인</RouterLink>
          <RouterLink to="/signup">회원가입</RouterLink>
        </div>
      </div>
    </footer>
  </div>
</template>

<style scoped>
.ld-page {
  min-height: 100vh;
  background: #f7f8f6;
  color: var(--text-primary);
}

/* Header */
.ld-header {
  position: sticky;
  top: 0;
  z-index: 40;
  background: rgba(247, 248, 246, 0.86);
  backdrop-filter: blur(14px);
  border-bottom: 1px solid rgba(25, 31, 40, 0.06);
}

.ld-header-inner {
  max-width: 1120px;
  margin: 0 auto;
  padding: 0 24px;
  height: 66px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
}

.ld-brand {
  display: inline-flex;
  align-items: center;
}

.ld-logo {
  height: 30px;
  width: auto;
  display: block;
}

.ld-nav {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ld-nav-link {
  background: transparent;
  border: none;
  padding: 8px 12px;
  border-radius: 10px;
  color: var(--text-secondary);
  font-size: 14px;
  font-weight: 600;
  text-decoration: none;
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;
}

.ld-nav-link:hover {
  background: rgba(15, 107, 70, 0.07);
  color: var(--primary);
}

.ld-header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ld-btn-ghost {
  display: inline-flex;
  align-items: center;
  padding: 8px 14px;
  border-radius: 10px;
  color: var(--text-primary);
  font-size: 14px;
  font-weight: 700;
  text-decoration: none;
  transition: background 0.15s ease;
}

.ld-btn-ghost:hover {
  background: rgba(25, 31, 40, 0.06);
}

.ld-btn-primary {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 9px 16px;
  border-radius: 999px;
  background: var(--primary);
  color: #ffffff;
  font-size: 13.5px;
  font-weight: 700;
  text-decoration: none;
  box-shadow: 0 4px 12px rgba(15, 107, 70, 0.22);
  transition: background 0.15s ease, transform 0.12s ease;
}

.ld-btn-primary:hover {
  background: var(--primary-hover);
  transform: translateY(-1px);
}

/* Hero */
.ld-hero {
  position: relative;
  padding: 56px 24px 72px;
  background:
    radial-gradient(circle at 12% 18%, rgba(16, 185, 129, 0.12), transparent 44%),
    radial-gradient(circle at 88% 12%, rgba(245, 158, 11, 0.09), transparent 40%),
    linear-gradient(180deg, #f7f8f6 0%, #ffffff 100%);
}

.ld-hero-grid {
  max-width: 1120px;
  margin: 0 auto;
  display: grid;
  grid-template-columns: 1.05fr 0.95fr;
  align-items: center;
  gap: 48px;
}

.ld-eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 999px;
  background: var(--accent-soft);
  color: var(--primary);
  font-size: 12.5px;
  font-weight: 800;
  margin-bottom: 18px;
}

.ld-hero-title {
  margin: 0 0 18px;
  font-size: clamp(32px, 4.2vw, 48px);
  font-weight: 900;
  line-height: 1.22;
  letter-spacing: -0.03em;
  word-break: keep-all;
}

.ld-hero-title em {
  font-style: normal;
  color: var(--primary);
  background: linear-gradient(transparent 66%, rgba(16, 185, 129, 0.24) 66%);
  padding: 0 2px;
}

.ld-hero-desc {
  margin: 0 0 28px;
  font-size: 16px;
  line-height: 1.65;
  color: var(--text-secondary);
  word-break: keep-all;
  max-width: 500px;
}

.ld-hero-ctas {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  margin-bottom: 28px;
}

.ld-cta-main {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 52px;
  padding: 0 24px;
  border-radius: 14px;
  border: none;
  background: linear-gradient(135deg, #10b981 0%, #0f6b46 100%);
  color: #ffffff;
  font-size: 15.5px;
  font-weight: 800;
  cursor: pointer;
  box-shadow: 0 10px 24px rgba(15, 107, 70, 0.28);
  transition: transform 0.14s ease, box-shadow 0.14s ease;
}

.ld-cta-main:hover {
  transform: translateY(-2px);
  box-shadow: 0 14px 28px rgba(15, 107, 70, 0.34);
}

.ld-cta-sub {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 52px;
  padding: 0 18px;
  border-radius: 14px;
  border: 1px solid var(--border-strong);
  background: #ffffff;
  color: var(--text-primary);
  font-size: 14.5px;
  font-weight: 700;
  text-decoration: none;
  cursor: pointer;
  transition: background 0.15s ease, border-color 0.15s ease;
}

.ld-cta-sub:hover {
  background: var(--surface-hover);
  border-color: #c5cdc6;
}

.ld-hero-trust {
  display: flex;
  flex-wrap: wrap;
  gap: 10px 18px;
}

.ld-trust-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-secondary);
}

.ld-trust-item svg {
  color: var(--primary);
}

/* Hero Interactive Preview Card */
.ld-hero-visual {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
}

.ld-preview-card {
  width: 100%;
  max-width: 440px;
  background: #ffffff;
  border: 1px solid var(--border);
  border-radius: 24px;
  padding: 18px;
  box-shadow: 0 22px 48px rgba(15, 23, 35, 0.1);
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ld-preview-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.ld-route-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  color: var(--text-primary);
}

.ld-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #10b981;
}

.ld-preview-tag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 10px;
  border-radius: 999px;
  background: var(--surface-subtle);
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 700;
}

.ld-mascot-stage {
  background: linear-gradient(155deg, #1d2b35 0%, #2a3b47 100%);
  border-radius: 18px;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.ld-mascot-bubble {
  background: rgba(255, 255, 255, 0.95);
  border-radius: 12px;
  padding: 9px 12px;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--text-primary);
  word-break: keep-all;
}

.ld-mascot-row {
  display: flex;
  align-items: center;
  gap: 14px;
}

.ld-mascot-img {
  width: 82px;
  height: 82px;
  object-fit: contain;
  flex-shrink: 0;
  filter: drop-shadow(0 8px 14px rgba(0, 0, 0, 0.35));
}

.ld-battery-box {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ld-battery-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: #e2e8f0;
  font-size: 12.5px;
  font-weight: 700;
}

.ld-battery-head strong {
  font-size: 17px;
  font-weight: 900;
}

.ld-slider-track {
  position: relative;
  height: 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.16);
}

.ld-slider-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 0.12s ease;
}

.ld-slider-input {
  position: absolute;
  inset: -8px 0;
  width: 100%;
  opacity: 0;
  cursor: pointer;
}

.ld-battery-hint {
  font-size: 11px;
  color: rgba(226, 232, 240, 0.78);
}

.ld-preview-result {
  border: 1.5px solid #34d399;
  background: #f6fdf9;
  border-radius: 16px;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ld-res-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.ld-res-badge {
  padding: 3px 9px;
  border-radius: 999px;
  background: var(--accent-soft);
  color: var(--primary);
  font-size: 11px;
  font-weight: 800;
}

.ld-res-meta {
  font-size: 11.5px;
  font-weight: 700;
  color: var(--text-secondary);
}

.ld-res-body {
  display: flex;
  align-items: center;
  gap: 12px;
}

.ld-res-thumb {
  width: 58px;
  height: 58px;
  border-radius: 12px;
  object-fit: cover;
  flex-shrink: 0;
}

.ld-res-info strong {
  display: block;
  font-size: 14px;
  font-weight: 800;
  margin-bottom: 3px;
}

.ld-res-info p {
  margin: 0;
  font-size: 12px;
  color: var(--text-secondary);
  line-height: 1.45;
  word-break: keep-all;
}

.ld-guest-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  background: transparent;
  border: none;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  padding: 6px 10px;
  border-radius: 8px;
}

.ld-guest-link:hover {
  color: var(--primary);
  background: rgba(15, 107, 70, 0.06);
}

/* Sections */
.ld-section {
  padding: 76px 24px;
  background: #ffffff;
}

.ld-section.is-alt {
  background: #f7f8f6;
}

.ld-container {
  max-width: 1120px;
  margin: 0 auto;
}

.ld-section-head {
  text-align: center;
  margin-bottom: 42px;
}

.ld-sec-eyebrow {
  display: inline-block;
  font-size: 12px;
  font-weight: 900;
  letter-spacing: 0.08em;
  color: var(--primary);
  margin-bottom: 8px;
}

.ld-section-head h2 {
  margin: 0 0 10px;
  font-size: clamp(24px, 3vw, 34px);
  font-weight: 900;
  letter-spacing: -0.025em;
  word-break: keep-all;
}

.ld-section-head p {
  margin: 0;
  font-size: 15px;
  color: var(--text-secondary);
}

/* Bento */
.ld-bento {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 18px;
}

.ld-bento-card {
  background: #f7f8f6;
  border: 1px solid var(--border);
  border-radius: 22px;
  padding: 26px;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 18px;
}

.ld-bento-card.is-wide {
  grid-column: 1 / -1;
  background: linear-gradient(135deg, #f3faf6 0%, #f7f8f6 100%);
  border-color: rgba(15, 107, 70, 0.16);
}

.ld-bento-text {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-width: 560px;
}

.ld-bento-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: var(--accent-soft);
  color: var(--primary);
}

.ld-bento-icon.is-amber {
  background: #fef3c7;
  color: #b45309;
}

.ld-bento-icon.is-indigo {
  background: #eef2ff;
  color: #4338ca;
}

.ld-bento-card h3 {
  margin: 0;
  font-size: 19px;
  font-weight: 800;
  letter-spacing: -0.02em;
}

.ld-bento-card p {
  margin: 0;
  font-size: 14px;
  color: var(--text-secondary);
  line-height: 1.6;
  word-break: keep-all;
}

.ld-bento-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 4px;
}

.ld-bento-pills span {
  padding: 5px 11px;
  border-radius: 999px;
  background: #ffffff;
  border: 1px solid var(--border);
  font-size: 12px;
  font-weight: 700;
  color: var(--primary);
}

.ld-bento-mascot {
  width: 118px;
  height: 118px;
  object-fit: contain;
  flex-shrink: 0;
}

.ld-bento-mascot.is-sm {
  width: 88px;
  height: 88px;
}

/* Steps */
.ld-steps {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 18px;
}

.ld-step-card {
  background: #ffffff;
  border: 1px solid var(--border);
  border-radius: 20px;
  padding: 24px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ld-step-num {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  border-radius: 10px;
  background: var(--primary);
  color: #ffffff;
  font-size: 14px;
  font-weight: 900;
}

.ld-step-card h3 {
  margin: 0;
  font-size: 17px;
  font-weight: 800;
}

.ld-step-card p {
  margin: 0;
  font-size: 13.5px;
  color: var(--text-secondary);
  line-height: 1.6;
  word-break: keep-all;
}

/* Theme Gallery */
.ld-theme-grid {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 14px;
}

.ld-theme-card {
  position: relative;
  height: 220px;
  border-radius: 18px;
  overflow: hidden;
  text-decoration: none;
  display: block;
  box-shadow: 0 8px 20px rgba(15, 23, 35, 0.08);
}

.ld-theme-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.35s ease;
}

.ld-theme-card:hover .ld-theme-img {
  transform: scale(1.06);
}

.ld-theme-overlay {
  position: absolute;
  inset: 0;
  background: linear-gradient(180deg, rgba(15, 23, 35, 0.05) 30%, rgba(15, 23, 35, 0.82) 100%);
  padding: 16px;
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
  gap: 3px;
  color: #ffffff;
}

.ld-theme-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.18);
  backdrop-filter: blur(6px);
  margin-bottom: 4px;
}

.ld-theme-overlay strong {
  font-size: 14.5px;
  font-weight: 800;
}

.ld-theme-overlay small {
  font-size: 11.5px;
  color: rgba(255, 255, 255, 0.8);
}

/* Bottom CTA Banner */
.ld-cta-section {
  padding: 20px 24px 76px;
  background: #ffffff;
}

.ld-cta-banner {
  border-radius: 26px;
  padding: 40px 36px;
  background: linear-gradient(135deg, #0b3b28 0%, #0f6b46 58%, #10b981 100%);
  color: #ffffff;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  box-shadow: 0 20px 44px rgba(15, 107, 70, 0.24);
}

.ld-cta-banner h2 {
  margin: 0 0 8px;
  color: #ffffff;
  font-size: clamp(22px, 2.6vw, 28px);
  font-weight: 900;
  letter-spacing: -0.02em;
  word-break: keep-all;
}

.ld-cta-banner p {
  margin: 0;
  font-size: 14.5px;
  color: rgba(236, 253, 245, 0.86);
}

.ld-banner-btn {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 50px;
  padding: 0 24px;
  border-radius: 14px;
  border: none;
  background: #ffffff;
  color: #0b3b28;
  font-size: 15px;
  font-weight: 800;
  white-space: nowrap;
  cursor: pointer;
  box-shadow: 0 8px 20px rgba(0, 0, 0, 0.16);
  transition: transform 0.14s ease;
}

.ld-banner-btn:hover {
  transform: translateY(-2px);
}

/* Footer */
.ld-footer {
  border-top: 1px solid var(--border);
  background: #f7f8f6;
  padding: 32px 24px;
}

.ld-footer-inner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  flex-wrap: wrap;
}

.ld-footer-logo {
  height: 24px;
  width: auto;
  margin-bottom: 6px;
}

.ld-footer-brand p {
  margin: 0;
  font-size: 12.5px;
  color: var(--text-muted);
}

.ld-footer-links {
  display: flex;
  align-items: center;
  gap: 18px;
}

.ld-footer-links a {
  font-size: 13px;
  font-weight: 600;
  color: var(--text-secondary);
  text-decoration: none;
}

.ld-footer-links a:hover {
  color: var(--primary);
}

@media (max-width: 960px) {
  .ld-nav {
    display: none;
  }
  .ld-hero-grid {
    grid-template-columns: 1fr;
    gap: 32px;
  }
  .ld-bento {
    grid-template-columns: 1fr;
  }
  .ld-steps {
    grid-template-columns: 1fr;
  }
  .ld-theme-grid {
    grid-template-columns: repeat(2, 1fr);
  }
  .ld-cta-banner {
    flex-direction: column;
    align-items: flex-start;
    padding: 28px 24px;
  }
}

@media (max-width: 560px) {
  .ld-header-inner {
    padding: 0 16px;
  }
  .ld-hero {
    padding: 32px 16px 48px;
  }
  .ld-section {
    padding: 52px 16px;
  }
  .ld-bento-card {
    flex-direction: column;
    align-items: flex-start;
  }
  .ld-bento-mascot {
    align-self: flex-end;
  }
}
</style>
