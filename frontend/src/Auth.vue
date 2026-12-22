<script setup>
import { ref, reactive, computed, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useApp, useAction } from "./store";
import {
  Mail,
  Lock,
  User,
  Eye,
  EyeOff,
  Zap,
  CheckCircle2,
  ArrowLeft,
  ArrowRight,
  ShieldCheck,
  Sparkles,
  MapPin,
  CalendarDays,
} from "lucide-vue-next";

const s = useApp();
const route = useRoute();
const router = useRouter();
const { busy, error, run } = useAction();

const isSignup = computed(() => route.path === "/signup");

const form = reactive({
  email: "",
  password: "",
  passwordConfirm: "",
  nickname: "",
  agreeTerms: false,
  agreeMarketing: false,
});

const showPassword = ref(false);
const showPasswordConfirm = ref(false);
const showTermsSummary = ref(false);

watch(
  () => route.path,
  () => {
    error.value = "";
    form.password = "";
    form.passwordConfirm = "";
  },
);

const passwordStrength = computed(() => {
  const pw = form.password;
  if (!pw) return { score: 0, label: "", color: "#cbd5e1" };
  let score = 0;
  if (pw.length >= 8) score += 1;
  if (/[A-Za-z]/.test(pw) && /\d/.test(pw)) score += 1;
  if (/[^A-Za-z0-9]/.test(pw) || pw.length >= 12) score += 1;
  if (score <= 1) return { score: 1, label: "약함 (8자 이상 권장)", color: "#ef4444" };
  if (score === 2) return { score: 2, label: "보통", color: "#f59e0b" };
  return { score: 3, label: "안전", color: "#10b981" };
});

const passwordMismatch = computed(
  () => isSignup.value && form.passwordConfirm.length > 0 && form.password !== form.passwordConfirm,
);

const canSubmit = computed(() => {
  if (busy.value) return false;
  if (!form.email.trim() || !form.password) return false;
  if (isSignup.value) {
    if (form.password.length < 8) return false;
    if (form.password !== form.passwordConfirm) return false;
    if (!form.agreeTerms) return false;
  }
  return true;
});

function switchMode(target) {
  router.replace({ path: target, query: route.query });
}

function submit() {
  run(async () => {
    const email = form.email.trim();
    if (!email) throw Error("이메일을 입력해 주세요.");
    if (!form.password) throw Error("비밀번호를 입력해 주세요.");

    if (isSignup.value) {
      if (form.password.length < 8) throw Error("비밀번호는 8자 이상 입력해 주세요.");
      if (form.password !== form.passwordConfirm) throw Error("비밀번호 확인이 일치하지 않아요.");
      if (!form.agreeTerms) throw Error("필수 서비스 이용약관에 동의해 주세요.");

      await s.api("/auth/signup", "POST", {
        email,
        password: form.password,
        nickname: form.nickname.trim() || "직장인",
      });
    }

    s.session(
      await s.api("/auth/login", "POST", {
        email,
        password: form.password,
      }),
    );

    await s.loadCommute().catch(() => {});

    let next = String(route.query.next || "");
    if (!next.startsWith("/") || next.startsWith("//") || next.startsWith("/login") || next.startsWith("/signup")) {
      next = isSignup.value && !s.commute ? "/place-commute" : "/";
    }

    s.notify(
      isSignup.value
        ? `${s.user?.nickname || "직장인"}님, 가입을 환영해요! 출퇴근 동선을 설정해 보세요 ⚡`
        : `${s.user?.nickname || "직장인"}님, 오늘도 고생 많으셨어요!`,
    );
    router.replace(next);
  });
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-shell">
      <!-- Left Brand Showcase Panel -->
      <aside class="auth-brand-panel">
        <div class="auth-brand-top">
          <RouterLink to="/welcome" class="auth-back-link">
            <ArrowLeft :size="15" :stroke-width="2.2" />
            <span>서비스 소개로</span>
          </RouterLink>
          <img src="/images/bb_logo.png" alt="빳대리" class="auth-brand-logo" />
        </div>

        <div class="auth-brand-body">
          <span class="auth-brand-pill">
            <Zap :size="12" :stroke-width="2.5" />
            <span>{{ isSignup ? "30초 만에 시작하는 퇴근길 충전" : "오늘 퇴근길도 빳대리와 함께" }}</span>
          </span>

          <h2>
            <template v-if="isSignup">
              퇴근 후 30분,<br />나만의 충전 루틴을 만들어요
            </template>
            <template v-else>
              오늘도 수고한 하루,<br />집 가는 길에 잠깐 쉬어가요
            </template>
          </h2>

          <p class="auth-brand-sub">
            평소 출퇴근 동선과 오늘의 남은 체력에 맞춰 우회 부담 없는 저녁 코스를 추천해 드립니다.
          </p>

          <div class="auth-mascot-card">
            <img
              :src="isSignup ? '/images/bb_mascot/bb_coffee.png' : '/images/bb_mascot/bb_basic.png'"
              alt="빳대리 마스코트"
              class="auth-mascot-img"
            />
            <div class="auth-mascot-meta">
              <div class="auth-chip-row">
                <span class="auth-mini-chip">역삼 → 잠실</span>
                <span class="auth-mini-chip is-green">우회 +2분</span>
              </div>
              <strong>
                {{
                  isSignup && form.nickname.trim()
                    ? `${form.nickname.trim()}님, 칼퇴 후 충전 코스 준비해 둘게요!`
                    : "퇴근길 카페·맛집·공연까지 한 번에 추천!"
                }}
              </strong>
            </div>
          </div>

          <ul class="auth-perks">
            <li>
              <MapPin :size="15" :stroke-width="2.2" />
              <span>출퇴근 동선 저장 & 10초 만에 3가지 코스 비교</span>
            </li>
            <li>
              <Sparkles :size="15" :stroke-width="2.2" />
              <span>AI 빳대리와 퇴근길·주말 코스 맞춤 대화</span>
            </li>
            <li>
              <CalendarDays :size="15" :stroke-width="2.2" />
              <span>월간 충전 캘린더로 나만의 리프레시 기록</span>
            </li>
          </ul>
        </div>

        <div class="auth-brand-foot">
          <span>Bbattery · 직장인 퇴근길 충전 코스 플래너</span>
        </div>
      </aside>

      <!-- Right Auth Form Panel -->
      <section class="auth-form-panel">
        <div class="auth-mobile-head">
          <RouterLink to="/welcome" class="auth-mobile-back">
            <ArrowLeft :size="16" :stroke-width="2.2" />
          </RouterLink>
          <RouterLink to="/welcome">
            <img src="/images/bb_logo.png" alt="빳대리" class="auth-mobile-logo" />
          </RouterLink>
          <span style="width: 32px"></span>
        </div>

        <div class="auth-card">
          <!-- Mode Tabs -->
          <div class="auth-tabs" role="tablist" aria-label="계정 메뉴">
            <button
              type="button"
              role="tab"
              :aria-selected="!isSignup"
              class="auth-tab"
              :class="{ active: !isSignup }"
              @click="switchMode('/login')"
            >
              로그인
            </button>
            <button
              type="button"
              role="tab"
              :aria-selected="isSignup"
              class="auth-tab"
              :class="{ active: isSignup }"
              @click="switchMode('/signup')"
            >
              회원가입
            </button>
          </div>

          <div class="auth-head">
            <h1>{{ isSignup ? "계정 만들기" : "다시 오셨네요!" }}</h1>
            <p>
              {{
                isSignup
                  ? "이메일로 간편하게 가입하고 퇴근 코스를 추천받아 보세요."
                  : "저장된 출퇴근 동선과 월간 충전 기록을 이어서 볼 수 있어요."
              }}
            </p>
          </div>

          <form class="auth-form" @submit.prevent="submit" novalidate>
            <!-- Email -->
            <div class="auth-field">
              <label for="auth-email">이메일</label>
              <div class="auth-input-wrap">
                <Mail :size="16" :stroke-width="2" class="auth-input-icon" />
                <input
                  id="auth-email"
                  v-model="form.email"
                  type="email"
                  autocomplete="email"
                  placeholder="name@company.com"
                  maxlength="190"
                  required
                />
              </div>
            </div>

            <!-- Nickname (Signup only) -->
            <div v-if="isSignup" class="auth-field">
              <div class="auth-label-row">
                <label for="auth-nick">닉네임</label>
                <span class="auth-opt">선택 · 미입력 시 ‘직장인’</span>
              </div>
              <div class="auth-input-wrap">
                <User :size="16" :stroke-width="2" class="auth-input-icon" />
                <input
                  id="auth-nick"
                  v-model="form.nickname"
                  type="text"
                  maxlength="40"
                  placeholder="예: 빳대리, 지민"
                />
              </div>
            </div>

            <!-- Password -->
            <div class="auth-field">
              <label for="auth-pw">비밀번호</label>
              <div class="auth-input-wrap">
                <Lock :size="16" :stroke-width="2" class="auth-input-icon" />
                <input
                  id="auth-pw"
                  v-model="form.password"
                  :type="showPassword ? 'text' : 'password'"
                  :autocomplete="isSignup ? 'new-password' : 'current-password'"
                  :placeholder="isSignup ? '8자 이상 입력해 주세요' : '비밀번호 입력'"
                  required
                />
                <button
                  type="button"
                  class="auth-eye-btn"
                  :aria-label="showPassword ? '비밀번호 숨기기' : '비밀번호 보기'"
                  @click="showPassword = !showPassword"
                >
                  <EyeOff v-if="showPassword" :size="16" :stroke-width="2" />
                  <Eye v-else :size="16" :stroke-width="2" />
                </button>
              </div>

              <!-- Live password strength bar on signup -->
              <div v-if="isSignup && form.password" class="auth-strength">
                <div class="auth-strength-bars">
                  <span
                    v-for="n in 3"
                    :key="n"
                    class="auth-strength-seg"
                    :style="{
                      background: n <= passwordStrength.score ? passwordStrength.color : '#e2e8f0',
                    }"
                  ></span>
                </div>
                <span class="auth-strength-label" :style="{ color: passwordStrength.color }">
                  {{ passwordStrength.label }}
                </span>
              </div>
            </div>

            <!-- Confirm Password (Signup only) -->
            <div v-if="isSignup" class="auth-field">
              <label for="auth-pw-confirm">비밀번호 확인</label>
              <div class="auth-input-wrap" :class="{ 'is-error': passwordMismatch }">
                <ShieldCheck :size="16" :stroke-width="2" class="auth-input-icon" />
                <input
                  id="auth-pw-confirm"
                  v-model="form.passwordConfirm"
                  :type="showPasswordConfirm ? 'text' : 'password'"
                  autocomplete="new-password"
                  placeholder="비밀번호를 한 번 더 입력해 주세요"
                  required
                />
                <button
                  type="button"
                  class="auth-eye-btn"
                  :aria-label="showPasswordConfirm ? '비밀번호 숨기기' : '비밀번호 보기'"
                  @click="showPasswordConfirm = !showPasswordConfirm"
                >
                  <EyeOff v-if="showPasswordConfirm" :size="16" :stroke-width="2" />
                  <Eye v-else :size="16" :stroke-width="2" />
                </button>
              </div>
              <small v-if="passwordMismatch" class="auth-field-err">
                비밀번호가 서로 일치하지 않아요.
              </small>
              <small
                v-else-if="form.passwordConfirm && !passwordMismatch"
                class="auth-field-ok"
              >
                <CheckCircle2 :size="12" :stroke-width="2.4" />
                <span>비밀번호가 일치해요.</span>
              </small>
            </div>

            <!-- Terms Agreement (Signup only) -->
            <div v-if="isSignup" class="auth-terms">
              <label class="auth-check-row">
                <input v-model="form.agreeTerms" type="checkbox" />
                <span>
                  <strong class="is-req">[필수]</strong> 서비스 이용약관 및 개인정보 처리방침 동의
                </span>
                <button
                  type="button"
                  class="auth-terms-toggle"
                  @click.prevent="showTermsSummary = !showTermsSummary"
                >
                  {{ showTermsSummary ? "닫기" : "보기" }}
                </button>
              </label>

              <div v-if="showTermsSummary" class="auth-terms-box">
                이메일·닉네임·출퇴근 위치 정보는 맞춤 퇴근 코스 추천 및 월간 충전 기록 저장 용도로만
                사용되며, 마이페이지에서 언제든지 즉시 탈퇴 및 삭제할 수 있습니다.
              </div>

              <label class="auth-check-row is-opt">
                <input v-model="form.agreeMarketing" type="checkbox" />
                <span>[선택] 퇴근길 추천 테마 및 신규 기능 소식 받기</span>
              </label>
            </div>

            <!-- Error Alert -->
            <p v-if="error" class="auth-error-box" role="alert">{{ error }}</p>

            <!-- Primary Submit -->
            <button type="submit" class="auth-submit-btn" :disabled="busy || (isSignup && !canSubmit)">
              <span>
                {{
                  busy
                    ? isSignup
                      ? "가입하는 중…"
                      : "로그인하는 중…"
                    : isSignup
                      ? "가입하고 시작하기"
                      : "로그인"
                }}
              </span>
              <ArrowRight v-if="!busy" :size="16" :stroke-width="2.3" />
            </button>
          </form>

          <div class="auth-footer-switch">
            <template v-if="isSignup">
              <span>이미 계정이 있으신가요?</span>
              <button type="button" class="auth-switch-link" @click="switchMode('/login')">
                로그인하기
              </button>
            </template>
            <template v-else>
              <span>빳대리가 처음이신가요?</span>
              <button type="button" class="auth-switch-link" @click="switchMode('/signup')">
                회원가입하기
              </button>
            </template>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.auth-page {
  min-height: 100vh;
  background: #f7f8f6;
  display: flex;
  align-items: stretch;
}

.auth-shell {
  width: 100%;
  display: grid;
  grid-template-columns: minmax(380px, 46%) 1fr;
  min-height: 100vh;
}

/* Left Brand Showcase */
.auth-brand-panel {
  background:
    radial-gradient(circle at 85% 18%, rgba(52, 211, 153, 0.25), transparent 46%),
    linear-gradient(155deg, #092c1e 0%, #0f5639 58%, #10784e 100%);
  color: #ffffff;
  padding: 36px 44px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 32px;
}

.auth-brand-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.auth-back-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 7px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.12);
  color: #ecfdf5;
  font-size: 13px;
  font-weight: 700;
  text-decoration: none;
  transition: background 0.15s ease;
}

.auth-back-link:hover {
  background: rgba(255, 255, 255, 0.2);
}

.auth-brand-logo {
  height: 28px;
  width: auto;
  filter: brightness(0) invert(1);
}

.auth-brand-body {
  display: flex;
  flex-direction: column;
  gap: 20px;
  width: 100%;
  max-width: 460px;
  margin: 0 auto;
}

.auth-brand-pill {
  align-self: flex-start;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 13px;
  border-radius: 999px;
  background: rgba(52, 211, 153, 0.2);
  border: 1px solid rgba(110, 231, 183, 0.35);
  color: #a7f3d0;
  font-size: 12.5px;
  font-weight: 800;
}

.auth-brand-body h2 {
  margin: 0;
  color: #ffffff;
  font-size: clamp(28px, 3vw, 38px);
  font-weight: 900;
  line-height: 1.26;
  letter-spacing: -0.025em;
  word-break: keep-all;
}

.auth-brand-sub {
  margin: 0;
  font-size: 15px;
  line-height: 1.62;
  color: rgba(236, 253, 245, 0.86);
  word-break: keep-all;
}

.auth-mascot-card {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 18px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.12);
  border: 1px solid rgba(255, 255, 255, 0.18);
  backdrop-filter: blur(10px);
}

.auth-mascot-img {
  width: 74px;
  height: 74px;
  object-fit: contain;
  flex-shrink: 0;
}

.auth-mascot-meta {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.auth-chip-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.auth-mini-chip {
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.16);
  font-size: 11px;
  font-weight: 700;
  color: #ecfdf5;
}

.auth-mini-chip.is-green {
  background: #34d399;
  color: #064e3b;
}

.auth-mascot-meta strong {
  color: #ffffff;
  font-size: 14px;
  font-weight: 700;
  line-height: 1.45;
  word-break: keep-all;
}

.auth-perks {
  list-style: none;
  margin: 4px 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.auth-perks li {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13.5px;
  font-weight: 600;
  color: rgba(236, 253, 245, 0.9);
}

.auth-perks svg {
  color: #6ee7b7;
  flex-shrink: 0;
}

.auth-brand-foot {
  font-size: 12px;
  color: rgba(236, 253, 245, 0.55);
}

/* Right Form Panel */
.auth-form-panel {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 32px 24px;
}

.auth-mobile-head {
  display: none;
}

.auth-card {
  width: 100%;
  max-width: 430px;
  background: #ffffff;
  border: 1px solid var(--border);
  border-radius: 24px;
  padding: 28px;
  box-shadow: 0 14px 36px rgba(15, 23, 35, 0.06);
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.auth-tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  padding: 4px;
  border-radius: 12px;
  background: var(--surface-subtle);
}

.auth-tab {
  height: 38px;
  border-radius: 9px;
  border: none;
  background: transparent;
  color: var(--text-secondary);
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease, box-shadow 0.15s ease;
}

.auth-tab.active {
  background: #ffffff;
  color: var(--primary);
  box-shadow: 0 2px 6px rgba(15, 23, 35, 0.08);
}

.auth-head h1 {
  margin: 0 0 6px;
  font-size: 24px;
  font-weight: 900;
  letter-spacing: -0.025em;
}

.auth-head p {
  margin: 0;
  font-size: 13.5px;
  color: var(--text-secondary);
  line-height: 1.5;
  word-break: keep-all;
}

.auth-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.auth-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.auth-field label {
  font-size: 13px;
  font-weight: 700;
  color: var(--text-primary);
}

.auth-label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.auth-opt {
  font-size: 11.5px;
  color: var(--text-muted);
}

.auth-input-wrap {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 46px;
  padding: 0 12px;
  border-radius: 12px;
  border: 1.5px solid var(--border-strong);
  background: #ffffff;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.auth-input-wrap:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px rgba(15, 107, 70, 0.12);
}

.auth-input-wrap.is-error {
  border-color: #ef4444;
}

.auth-input-icon {
  color: var(--text-muted);
  flex-shrink: 0;
}

.auth-input-wrap input {
  flex: 1;
  border: none;
  outline: none;
  background: transparent;
  font-size: 14.5px;
  color: var(--text-primary);
  min-width: 0;
}

.auth-eye-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border: none;
  background: transparent;
  color: var(--text-muted);
  cursor: pointer;
  border-radius: 6px;
}

.auth-eye-btn:hover {
  color: var(--text-primary);
  background: var(--surface-subtle);
}

.auth-strength {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.auth-strength-bars {
  flex: 1;
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 4px;
}

.auth-strength-seg {
  height: 4px;
  border-radius: 99px;
  transition: background 0.2s ease;
}

.auth-strength-label {
  font-size: 11.5px;
  font-weight: 700;
}

.auth-field-err {
  font-size: 12px;
  font-weight: 600;
  color: #dc2626;
}

.auth-field-ok {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  font-weight: 600;
  color: #059669;
}

/* Terms */
.auth-terms {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px;
  border-radius: 12px;
  background: #f8faf9;
  border: 1px solid var(--border);
}

.auth-check-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text-primary);
  cursor: pointer;
}

.auth-check-row.is-opt {
  color: var(--text-secondary);
  font-weight: 500;
}

.auth-check-row input[type="checkbox"] {
  width: 16px;
  height: 16px;
  accent-color: var(--primary);
  flex-shrink: 0;
}

.is-req {
  color: var(--primary);
  font-weight: 800;
}

.auth-terms-toggle {
  margin-left: auto;
  border: none;
  background: transparent;
  color: var(--text-muted);
  font-size: 11.5px;
  font-weight: 700;
  text-decoration: underline;
  cursor: pointer;
}

.auth-terms-box {
  padding: 9px 10px;
  border-radius: 8px;
  background: #ffffff;
  border: 1px solid var(--border);
  font-size: 11.5px;
  line-height: 1.5;
  color: var(--text-secondary);
}

.auth-error-box {
  margin: 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #b91c1c;
  font-size: 13px;
  font-weight: 600;
}

.auth-submit-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 48px;
  border-radius: 13px;
  border: none;
  background: linear-gradient(135deg, #10b981 0%, #0f6b46 100%);
  color: #ffffff;
  font-size: 15px;
  font-weight: 800;
  cursor: pointer;
  box-shadow: 0 8px 20px rgba(15, 107, 70, 0.24);
  transition: transform 0.12s ease, opacity 0.15s ease;
}

.auth-submit-btn:hover:not(:disabled) {
  transform: translateY(-1px);
}

.auth-submit-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
  box-shadow: none;
}

.auth-footer-switch {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding-top: 12px;
  border-top: 1px solid var(--border);
  font-size: 13px;
  color: var(--text-secondary);
}

.auth-switch-link {
  border: none;
  background: transparent;
  color: var(--primary);
  font-size: 13px;
  font-weight: 800;
  cursor: pointer;
  padding: 0;
}

.auth-switch-link:hover {
  text-decoration: underline;
}

@media (max-width: 900px) {
  .auth-shell {
    grid-template-columns: 1fr;
  }
  .auth-brand-panel {
    display: none;
  }
  .auth-form-panel {
    justify-content: flex-start;
    padding: 18px 16px 40px;
    gap: 16px;
  }
  .auth-mobile-head {
    width: 100%;
    max-width: 430px;
    display: flex;
    align-items: center;
    justify-content: space-between;
  }
  .auth-mobile-back {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 34px;
    height: 34px;
    border-radius: 10px;
    background: #ffffff;
    border: 1px solid var(--border);
    color: var(--text-primary);
  }
  .auth-mobile-logo {
    height: 26px;
    width: auto;
  }
  .auth-card {
    padding: 22px 18px;
  }
}
</style>
