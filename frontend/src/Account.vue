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
  shortStation,
  lineColor,
} from "./store";
import {
  BatteryCharging,
  ArrowRight,
  TrainFront,
  Car,
  Footprints,
  Check,
  ArrowLeftRight,
  LogOut,
  Pencil,
} from "lucide-vue-next";

const s = useApp(),
  route = useRoute(),
  router = useRouter(),
  { busy, error, run } = useAction(),
  signup = ref(false);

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
  email: "",
  password: "",
  nickname: s.user?.nickname || "",
  transport: "TRANSIT",
  avoidTags: [],
});

const initialSnapshot = ref("");
const monthlyCompleted = ref(0);
const editingProfile = ref(false);
const showWithdrawModal = ref(false);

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
        s.api("/users/me/commute").catch(e => {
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
    const month = seoulDate().slice(0, 7);
    Promise.allSettled([
      s.loadCommute(),
      s.api("/calendar?month=" + month),
    ]).then(([, calRes]) => {
      if (calRes.status === "fulfilled" && Array.isArray(calRes.value?.items)) {
        monthlyCompleted.value = calRes.value.items.length;
      }
    });
  }
});

function submit() {
  run(async () => {
    if (route.path === "/login") {
      if (signup.value)
        await s.api("/auth/signup", "POST", {
          email: form.email,
          password: form.password,
          nickname: form.nickname.trim() || "직장인",
        });
      s.session(
        await s.api("/auth/login", "POST", {
          email: form.email,
          password: form.password,
        }),
      );
      let next = String(route.query.next || "/");
      if (
        !next.startsWith("/") ||
        next.startsWith("//") ||
        next.startsWith("/login")
      )
        next = "/";
      s.notify(signup.value ? "가입을 완료했습니다." : "로그인했습니다.");
      router.replace(next);
    } else if (route.path === "/commute") {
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
    router.replace("/");
    s.notify(remove ? "회원 탈퇴를 완료했습니다." : "로그아웃했습니다.");
  });
}
</script>

<template>
  <!-- 로그인 / 회원가입 -->
  <section v-if="route.path === '/login'" class="card narrow">
    <div class="narrow-head">
      <div>
        <h1>{{ signup ? "회원가입" : "로그인" }}</h1>
        <p>나의 퇴근길 코스와 충전 기록을 이어가세요.</p>
      </div>
      <img
        class="mascot-badge is-md"
        src="/images/bb_mascot/bb_basic.png"
        alt="빳대리 마스코트"
        width="60"
        height="60"
      />
    </div>
    <form @submit.prevent="submit">
      <label>
        이메일
        <input
          type="email"
          v-model="form.email"
          autocomplete="email"
          required
          maxlength="190"
        />
      </label>
      <label>
        비밀번호
        <input
          type="password"
          v-model="form.password"
          :autocomplete="signup ? 'new-password' : 'current-password'"
          required
          :minlength="signup ? 8 : 1"
          placeholder="8자 이상"
        />
      </label>
      <label v-if="signup">
        닉네임 (선택)
        <input v-model="form.nickname" maxlength="40" placeholder="직장인" />
      </label>
      <button class="primary full" :disabled="busy">
        {{ signup ? "가입하고 시작하기" : "로그인" }}
      </button>
    </form>
    <button
      type="button"
      class="text-btn"
      @click="
        signup = !signup;
        error = '';
      "
    >
      {{ signup ? "이미 계정이 있어요 · 로그인" : "처음이에요 · 회원가입" }}
    </button>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
  </section>

  <!-- 출퇴근 동선 설정 -->
  <div v-else-if="route.path === '/commute'" class="commute-layout">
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
              : s.commute?.isPlace && form.work && form.home ? "이 동선으로 추천받기" : "변경된 내용이 없어요"
        }}
      </button>
    </form>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
  </section>
  <aside class="station-map">
    <RouteMap :steps="stationSteps" commute />
  </aside>
  </div>

  <!-- 마이페이지: 섹션 기반 계정 대시보드 (max-w: 680px) -->
  <div v-else class="account-dashboard">
    <div class="account-page-head">
      <span class="eyebrow">내 계정</span>
      <h1>마이페이지</h1>
    </div>

    <!-- 1. 프로필 헤더 카드 -->
    <section class="card account-profile-card">
      <div class="profile-header-row">
        <div class="profile-identity">
          <span class="profile-avatar-lg" aria-hidden="true">
            {{ s.user?.nickname?.slice(0, 1) || "빳" }}
          </span>
          <div class="profile-identity-text">
            <h2>{{ s.user?.nickname }}님</h2>
            <p>
              이번 달 충전 완료 <strong>{{ monthlyCompleted }}회</strong> ·
              {{ commuteShortSummary }}
            </p>
          </div>
        </div>
        <button
          type="button"
          class="btn-neutral profile-edit-toggle"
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

      <form
        v-if="editingProfile"
        class="profile-edit-form"
        @submit.prevent="submit"
      >
        <label class="profile-edit-label">
          <span>닉네임</span>
          <div class="profile-edit-row">
            <input
              v-model="form.nickname"
              required
              maxlength="40"
              placeholder="사용할 닉네임을 입력하세요"
            />
            <button
              class="primary profile-save-btn"
              :disabled="busy || !isNicknameDirty"
            >
              {{ busy ? "저장 중…" : "저장" }}
            </button>
          </div>
        </label>
      </form>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </section>

    <!-- 2. 내 출퇴근 & 추천 기본 설정 요약 카드 -->
    <section class="card account-settings-card">
      <h3 class="account-card-title">내 출퇴근 & 추천 기본 설정</h3>
      <div class="settings-summary-row">
        <span class="icon-circle icon-circle--emerald" aria-hidden="true">
          <ArrowLeftRight :size="18" :stroke-width="2" />
        </span>
        <div class="settings-summary-body">
          <strong>출퇴근 동선</strong>
          <p v-if="s.commute?.workStation && s.commute?.homeStation" class="settings-route-line">
            <span class="settings-station">
              <span
                class="line-dot"
                :style="{ backgroundColor: lineColor(s.commute.workStation.lineName) }"
              ></span>
              {{ stationWithSuffix(s.commute.workStation.name) }}
              <em v-if="s.commute.workStation.lineName">
                ({{ shortLine(s.commute.workStation.lineName) }})
              </em>
            </span>
            <ArrowRight :size="12" :stroke-width="2.2" aria-hidden="true" />
            <span class="settings-station">
              <span
                class="line-dot"
                :style="{ backgroundColor: lineColor(s.commute.homeStation.lineName) }"
              ></span>
              {{ stationWithSuffix(s.commute.homeStation.name) }}
              <em v-if="s.commute.homeStation.lineName">
                ({{ shortLine(s.commute.homeStation.lineName) }})
              </em>
            </span>
            <span class="settings-sep" aria-hidden="true">·</span>
            <span>{{ modes[s.commute.transport ?? "WALK"] }}</span>
          </p>
          <p v-else class="note">
            아직 출퇴근 동선이 등록되지 않았어요. 회사·집 근처 역을 설정해 보세요.
          </p>
        </div>
        <RouterLink class="btn-neutral settings-edit-btn" :to="s.commute?.isPlace ? '/place-commute' : '/commute'">
          {{ s.commute ? "수정" : "설정" }}
        </RouterLink>
      </div>
    </section>

    <!-- 3. 계정 관리 섹션 (일반 로그아웃 / 하단 Danger Zone 분리) -->
    <section class="card account-security-card">
      <h3 class="account-card-title">계정 관리</h3>
      <div class="account-action-row">
        <div>
          <strong>로그아웃</strong>
          <p class="note">현재 브라우저에서 로그아웃하고 로그인 화면으로 돌아가요.</p>
        </div>
        <button
          type="button"
          class="btn-neutral"
          :disabled="busy"
          @click="exit(false)"
        >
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
