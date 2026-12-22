<script setup>
import AddressField from "./AddressField.vue";
import RouteMap from "./RouteMap.vue";
import { ref, reactive, computed, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  useApp,
  useAction,
  seoulDate,
  modes,
  states,
  batteryTone,
  shortStation,
  lineColor,
} from "./store";
import {
  ArrowRight,
  TrainFront,
  Car,
  Footprints,
  Check,
  ArrowLeftRight,
  LogOut,
  Pencil,
  Zap,
  CalendarCheck2,
  Compass,
  Sparkles,
  Volume2,
  VolumeX,
  ChevronRight,
  Clock,
  Award,
  ExternalLink,
} from "lucide-vue-next";

const s = useApp(),
  route = useRoute(),
  router = useRouter(),
  { busy, error, run } = useAction();

const transportOptions = [
  { key: "TRANSIT", label: "대중교통", icon: TrainFront },
  { key: "CAR", label: "자차", icon: Car },
  { key: "WALK", label: "도보·자전거", icon: Footprints },
];

const avoidOptions = [
  { key: "WAITING", label: "웨이팅 긴 곳", apiCategory: "FOOD" },
  { key: "NOISY_BAR", label: "시끄러운 술집", apiCategory: "RESTAURANT" },
  { key: "TRANSFERS", label: "환승 많은 동선", apiCategory: null },
  { key: "OUTDOOR_COLD", label: "야외/추운 곳", apiCategory: "OUTDOOR" },
];

const form = reactive({
  work: null,
  home: null,
  nickname: s.user?.nickname || "",
  transport: "TRANSIT",
  avoidTags: [],
});

const initialSnapshot = ref("");
const monthlyCompleted = ref(0);
const totalRequests = ref(0);
const confirmedCount = ref(0);
const recentPlans = ref([]);
const loadingDashboard = ref(false);
const editingProfile = ref(false);
const showWithdrawModal = ref(false);
const savedAvoidTags = ref([]);

const soundEnabled = ref(
  (() => {
    try {
      return localStorage.getItem("bb_sound") !== "0";
    } catch {
      return true;
    }
  })(),
);

function toggleSoundPref() {
  soundEnabled.value = !soundEnabled.value;
  try {
    localStorage.setItem("bb_sound", soundEnabled.value ? "1" : "0");
  } catch {
    /* ignore */
  }
  s.notify(soundEnabled.value ? "마스코트 효과음을 켰어요." : "마스코트 효과음을 껐어요.");
}

function shortLine(lineName) {
  if (!lineName) return "";
  return lineName.replace(/^수도권\s*/, "").replace(/^서울\s*/, "");
}

function stationWithSuffix(name) {
  if (s.commute?.isPlace) return name;
  if (!name) return "";
  const base = shortStation(name);
  return base.endsWith("역") ? base : base + "역";
}

function avoidStorageKey() {
  return "bbattery.avoidTags." + (s.user?.userId || "anon");
}

function snapshotOfForm() {
  return JSON.stringify({
    workId: form.work?.stationId ?? null,
    homeId: form.home?.stationId ?? null,
    transport: form.transport,
    avoidTags: [...form.avoidTags].sort(),
  });
}

const isCommuteDirty = computed(
  () => initialSnapshot.value !== "" && snapshotOfForm() !== initialSnapshot.value,
);

const canSaveCommute = computed(
  () => !!form.work && !!form.home && (isCommuteDirty.value || s.commute?.isPlace) && !busy.value,
);

const isNicknameDirty = computed(
  () =>
    form.nickname.trim().length > 0 &&
    form.nickname.trim() !== (s.user?.nickname || ""),
);

const activeTransport = computed(
  () =>
    transportOptions.find((t) => t.key === form.transport) ?? transportOptions[0],
);

const stationSteps = computed(() => [
  ...(form.work ? [{ ...form.work, stepNo: "직장" }] : []),
  ...(form.home ? [{ ...form.home, stepNo: "집" }] : []),
]);

const commuteShortSummary = computed(() => {
  const work = s.commute?.workStation?.name;
  const home = s.commute?.homeStation?.name;
  if (!work || !home) return "출퇴근 동선 미설정";
  if (s.commute?.isPlace) return `${work} → ${home} 출퇴근러`;
  return `${shortStation(work)} → ${shortStation(home)} 출퇴근러`;
});

const tone = computed(() => batteryTone(s.battery));

const rechargeLevel = computed(() => {
  const n = monthlyCompleted.value;
  if (n >= 12) return { lv: 4, title: "워라밸 마스터", next: 12, pct: 100, hint: "최고 등급 달성!" };
  if (n >= 6) return { lv: 3, title: "프로 칼퇴러", next: 12, pct: Math.round((n / 12) * 100), hint: `다음 등급까지 ${12 - n}회` };
  if (n >= 2) return { lv: 2, title: "퇴근길 탐험가", next: 6, pct: Math.round((n / 6) * 100), hint: `다음 등급까지 ${6 - n}회` };
  return { lv: 1, title: "새싹 충전러", next: 2, pct: Math.round((n / 2) * 100), hint: `다음 등급까지 ${2 - n}회` };
});

const savedAvoidLabels = computed(() =>
  savedAvoidTags.value
    .map((k) => avoidOptions.find((o) => o.key === k)?.label)
    .filter(Boolean),
);

function formatShortDate(iso) {
  if (!iso) return "";
  try {
    return new Intl.DateTimeFormat("ko-KR", {
      timeZone: "Asia/Seoul",
      month: "numeric",
      day: "numeric",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
    }).format(new Date(iso));
  } catch {
    return "";
  }
}

function toggleAvoidTag(key) {
  if (key === "NONE") {
    form.avoidTags = [];
    return;
  }
  if (form.avoidTags.includes(key)) {
    form.avoidTags = form.avoidTags.filter((k) => k !== key);
  } else {
    form.avoidTags = [...form.avoidTags, key];
  }
}

function mapTagsToApiCategory(tags) {
  for (const key of tags) {
    const found = avoidOptions.find((opt) => opt.key === key);
    if (found?.apiCategory) return found.apiCategory;
  }
  return null;
}

onMounted(() => {
  if (route.path === "/commute") {
    run(async () => {
      const [current] = await Promise.all([
        s.api("/users/me/commute").catch((e) => {
          if (e.code !== "COMMUTE_NOT_FOUND") throw e;
          return null;
        }),
        s.loadCommute(),
      ]);
      if (current) {
        form.work = current.workStation;
        form.home = current.homeStation;
        form.transport = current.transport || "TRANSIT";
        try {
          const savedTags = JSON.parse(
            localStorage.getItem(avoidStorageKey()) || "[]",
          );
          if (Array.isArray(savedTags) && savedTags.length) {
            form.avoidTags = savedTags;
          } else if (current.avoidCategory) {
            const matched = avoidOptions.find(
              (o) => o.apiCategory === current.avoidCategory,
            );
            form.avoidTags = matched ? [matched.key] : [];
          }
        } catch {
          form.avoidTags = [];
        }
      }
      initialSnapshot.value = snapshotOfForm();
    });
  } else if (route.path === "/account") {
    form.nickname = s.user?.nickname || "";
    try {
      const parsed = JSON.parse(localStorage.getItem(avoidStorageKey()) || "[]");
      if (Array.isArray(parsed)) savedAvoidTags.value = parsed;
    } catch {
      savedAvoidTags.value = [];
    }

    const month = seoulDate().slice(0, 7);
    loadingDashboard.value = true;
    Promise.allSettled([
      s.loadCommute(),
      s.api("/calendar?month=" + month),
      s.api("/plan-requests?limit=20"),
    ])
      .then(([, calRes, reqRes]) => {
        if (calRes.status === "fulfilled" && Array.isArray(calRes.value?.items)) {
          monthlyCompleted.value = calRes.value.items.length;
        }
        if (reqRes.status === "fulfilled" && Array.isArray(reqRes.value?.items)) {
          const items = reqRes.value.items;
          totalRequests.value = items.length;
          confirmedCount.value = items.filter((i) => i.state === "CONFIRMED").length;
          recentPlans.value = items.slice(0, 3);
        }
      })
      .finally(() => {
        loadingDashboard.value = false;
      });
  }
});

function submit() {
  run(async () => {
    if (route.path === "/commute") {
      if (!form.work || !form.home)
        throw Error("직장과 집 근처 역을 모두 선택해 주세요.");
      await s.api("/users/me/commute", "PUT", {
        workStationId: form.work.stationId,
        homeStationId: form.home.stationId,
        transport: form.transport,
        avoidCategory: mapTagsToApiCategory(form.avoidTags),
      });
      try {
        localStorage.setItem(avoidStorageKey(), JSON.stringify(form.avoidTags));
      } catch {
        /* ignore storage quota */
      }
      await s.loadCommute().catch(() => {});
      initialSnapshot.value = snapshotOfForm();
      s.notify("출퇴근 동선을 저장했습니다.");
      router.push("/");
    } else {
      const trimmed = form.nickname.trim();
      if (!trimmed) throw Error("닉네임을 입력해 주세요.");
      s.user = await s.api("/users/me", "PATCH", { nickname: trimmed });
      form.nickname = s.user.nickname;
      editingProfile.value = false;
      s.notify("프로필을 저장했습니다.");
    }
  });
}

function exit(remove) {
  run(async () => {
    await s.api(
      remove ? "/users/me" : "/auth/logout",
      remove ? "DELETE" : "POST",
    );
    showWithdrawModal.value = false;
    s.session(null);
    try {
      sessionStorage.removeItem("bb_guest_browse");
    } catch {
      /* ignore */
    }
    router.replace("/welcome");
    s.notify(remove ? "회원 탈퇴를 완료했습니다." : "로그아웃했습니다.");
  });
}
</script>

<template>
  <!-- 출퇴근 동선 설정 (/commute) -->
  <div v-if="route.path === '/commute'" class="commute-layout">
    <section class="card commute-card">
      <div class="commute-header">
        <span class="eyebrow">퇴근길 맞춤 기준</span>
        <h1>출퇴근 동선 설정</h1>
        <p>직장에서 집으로 향하는 경로에 맞춰 동선 이탈이 적은 코스를 추천해 드려요.</p>
      </div>

      <div class="commute-preview" aria-live="polite">
        <div class="preview-node">
          <span class="preview-role">직장</span>
          <div class="preview-station">
            <span
              v-if="form.work"
              class="line-dot"
              :style="{ backgroundColor: lineColor(form.work.lineName) }"
            ></span>
            <strong>{{ form.work ? shortStation(form.work.name) : "미선택" }}</strong>
            <small v-if="form.work?.lineName">
              ({{ shortLine(form.work.lineName) }})
            </small>
          </div>
        </div>

        <div class="preview-connector" aria-hidden="true">
          <span class="preview-line"></span>
          <span class="preview-mode-pill">
            <component :is="activeTransport.icon" :size="13" :stroke-width="2.1" />
            <span>{{ activeTransport.label }}</span>
          </span>
          <span class="preview-line"></span>
          <ArrowRight :size="14" :stroke-width="2.2" class="preview-arrow" />
        </div>

        <div class="preview-node is-right">
          <span class="preview-role">집</span>
          <div class="preview-station">
            <span
              v-if="form.home"
              class="line-dot"
              :style="{ backgroundColor: lineColor(form.home.lineName) }"
            ></span>
            <strong>{{ form.home ? shortStation(form.home.name) : "미선택" }}</strong>
            <small v-if="form.home?.lineName">
              ({{ shortLine(form.home.lineName) }})
            </small>
          </div>
        </div>
      </div>

      <form class="commute-form" @submit.prevent="submit">
        <div class="station-fields">
          <AddressField
            title="직장"
            kind="work"
            placeholder="직장 근처 역 검색 (예: 역삼)"
            v-model="form.work"
          />
          <AddressField
            title="집"
            kind="home"
            placeholder="집 근처 역 검색 (예: 중계)"
            v-model="form.home"
          />
        </div>

        <div class="commute-section">
          <span class="commute-section-label">주 이동 수단</span>
          <div class="transport-grid" role="radiogroup" aria-label="주 이동 수단">
            <button
              type="button"
              role="radio"
              v-for="opt in transportOptions"
              :key="opt.key"
              class="transport-card"
              :class="{ active: form.transport === opt.key }"
              :aria-checked="form.transport === opt.key"
              @click="form.transport = opt.key"
            >
              <component :is="opt.icon" :size="20" :stroke-width="1.9" aria-hidden="true" />
              <span>{{ opt.label }}</span>
            </button>
          </div>
        </div>

        <div class="commute-section">
          <div class="commute-section-head">
            <span class="commute-section-label">피하고 싶은 장소</span>
            <small class="note">여러 개 선택할 수 있어요</small>
          </div>
          <div class="avoid-chips" role="group" aria-label="피하고 싶은 장소">
            <button
              type="button"
              class="avoid-chip"
              :class="{ active: form.avoidTags.length === 0 }"
              :aria-pressed="form.avoidTags.length === 0"
              @click="toggleAvoidTag('NONE')"
            >
              <Check
                v-if="form.avoidTags.length === 0"
                :size="13"
                :stroke-width="2.5"
                aria-hidden="true"
              />
              <span>선택 안 함</span>
            </button>
            <button
              type="button"
              v-for="opt in avoidOptions"
              :key="opt.key"
              class="avoid-chip"
              :class="{ active: form.avoidTags.includes(opt.key) }"
              :aria-pressed="form.avoidTags.includes(opt.key)"
              @click="toggleAvoidTag(opt.key)"
            >
              <Check
                v-if="form.avoidTags.includes(opt.key)"
                :size="13"
                :stroke-width="2.5"
                aria-hidden="true"
              />
              <span>{{ opt.label }}</span>
            </button>
          </div>
        </div>

        <button :disabled="!canSaveCommute" class="primary full commute-save-btn">
          {{
            busy
              ? "저장하는 중…"
              : isCommuteDirty
                ? "동선 저장하기"
                : s.commute?.isPlace && form.work && form.home
                  ? "이 동선으로 추천받기"
                  : "변경된 내용이 없어요"
          }}
        </button>
      </form>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </section>
    <aside class="station-map">
      <RouteMap :steps="stationSteps" commute />
    </aside>
  </div>

  <!-- 고도화된 마이페이지 대시보드 (/account) -->
  <div v-else class="mp-dashboard">
    <div class="mp-page-head">
      <div>
        <span class="eyebrow">MY BATTERY</span>
        <h1>마이페이지</h1>
      </div>
      <RouterLink to="/records" class="mp-head-link">
        <CalendarCheck2 :size="15" :stroke-width="2.1" />
        <span>월간 충전 기록</span>
      </RouterLink>
    </div>

    <!-- 1. 프로필 & 충전 등급 히어로 카드 -->
    <section class="card mp-hero-card">
      <div class="mp-hero-top">
        <div class="mp-identity">
          <div class="mp-avatar-wrap">
            <span class="mp-avatar">{{ s.user?.nickname?.slice(0, 1) || "빳" }}</span>
            <span class="mp-lv-dot">Lv.{{ rechargeLevel.lv }}</span>
          </div>
          <div class="mp-identity-copy">
            <div class="mp-name-row">
              <h2>{{ s.user?.nickname }}님</h2>
              <span class="mp-rank-chip">
                <Award :size="12" :stroke-width="2.3" />
                <span>{{ rechargeLevel.title }}</span>
              </span>
            </div>
            <p class="mp-email" v-if="s.user?.email">{{ s.user.email }}</p>
            <p class="mp-subline">{{ commuteShortSummary }}</p>
          </div>
        </div>

        <button
          type="button"
          class="btn-neutral mp-edit-btn"
          @click="
            editingProfile = !editingProfile;
            form.nickname = s.user?.nickname || '';
            error = '';
          "
        >
          <Pencil :size="13" :stroke-width="2.1" aria-hidden="true" />
          <span>{{ editingProfile ? "닫기" : "프로필 수정" }}</span>
        </button>
      </div>

      <!-- 충전 등급 진행 바 -->
      <div class="mp-level-bar">
        <div class="mp-level-meta">
          <span>이번 달 충전 <strong>{{ monthlyCompleted }}회</strong></span>
          <small>{{ rechargeLevel.hint }}</small>
        </div>
        <div class="mp-progress-track">
          <div class="mp-progress-fill" :style="{ width: rechargeLevel.pct + '%' }"></div>
        </div>
      </div>

      <!-- 닉네임 인라인 수정 폼 -->
      <form v-if="editingProfile" class="profile-edit-form" @submit.prevent="submit">
        <label class="profile-edit-label">
          <span>닉네임 변경</span>
          <div class="profile-edit-row">
            <input
              v-model="form.nickname"
              required
              maxlength="40"
              placeholder="사용할 닉네임을 입력하세요"
            />
            <button class="primary profile-save-btn" :disabled="busy || !isNicknameDirty">
              {{ busy ? "저장 중…" : "저장" }}
            </button>
          </div>
        </label>
      </form>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </section>

    <!-- 2. 내 충전 현황 KPI 4칸 -->
    <section class="mp-kpi-grid" aria-label="내 충전 활동 요약">
      <RouterLink to="/records" class="mp-kpi-card">
        <span class="mp-kpi-label">이번 달 충전 완료</span>
        <strong class="mp-kpi-value">{{ monthlyCompleted }}<small>회</small></strong>
        <span class="mp-kpi-foot">캘린더 보기 →</span>
      </RouterLink>

      <RouterLink to="/records" class="mp-kpi-card">
        <span class="mp-kpi-label">확정된 일정</span>
        <strong class="mp-kpi-value">{{ confirmedCount }}<small>건</small></strong>
        <span class="mp-kpi-foot">예정된 퇴근 코스</span>
      </RouterLink>

      <div class="mp-kpi-card">
        <span class="mp-kpi-label">누적 추천 코스</span>
        <strong class="mp-kpi-value">{{ totalRequests }}<small>건</small></strong>
        <span class="mp-kpi-foot">최근 20건 기준</span>
      </div>

      <RouterLink to="/" class="mp-kpi-card is-battery">
        <span class="mp-kpi-label">현재 내 배터리</span>
        <strong class="mp-kpi-value" :style="{ color: tone.color }">
          {{ s.battery }}<small>%</small>
        </strong>
        <span class="mp-kpi-foot">{{ tone.label }} · 홈에서 조절</span>
      </RouterLink>
    </section>

    <!-- 3. 출퇴근 동선 & 서비스 환경 설정 -->
    <section class="card mp-section-card">
      <div class="mp-card-head">
        <h3>출퇴근 동선 & 추천 환경</h3>
        <RouterLink class="mp-inline-action" to="/place-commute">
          <span>{{ s.commute ? "동선 수정" : "동선 설정" }}</span>
          <ChevronRight :size="14" :stroke-width="2.2" />
        </RouterLink>
      </div>

      <div class="mp-commute-box">
        <span class="icon-circle icon-circle--emerald" aria-hidden="true">
          <ArrowLeftRight :size="18" :stroke-width="2" />
        </span>
        <div class="mp-commute-body">
          <template v-if="s.commute?.workStation && s.commute?.homeStation">
            <div class="mp-route-visual">
              <span class="mp-station-tag">
                <span
                  class="line-dot"
                  :style="{ backgroundColor: lineColor(s.commute.workStation.lineName) }"
                ></span>
                <strong>{{ stationWithSuffix(s.commute.workStation.name) }}</strong>
              </span>
              <ArrowRight :size="13" :stroke-width="2.3" />
              <span class="mp-station-tag">
                <span
                  class="line-dot"
                  :style="{ backgroundColor: lineColor(s.commute.homeStation.lineName) }"
                ></span>
                <strong>{{ stationWithSuffix(s.commute.homeStation.name) }}</strong>
              </span>
              <span class="mp-mode-chip">{{ modes[s.commute.transport ?? "WALK"] }}</span>
            </div>
            <div v-if="savedAvoidLabels.length" class="mp-avoid-row">
              <span class="mp-avoid-label">피하는 조건:</span>
              <span v-for="lbl in savedAvoidLabels" :key="lbl" class="mp-avoid-pill">
                {{ lbl }}
              </span>
            </div>
          </template>
          <p v-else class="note" style="margin: 0">
            출퇴근 동선을 등록하면 평소 귀가 경로 위에서 우회 부담 없는 코스를 추천받을 수 있어요.
          </p>
        </div>
      </div>

      <!-- 마스코트 효과음 토글 -->
      <div class="mp-pref-row">
        <div class="mp-pref-left">
          <span class="mp-pref-icon">
            <Volume2 v-if="soundEnabled" :size="16" :stroke-width="2.1" />
            <VolumeX v-else :size="16" :stroke-width="2.1" />
          </span>
          <div>
            <strong>3D 빳대리 효과음</strong>
            <p class="note" style="margin: 2px 0 0">홈 화면 마스코트 터치·결재 효과음을 켜거나 끌 수 있어요.</p>
          </div>
        </div>
        <button
          type="button"
          role="switch"
          :aria-checked="soundEnabled"
          class="mp-switch"
          :class="{ 'is-on': soundEnabled }"
          @click="toggleSoundPref"
        >
          <span class="mp-switch-knob"></span>
        </button>
      </div>
    </section>

    <!-- 4. 최근 추천받은 코스 -->
    <section class="card mp-section-card">
      <div class="mp-card-head">
        <h3>최근 퇴근 코스</h3>
        <RouterLink class="mp-inline-action" to="/records">
          <span>전체 기록</span>
          <ChevronRight :size="14" :stroke-width="2.2" />
        </RouterLink>
      </div>

      <div v-if="loadingDashboard" class="mp-recent-empty">최근 기록을 불러오는 중…</div>

      <div v-else-if="recentPlans.length" class="mp-recent-list">
        <RouterLink
          v-for="item in recentPlans"
          :key="item.requestId"
          :to="'/plans/' + item.requestId"
          class="mp-recent-item"
        >
          <div class="mp-recent-left">
            <span class="mp-state-pill" :class="'is-' + String(item.state || '').toLowerCase()">
              {{ states[item.state] || item.state }}
            </span>
            <div class="mp-recent-meta">
              <strong>{{ item.contextType === "WEEKEND" ? "주말 맞춤 코스" : "평일 퇴근 충전 코스" }}</strong>
              <span>
                <Clock :size="11" :stroke-width="2.1" />
                {{ formatShortDate(item.createdAt) }}
              </span>
            </div>
          </div>
          <ChevronRight :size="16" :stroke-width="2" class="mp-recent-arrow" />
        </RouterLink>
      </div>

      <div v-else class="mp-recent-empty">
        <p>아직 추천받은 퇴근 코스가 없어요.</p>
        <div class="mp-empty-actions">
          <RouterLink to="/" class="mp-empty-btn is-primary">
            <Zap :size="14" :stroke-width="2.3" />
            <span>첫 코스 추천받기</span>
          </RouterLink>
          <RouterLink to="/chat" class="mp-empty-btn">
            <Sparkles :size="14" :stroke-width="2.1" />
            <span>AI 채팅으로 물어보기</span>
          </RouterLink>
        </div>
      </div>
    </section>

    <!-- 5. 빠른 바로가기 & 계정 관리 -->
    <section class="card mp-section-card">
      <h3 class="account-card-title">계정 및 서비스</h3>

      <div class="account-action-row">
        <div>
          <strong>서비스 소개 페이지</strong>
          <p class="note">빳대리 주요 기능과 이용 방법을 다시 확인할 수 있어요.</p>
        </div>
        <RouterLink to="/welcome" class="btn-neutral">
          <ExternalLink :size="14" :stroke-width="2" aria-hidden="true" />
          <span>소개 보기</span>
        </RouterLink>
      </div>

      <div class="account-action-row mp-divider-row">
        <div>
          <strong>로그아웃</strong>
          <p class="note">현재 브라우저에서 로그아웃하고 서비스 첫 화면으로 이동해요.</p>
        </div>
        <button type="button" class="btn-neutral" :disabled="busy" @click="exit(false)">
          <LogOut :size="14" :stroke-width="2" aria-hidden="true" />
          <span>로그아웃</span>
        </button>
      </div>

      <div class="danger-zone">
        <div>
          <span class="danger-zone-label">Danger Zone</span>
          <p class="note">
            회원 탈퇴 시 저장된 출퇴근 동선과 모든 충전 기록이 삭제되며 복구할 수 없어요.
          </p>
        </div>
        <button
          type="button"
          class="withdraw-link"
          :disabled="busy"
          @click="showWithdrawModal = true"
        >
          회원 탈퇴
        </button>
      </div>
    </section>

    <!-- 회원 탈퇴 확인 모달 -->
    <div
      v-if="showWithdrawModal"
      class="confirm-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="withdraw-modal-title"
      @click.self="showWithdrawModal = false"
    >
      <div class="card confirm-modal">
        <h3 id="withdraw-modal-title">정말 회원 탈퇴하시겠어요?</h3>
        <p>
          탈퇴하면 로그인 세션이 종료되고, 저장된 출퇴근 동선 및 월간 충전 기록을
          더 이상 조회할 수 없어요.
        </p>
        <div class="confirm-actions">
          <button
            type="button"
            class="outline"
            :disabled="busy"
            @click="showWithdrawModal = false"
          >
            취소
          </button>
          <button
            type="button"
            class="confirm-danger-btn"
            :disabled="busy"
            @click="exit(true)"
          >
            {{ busy ? "처리 중…" : "탈퇴하기" }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.mp-dashboard {
  max-width: 740px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding-bottom: 32px;
}

.mp-page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
}

.mp-page-head h1 {
  margin: 4px 0 0;
  font-size: 26px;
  font-weight: 900;
  letter-spacing: -0.025em;
}

.mp-head-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 13px;
  border-radius: 10px;
  background: var(--accent-soft);
  color: var(--primary);
  font-size: 13px;
  font-weight: 700;
  text-decoration: none;
}

.mp-head-link:hover {
  background: #dcf2e8;
}

/* Profile Hero */
.mp-hero-card {
  display: flex;
  flex-direction: column;
  gap: 16px;
  background: linear-gradient(180deg, #ffffff 0%, #f9fcfa 100%);
}

.mp-hero-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
}

.mp-identity {
  display: flex;
  align-items: center;
  gap: 14px;
}

.mp-avatar-wrap {
  position: relative;
  flex-shrink: 0;
}

.mp-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 58px;
  height: 58px;
  border-radius: 18px;
  background: linear-gradient(135deg, #10b981 0%, #0f6b46 100%);
  color: #ffffff;
  font-size: 22px;
  font-weight: 900;
  box-shadow: 0 8px 18px rgba(15, 107, 70, 0.22);
}

.mp-lv-dot {
  position: absolute;
  bottom: -4px;
  right: -6px;
  padding: 2px 6px;
  border-radius: 999px;
  background: #191f28;
  color: #fde68a;
  font-size: 10px;
  font-weight: 900;
  border: 2px solid #ffffff;
}

.mp-identity-copy {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.mp-name-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.mp-name-row h2 {
  margin: 0;
  font-size: 20px;
  font-weight: 900;
}

.mp-rank-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 9px;
  border-radius: 999px;
  background: var(--accent-soft);
  color: var(--primary);
  font-size: 11.5px;
  font-weight: 800;
}

.mp-email {
  margin: 0;
  font-size: 12.5px;
  color: var(--text-muted);
}

.mp-subline {
  margin: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-secondary);
}

.mp-level-bar {
  padding: 12px 14px;
  border-radius: 14px;
  background: #f3f7f5;
  border: 1px solid #e4ece7;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.mp-level-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12.5px;
  color: var(--text-secondary);
}

.mp-level-meta strong {
  color: var(--primary);
}

.mp-level-meta small {
  font-size: 11.5px;
  font-weight: 700;
  color: var(--text-muted);
}

.mp-progress-track {
  height: 8px;
  border-radius: 999px;
  background: #dce5e0;
  overflow: hidden;
}

.mp-progress-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #10b981 0%, #0f6b46 100%);
  transition: width 0.35s ease;
}

/* KPI Grid */
.mp-kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 10px;
}

.mp-kpi-card {
  background: #ffffff;
  border: 1px solid var(--border);
  border-radius: 16px;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  text-decoration: none;
  color: inherit;
  transition: border-color 0.15s ease, transform 0.12s ease;
}

a.mp-kpi-card:hover {
  border-color: rgba(15, 107, 70, 0.35);
  transform: translateY(-1px);
}

.mp-kpi-label {
  font-size: 11.5px;
  font-weight: 700;
  color: var(--text-muted);
}

.mp-kpi-value {
  font-size: 24px;
  font-weight: 900;
  letter-spacing: -0.03em;
  color: var(--text-primary);
  line-height: 1.2;
}

.mp-kpi-value small {
  font-size: 13px;
  font-weight: 700;
  margin-left: 2px;
  color: var(--text-secondary);
}

.mp-kpi-foot {
  font-size: 11px;
  font-weight: 600;
  color: var(--primary);
}

/* Section Card */
.mp-section-card {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.mp-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.mp-card-head h3 {
  margin: 0;
  font-size: 16px;
  font-weight: 800;
}

.mp-inline-action {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  font-size: 13px;
  font-weight: 700;
  color: var(--primary);
  text-decoration: none;
}

.mp-inline-action:hover {
  text-decoration: underline;
}

.mp-commute-box {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px;
  border-radius: 14px;
  background: #f7f9f8;
  border: 1px solid var(--border);
}

.mp-commute-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.mp-route-visual {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 14px;
}

.mp-station-tag {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.mp-mode-chip {
  padding: 3px 9px;
  border-radius: 999px;
  background: #ffffff;
  border: 1px solid var(--border-strong);
  font-size: 11.5px;
  font-weight: 700;
  color: var(--text-secondary);
}

.mp-avoid-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12px;
}

.mp-avoid-label {
  color: var(--text-muted);
  font-weight: 600;
}

.mp-avoid-pill {
  padding: 2px 8px;
  border-radius: 999px;
  background: #ffffff;
  border: 1px solid var(--border);
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 600;
}

/* Preferences toggle row */
.mp-pref-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding-top: 12px;
  border-top: 1px solid var(--border);
}

.mp-pref-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.mp-pref-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  border-radius: 10px;
  background: var(--surface-subtle);
  color: var(--text-primary);
  flex-shrink: 0;
}

.mp-switch {
  position: relative;
  width: 44px;
  height: 26px;
  border-radius: 999px;
  border: none;
  background: #cbd5e1;
  cursor: pointer;
  padding: 3px;
  transition: background 0.18s ease;
  flex-shrink: 0;
}

.mp-switch.is-on {
  background: var(--primary);
}

.mp-switch-knob {
  display: block;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: #ffffff;
  box-shadow: 0 2px 5px rgba(0, 0, 0, 0.2);
  transition: transform 0.18s ease;
}

.mp-switch.is-on .mp-switch-knob {
  transform: translateX(18px);
}

/* Recent plans */
.mp-recent-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.mp-recent-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border-radius: 14px;
  background: #f8faf9;
  border: 1px solid var(--border);
  text-decoration: none;
  color: inherit;
  transition: border-color 0.15s ease, background 0.15s ease;
}

.mp-recent-item:hover {
  border-color: rgba(15, 107, 70, 0.35);
  background: #f2faf6;
}

.mp-recent-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.mp-state-pill {
  padding: 4px 9px;
  border-radius: 8px;
  font-size: 11px;
  font-weight: 800;
  background: #e2e8f0;
  color: #334155;
  flex-shrink: 0;
}

.mp-state-pill.is-completed {
  background: var(--accent-soft);
  color: var(--primary);
}

.mp-state-pill.is-confirmed {
  background: #dbeafe;
  color: #1d4ed8;
}

.mp-recent-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.mp-recent-meta strong {
  font-size: 14px;
  font-weight: 700;
}

.mp-recent-meta span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11.5px;
  color: var(--text-muted);
}

.mp-recent-arrow {
  color: var(--text-muted);
  flex-shrink: 0;
}

.mp-recent-empty {
  padding: 20px 14px;
  border-radius: 14px;
  background: #f8faf9;
  text-align: center;
  color: var(--text-secondary);
  font-size: 13.5px;
}

.mp-recent-empty p {
  margin: 0 0 12px;
}

.mp-empty-actions {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  flex-wrap: wrap;
}

.mp-empty-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 14px;
  border-radius: 10px;
  border: 1px solid var(--border-strong);
  background: #ffffff;
  color: var(--text-primary);
  font-size: 13px;
  font-weight: 700;
  text-decoration: none;
}

.mp-empty-btn.is-primary {
  background: var(--primary);
  border-color: var(--primary);
  color: #ffffff;
}

.mp-divider-row {
  padding-top: 14px;
  border-top: 1px solid var(--border);
}

@media (max-width: 680px) {
  .mp-kpi-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}
</style>
