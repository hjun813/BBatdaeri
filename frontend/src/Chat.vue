<script setup>
import { ref, computed, onMounted, onBeforeUnmount, nextTick } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  useApp,
  useAction,
  planPath,
  clock,
  formatDuration,
  courseLink,
} from "./store";
import ChatCourse from "./ChatCourse.vue";
import RouteMap from "./RouteMap.vue";
import ChargingLoader from "./ChargingLoader.vue";
import {
  Sparkles,
  Plus,
  MessageSquare,
  Paperclip,
  Mic,
  ArrowUp,
  Trash2,
  Map as MapIcon,
  LayoutList,
  Clock,
  MapPin,
  Navigation,
  ArrowRight,
  PanelLeftClose,
  PanelLeftOpen,
  BookmarkCheck,
  BookmarkPlus,
  RefreshCw,
  Utensils,
  Coffee,
  Palette,
  Trees,
  ShoppingBag,
  Compass,
  Home as HomeIcon,
} from "lucide-vue-next";

const s = useApp(),
  route = useRoute(),
  router = useRouter(),
  { busy, error, run } = useAction(),
  chats = ref([]),
  messages = ref([]),
  active = ref(null),
  text = ref(""),
  thread = ref(null),
  stepCounts = ref({}),
  activePlan = ref(null),
  activePlanSaved = ref(false),
  savingActivePlan = ref(false),
  deletingId = ref(null),
  historyOpen = ref(true),
  rightTab = ref("board"), // 'board' | 'map'
  brokenStepImgs = ref({});

const initialRequestId =
  typeof route.query.plan === "string" ? route.query.plan : null;
const initialText =
  typeof route.query.text === "string" ? route.query.text.trim() : "";
const initialPlaceId =
  typeof route.query.placeId === "string" ? route.query.placeId.trim() : "";
const baseVersion =
  typeof route.query.version === "string" ? route.query.version : null;
let basePlanId = baseVersion;
const activeContextType = ref(initialRequestId ? "AFTER_WORK" : "WEEKEND");
const isAfterWorkMode = computed(() => activeContextType.value === "AFTER_WORK");

const visibleChats = computed(() => chats.value);

const aiLoadingSteps = [
  "요청 의도와 분위기를 분석하고 있어요",
  "실제 영업 중인 장소와 동선을 조회하는 중…",
  "빳대리가 최적 코스와 추천 이유를 정리하고 있어요",
];

const categoryLabelMap = {
  CAFE: "카페 · 티타임",
  RESTAURANT: "식사 · 맛집",
  FOOD: "맛집 · 카페",
  CULTURE: "문화 · 전시",
  SHOPPING: "쇼핑 · 몰링",
  OUTDOOR: "산책 · 야외",
  ATTRACTION: "도심 명소",
  MOVIE: "영화",
  PERFORMANCE: "공연",
};

function stepPhoto(step) {
  if (step.imageUrl && !brokenStepImgs.value[step.placeId]) {
    return step.imageUrl;
  }
  const cat = step.category || "";
  if (cat === "CAFE") return "/images/cafe.webp";
  if (cat === "FOOD" || cat === "RESTAURANT") return "/images/food.webp";
  if (cat === "OUTDOOR") return "/images/outdoor.webp";
  if (
    step.name?.includes("도서관") ||
    step.name?.includes("서점") ||
    step.name?.includes("북")
  ) {
    return "/images/bookshop.webp";
  }
  return "/images/culture.webp";
}

function markImgBroken(placeId) {
  brokenStepImgs.value = { ...brokenStepImgs.value, [placeId]: true };
}

function stayMinutes(step) {
  if (!step.arriveAt || !step.leaveAt) return 45;
  const diff = Math.round(
    (Date.parse(step.leaveAt) - Date.parse(step.arriveAt)) / 60000,
  );
  return diff > 0 ? diff : 45;
}

function agentAvatarFor(msgText) {
  const t = msgText || "";
  if (/카페|커피|디저트|브런치/.test(t)) return "/images/bb_mascot/bb_coffee.png";
  if (/식당|맛집|밥|저녁|점심|갈비|국밥/.test(t))
    return "/images/bb_mascot/bb_restaurant.png";
  if (/영화|공연|전시|갤러리|아트/.test(t))
    return "/images/bb_mascot/bb_movie.png";
  if (/산책|공원|동선|쇼핑|백화점/.test(t)) return "/images/bb_mascot/bb_map.png";
  return "/images/bb_mascot/bb_basic.png";
}

const followUpChips = computed(() => {
  if (isAfterWorkMode.value) {
    return [
      "두 번째 장소를 쇼핑할 곳으로 바꿔줘",
      "한 곳만 가볍게 들르는 코스로 줄여줘",
      "조용한 카페로 교체해줘",
      "동선 더 짧은 곳으로 다시 찾아줘",
    ];
  }
  const lastAssistant =
    [...messages.value].reverse().find((m) => m.role === "ASSISTANT")?.text ||
    "";
  if (/카페|커피/.test(lastAssistant)) {
    return [
      "식당도 추가해서 4시간 코스로 짜줘",
      "쇼핑·구경할 곳도 같이 넣어줘",
      "성수 말고 홍대·연남으로 바꿔줘",
      "2시간 이내로 가볍게 줄여줘",
    ];
  }
  return [
    "식당도 넣어주고 한 4시간 코스로",
    "쇼핑할 수 있는 곳도 추가해줘",
    "조용한 감성 카페도 넣어줘",
    "좀 더 한적한 동네로 바꿔볼까?",
  ];
});

const welcomeCards = computed(() =>
  isAfterWorkMode.value
    ? [
        {
          icon: RefreshCw,
          tone: "emerald",
          title: "두 번째 장소 교체하기",
          desc: "동선은 유지하고 다른 분위기의 장소로 변경",
          prompt: "두 번째 장소를 다른 곳으로 바꿔줘",
        },
        {
          icon: MapPin,
          tone: "sky",
          title: "한 곳만 가볍게 들르기",
          desc: "피곤한 날 이동을 최소화한 1곳 집중 코스",
          prompt: "한 곳만 가볍게 들르는 코스로 줄여줘",
        },
        {
          icon: Utensils,
          tone: "amber",
          title: "첫 번째 장소 식당으로 변경",
          desc: "퇴근 후 든든하게 저녁부터 해결하는 동선",
          prompt: "첫 번째 장소를 근처 맛집 식당으로 바꿔줘",
        },
        {
          icon: Coffee,
          tone: "violet",
          title: "조용한 카페 추가하기",
          desc: "식사 후 여유롭게 쉬어갈 카페 스텝 추가",
          prompt: "조용한 감성 카페도 코스에 추가해줘",
        },
      ]
    : [
        {
          icon: Palette,
          tone: "violet",
          title: "토요일 성수 전시·카페",
          desc: "감성 전시 보고 여유로운 커피 타임",
          prompt: "토요일 성수에서 감성 전시 보고 여유로운 카페 코스 추천해줘",
        },
        {
          icon: Trees,
          tone: "emerald",
          title: "일요일 강남 가벼운 산책",
          desc: "걷기 좋은 공원과 브런치",
          prompt: "일요일 강남에서 걷기 좋은 공원 산책과 브런치 코스 짜줘",
        },
        {
          icon: ShoppingBag,
          tone: "sky",
          title: "반나절 쇼핑·맛집 몰링",
          desc: "트렌디한 백화점·쇼핑과 맛집 4시간 코스",
          prompt: "토요일 강남에서 반나절 쇼핑이랑 맛집 4시간 코스 짜줘",
        },
        {
          icon: Compass,
          tone: "amber",
          title: "혼자만의 미식 충전",
          desc: "웨이팅 적은 로컬 맛집 투어",
          prompt: "주말에 혼자 가기 좋은 로컬 맛집과 카페 코스 추천해줘",
        },
      ],
);

function onCourseLoaded({ requestId: reqId, stepCount, plan, saved }) {
  stepCounts.value = { ...stepCounts.value, [reqId]: stepCount };
  if (reqId === active.value && plan) {
    activePlan.value = plan;
    activePlanSaved.value = !!saved;
  }
}

async function saveActivePlanToRecords() {
  if (!active.value || !activePlan.value || activePlanSaved.value || savingActivePlan.value)
    return;
  savingActivePlan.value = true;
  try {
    const detail = await s.api(planPath(active.value)).catch(() => null);
    await s.api(planPath(active.value) + "/confirmation", "PUT", {
      planId: activePlan.value.planId,
      expectedPlanId: detail?.confirmation?.planId ?? null,
    });
    activePlanSaved.value = true;
    s.notify("이 안으로 결재 완료! 월간 충전 기록에 저장했습니다.");
  } catch (e) {
    error.value = e.message;
  } finally {
    savingActivePlan.value = false;
  }
}

async function deleteChat(id) {
  if (deletingId.value || busy.value) return;
  deletingId.value = id;
  error.value = "";
  try {
    await s.api(planPath(id), "DELETE");
    chats.value = chats.value.filter((c) => c.requestId !== id);
    if (active.value === id) {
      active.value = null;
      messages.value = [];
      activePlan.value = null;
      activePlanSaved.value = false;
    }
    s.notify("대화를 삭제했습니다.");
  } catch (e) {
    error.value = e.message;
    s.notify(e.message);
  } finally {
    deletingId.value = null;
  }
}

onMounted(() =>
  run(async () => {
    chats.value = await s.api("/chats");
    if (initialRequestId) {
      active.value = initialRequestId;
      messages.value = await s.listAll(planPath(initialRequestId) + "/messages");
      const detail = await s.api(planPath(initialRequestId));
      activeContextType.value = detail?.contextType || "AFTER_WORK";
      const initialPlan = detail.confirmedPlan ?? detail.latestPlan;
      if (!basePlanId) basePlanId = initialPlan?.planId;
      if (initialPlan) {
        activePlan.value = initialPlan;
        activePlanSaved.value =
          detail?.confirmation?.planId === initialPlan.planId;
      }
      await scroll();
    }
    if (initialText) {
      await executeSend(initialText, initialPlaceId || null);
      const nextQuery = { ...route.query, plan: active.value };
      delete nextQuery.text;
      delete nextQuery.placeId;
      await router.replace({ path: "/chat", query: nextQuery });
    }
  }),
);

async function scroll() {
  await nextTick();
  thread.value?.scrollTo({
    top: thread.value.scrollHeight,
    behavior: "smooth",
  });
}

function age(t) {
  const days = Math.floor((Date.now() - Date.parse(t)) / 86400000);
  if (days === 0) return "오늘";
  if (days === 1) return "어제";
  if (days < 7) return days + "일 전";
  return new Date(t).toLocaleDateString("ko-KR", {
    timeZone: "Asia/Seoul",
    month: "numeric",
    day: "numeric",
  });
}

const upload = ref(null),
  listening = ref(false);
let speech;

function dictate() {
  if (listening.value) {
    speech?.stop();
    return;
  }
  const Recognition =
    window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!Recognition) {
    error.value =
      "이 브라우저는 음성 인식을 지원하지 않아요. 직접 입력해 주세요.";
    return;
  }
  speech = new Recognition();
  speech.lang = "ko-KR";
  speech.onresult = (e) => {
    text.value = (text.value + " " + e.results[0][0].transcript)
      .trim()
      .slice(0, 1000);
  };
  speech.onerror = () => {
    error.value = "음성 인식을 사용할 수 없습니다. 마이크 권한을 확인하세요.";
  };
  speech.onend = () => {
    listening.value = false;
  };
  try {
    error.value = "";
    speech.start();
    listening.value = true;
  } catch {
    error.value = "음성 인식을 시작하지 못했어요.";
  }
}

onBeforeUnmount(() => speech?.abort());

async function attach(e) {
  const file = e.target.files[0];
  e.target.value = "";
  if (!file) return;
  if (!/\.(txt|md)$/i.test(file.name) || file.size > 4800) {
    error.value = "1,000자 이내의 TXT 또는 MD 메모를 선택해 주세요.";
    return;
  }
  try {
    const value = await file.text();
    if (value.length + text.value.length + 1 > 1000) {
      error.value = "첨부를 포함해 1,000자 이내로 줄여 주세요.";
      return;
    }
    error.value = "";
    text.value = (text.value + " " + value).trim();
  } catch {
    error.value = "파일을 읽지 못했습니다.";
  }
}

function choose(id) {
  run(async () => {
    activePlan.value = null;
    activePlanSaved.value = false;
    messages.value = await s.listAll(planPath(id) + "/messages");
    active.value = id;
    text.value = "";
    const detail = await s.api(planPath(id)).catch(() => null);
    activeContextType.value = detail?.contextType || "WEEKEND";
    const latest = detail?.confirmedPlan ?? detail?.latestPlan;
    basePlanId = latest?.planId ?? null;
    if (latest) {
      activePlan.value = latest;
      activePlanSaved.value = detail?.confirmation?.planId === latest.planId;
    }
    await scroll();
  });
}

function fresh() {
  active.value = null;
  activeContextType.value = "WEEKEND";
  basePlanId = null;
  messages.value = [];
  activePlan.value = null;
  activePlanSaved.value = false;
  text.value = "";
  error.value = "";
  if (route.query.plan) router.replace("/chat");
}

function sendPrompt(promptText) {
  if (busy.value) return;
  text.value = promptText;
  send();
}

async function executeSend(trimmed, includePlaceId = null) {
  const mode = activeContextType.value;
  messages.value = [
    ...messages.value,
    { messageId: "optimistic-" + Date.now(), role: "USER", text: trimmed },
  ];
  text.value = "";
  await scroll();

  if (!active.value) {
    const created = await s.api("/plan-requests", "POST", {
      contextType: mode,
    });
    active.value = created.requestId;
  }
  const body = {
    text: trimmed,
    ...(includePlaceId ? { includePlaceId } : {}),
  };
  if (mode === "AFTER_WORK") {
    if (!basePlanId) throw Error("수정할 코스 버전을 먼저 선택해 주세요.");
    Object.assign(
      body,
      await s.tripFor(
        active.value,
        route.query.source === "commute" ? "commute" : "current",
      ),
      { basePlanId },
    );
  }
  const data = await s.api(planPath(active.value) + "/messages", "POST", body);
  if (data.plan) {
    if (mode === "AFTER_WORK") basePlanId = data.plan.planId;
    activePlan.value = data.plan;
    activePlanSaved.value = false;
    if (data.plan.steps?.length) {
      stepCounts.value = {
        ...stepCounts.value,
        [active.value]: data.plan.steps.length,
      };
    }
  }
  messages.value = await s.listAll(planPath(active.value) + "/messages");
  await scroll();
  chats.value = await s.api("/chats");
}

function send() {
  const trimmed = text.value.trim();
  if (!trimmed) return;
  run(() => executeSend(trimmed));
}
</script>

<template>
  <div class="chat-workspace" :class="{ 'history-collapsed': !historyOpen }">
    <!-- 1. 좌측 최근 대화 사이드바 (접기 + 삭제 지원) -->
    <aside v-if="historyOpen" class="cw-history" aria-label="최근 대화 목록">
      <div class="cw-history-head">
        <h2>AI 채팅 목록</h2>
        <button
          type="button"
          class="cw-icon-btn"
          title="대화 목록 접기"
          aria-label="대화 목록 접기"
          @click="historyOpen = false"
        >
          <PanelLeftClose :size="17" :stroke-width="1.9" />
        </button>
      </div>

      <div class="cw-history-cta">
        <button
          type="button"
          @click="fresh"
          :disabled="busy"
          class="primary full history-new-btn"
        >
          <Plus :size="16" :stroke-width="2.2" aria-hidden="true" />
          <span>새 코스 대화</span>
        </button>
      </div>

      <div class="cw-history-list">
        <div v-if="!visibleChats.length" class="history-empty">
          <span class="icon-squircle icon-circle--slate" aria-hidden="true">
            <MessageSquare :size="19" :stroke-width="1.8" />
          </span>
          <strong>아직 저장된 대화가 없어요</strong>
          <p>퇴근 코스 수정이나 주말 일정 계획을 자유롭게 시작해 보세요.</p>
        </div>

        <template v-else>
          <span class="history-section-label">최근 대화 ({{ visibleChats.length }})</span>
          <div
            v-for="c in visibleChats"
            :key="c.requestId"
            class="cw-history-row"
            :class="{ selected: active === c.requestId }"
          >
            <button
              type="button"
              class="cw-history-item"
              :disabled="busy"
              @click="choose(c.requestId)"
            >
              <span class="history-item-title">
                {{ c.lastMessage || "새 코스 대화" }}
              </span>
              <span class="history-item-meta">
                <small v-if="c.updatedAt">{{ age(c.updatedAt) }}</small>
                <span
                  class="history-badge"
                  :class="c.contextType === 'AFTER_WORK' ? 'is-work' : 'is-weekend'"
                >
                  {{
                    stepCounts[c.requestId]
                      ? stepCounts[c.requestId] + "곳"
                      : c.contextType === "WEEKEND"
                        ? "주말"
                        : "퇴근길"
                  }}
                </span>
              </span>
            </button>
            <button
              type="button"
              class="cw-del-btn"
              title="대화 삭제"
              aria-label="이 대화 삭제"
              :disabled="deletingId === c.requestId || busy"
              @click.stop="deleteChat(c.requestId)"
            >
              <Trash2 :size="14" :stroke-width="1.9" />
            </button>
          </div>
        </template>
      </div>
    </aside>

    <!-- 2. 중앙 AI 에이전트 채팅 컬럼 -->
    <section class="cw-chat" aria-label="AI 빳대리 채팅">
      <header class="cw-chat-head">
        <div class="cw-chat-head-left">
          <button
            v-if="!historyOpen"
            type="button"
            class="cw-icon-btn"
            title="대화 목록 펼치기"
            aria-label="대화 목록 펼치기"
            @click="historyOpen = true"
          >
            <PanelLeftOpen :size="17" :stroke-width="1.9" />
          </button>
          <span class="icon-squircle is-sm icon-circle--emerald" aria-hidden="true">
            <Sparkles :size="17" :stroke-width="1.9" />
          </span>
          <div class="cw-chat-head-title">
            <div class="cw-chat-title-row">
              <h2>AI 채팅</h2>
              <span class="cw-mode-pill" :class="isAfterWorkMode ? 'is-work' : 'is-new'">
                {{ isAfterWorkMode ? "퇴근 코스 수정" : "새 코스 플래닝" }}
              </span>
            </div>
            <p>
              {{
                isAfterWorkMode
                  ? "바꾸고 싶은 장소나 조건을 말씀하시면 퇴근 코스를 바로 수정해 드려요."
                  : "주말 일정이나 원하는 동네·분위기를 알려주면 오른쪽 보드에 코스를 바로 그려드려요."
              }}
            </p>
          </div>
        </div>
      </header>

      <div class="thread cw-thread" ref="thread">
        <!-- 초기 웰컴 뷰 -->
        <div v-if="!messages.length && !busy" class="welcome-view">
          <div class="welcome-hero">
            <img
              class="mascot-badge is-hero"
              src="/images/bb_mascot/bb_coffee.png"
              alt="빳대리 주말 플래너 마스코트"
              width="78"
              height="78"
            />
            <h1>
              {{
                isAfterWorkMode
                  ? "퇴근 코스의 어느 부분을 바꿔볼까요?"
                  : "어떤 충전 코스를 만들어볼까요?"
              }}
            </h1>
            <p>
              {{
                isAfterWorkMode
                  ? "마음에 드는 곳은 남기고 원하는 조건만 편하게 말해보세요."
                  : "주말 일정이나 원하는 지역·분위기를 알려주면 동선과 시간표까지 짜드려요."
              }}
            </p>
          </div>

          <div class="welcome-prompts" aria-label="추천 프롬프트">
            <button
              type="button"
              v-for="card in welcomeCards"
              :key="card.title"
              class="prompt-card"
              :disabled="busy"
              @click="sendPrompt(card.prompt)"
            >
              <span
                class="icon-squircle is-sm"
                :class="'icon-circle--' + card.tone"
                aria-hidden="true"
              >
                <component :is="card.icon" :size="16" :stroke-width="2" />
              </span>
              <span class="prompt-card-text">
                <strong>{{ card.title }}</strong>
                <small>{{ card.desc }}</small>
              </span>
            </button>
          </div>
        </div>

        <!-- AI 에이전트 채팅 스레드 -->
        <template v-else>
          <div
            v-for="m in messages"
            :key="m.messageId"
            :class="[
              'bubble',
              m.role.toLowerCase(),
              { 'has-course': !!m.planId, 'is-agent-turn': m.role === 'ASSISTANT' },
            ]"
          >
            <div v-if="m.role === 'ASSISTANT'" class="agent-turn-head">
              <img
                :src="agentAvatarFor(m.text)"
                alt="빳대리"
                class="agent-turn-avatar"
                width="28"
                height="28"
              />
              <span class="agent-turn-name">빳대리</span>
              <span class="agent-turn-tag">
                {{ m.planId ? "코스안 제안" : "퇴근설계팀" }}
              </span>
            </div>
            <p v-if="m.text" class="bubble-text">{{ m.text }}</p>
            <ChatCourse
              v-if="m.planId"
              :key="m.planId"
              :id="active"
              :version="m.planId"
              :source="route.query.source === 'commute' ? 'commute' : undefined"
              @loaded="onCourseLoaded"
            />
          </div>
          <div v-if="busy" class="chat-loading-wrap">
            <div class="agent-turn-head">
              <img
                src="/images/bb_mascot/bb_map.png"
                alt="빳대리"
                class="agent-turn-avatar is-thinking"
                width="28"
                height="28"
              />
              <span class="agent-turn-name">빳대리</span>
              <span class="agent-turn-tag is-live">생각하는 중…</span>
            </div>
            <ChargingLoader :steps="aiLoadingSteps" :cards="1" compact />
          </div>
        </template>
      </div>

      <!-- 하단 입력창 -->
      <div class="composer cw-composer">
        <p v-if="error" class="error" role="alert">{{ error }}</p>

        <div v-if="messages.length && !busy" class="prompts">
          <button
            type="button"
            v-for="q in followUpChips"
            :key="q"
            @click="sendPrompt(q)"
          >
            {{ q }}
          </button>
        </div>

        <input
          type="file"
          hidden
          ref="upload"
          accept=".txt,.md"
          @change="attach"
        />
        <form class="composer-box" @submit.prevent="send">
          <button
            type="button"
            class="iconbtn"
            title="텍스트 메모 첨부"
            aria-label="텍스트 메모 첨부"
            @click="upload.click()"
          >
            <Paperclip :size="18" :stroke-width="1.8" />
          </button>
          <button
            type="button"
            class="iconbtn"
            aria-label="음성 입력"
            title="브라우저 음성 입력"
            :aria-pressed="listening"
            @click="dictate"
          >
            <Mic :size="18" :stroke-width="1.8" />
          </button>
          <input
            v-model="text"
            required
            maxlength="1000"
            placeholder="원하는 동네, 시간, 분위기를 자유롭게 입력해 보세요…"
            aria-label="플래너에게 메시지"
          />
          <button
            class="send-btn"
            :class="{ ready: !!text.trim() && !busy }"
            aria-label="메시지 보내기"
            :disabled="busy || !text.trim()"
          >
            <ArrowUp :size="18" :stroke-width="2" />
          </button>
        </form>
      </div>
    </section>

    <!-- 3. 우측 실시간 시각적 코스 보드 & 지도 패널 -->
    <aside class="cw-visual" aria-label="실시간 코스 보드 및 지도">
      <header class="cw-visual-head">
        <div class="cw-view-tabs" role="tablist" aria-label="코스 보기 전환">
          <button
            type="button"
            role="tab"
            :aria-selected="rightTab === 'board'"
            :class="{ active: rightTab === 'board' }"
            @click="rightTab = 'board'"
          >
            <LayoutList :size="14" :stroke-width="2" />
            <span>코스 보드</span>
          </button>
          <button
            type="button"
            role="tab"
            :aria-selected="rightTab === 'map'"
            :class="{ active: rightTab === 'map' }"
            @click="rightTab = 'map'"
          >
            <MapIcon :size="14" :stroke-width="2" />
            <span>지도 보기</span>
          </button>
        </div>

        <div v-if="activePlan && active" class="cw-visual-actions">
          <button
            type="button"
            class="cw-save-pill"
            :class="{ saved: activePlanSaved }"
            :disabled="savingActivePlan || activePlanSaved"
            @click="saveActivePlanToRecords"
          >
            <BookmarkCheck v-if="activePlanSaved" :size="13" :stroke-width="2.2" />
            <BookmarkPlus v-else :size="13" :stroke-width="2.2" />
            <span>{{ activePlanSaved ? "결재 완료" : "이 안으로 결재" }}</span>
          </button>
          <RouterLink
            class="cw-detail-pill"
            :to="
              courseLink(
                active,
                activePlan.planId,
                route.query.source === 'commute' ? 'commute' : undefined,
              )
            "
          >
            <span>상세</span>
            <ArrowRight :size="13" :stroke-width="2.1" />
          </RouterLink>
        </div>
      </header>

      <!-- 코스가 아직 없을 때의 시각적 프리뷰 가이드 -->
      <div v-if="!activePlan" class="cw-visual-empty">
        <img
          src="/images/bb_mascot/bb_map.png"
          alt="빳대리 동선 보드"
          width="80"
          height="80"
          class="cw-empty-mascot"
        />
        <h3>실시간 코스 보드</h3>
        <p>
          왼쪽에서 원하는 동네와 분위기를 말씀하시면<br />
          <strong>시간표</strong>와 <strong>실제 동선 지도</strong>가 여기에 바로 그려집니다.
        </p>
        <div class="cw-empty-pills">
          <span class="cw-empty-pill">
            <LayoutList :size="13" :stroke-width="2" aria-hidden="true" />
            장소별 사진 · 체류 시간표
          </span>
          <span class="cw-empty-pill">
            <MapIcon :size="13" :stroke-width="2" aria-hidden="true" />
            원클릭 지도 전환
          </span>
        </div>
      </div>

      <!-- 코스가 있을 때: 탭 1 (코스 보드) -->
      <div v-else-if="rightTab === 'board'" class="cw-board-scroll">
        <div class="cw-board-summary">
          <div class="cw-board-summary-top">
            <span class="cw-board-pill">실시간 코스안</span>
            <span class="cw-board-duration">
              <Clock :size="12" :stroke-width="2.2" />
              약 {{ formatDuration(activePlan.totalMinutes) }} · {{ activePlan.steps?.length || 0 }}곳
            </span>
          </div>
          <h3>{{ activePlan.summary }}</h3>
        </div>

        <ol class="cw-board-timeline">
          <li v-for="(step, idx) in activePlan.steps" :key="step.stepNo" class="cw-board-item">
            <div v-if="idx > 0" class="cw-board-connector">
              <span class="cw-connector-line"></span>
              <span class="cw-connector-chip">
                <MapPin :size="11" :stroke-width="2.1" />
                이동 약 {{ step.travelMinutesFromPrevious }}분
              </span>
              <span class="cw-connector-line"></span>
            </div>

            <article class="cw-step-card">
              <div class="cw-step-thumb-wrap">
                <img
                  :src="stepPhoto(step)"
                  :alt="step.name"
                  class="cw-step-thumb"
                  loading="lazy"
                  referrerpolicy="no-referrer"
                  @error="markImgBroken(step.placeId)"
                />
                <span class="cw-step-num">{{ step.stepNo }}</span>
                <span class="cw-step-cat">
                  {{ categoryLabelMap[step.category] || "여가 스팟" }}
                </span>
              </div>

              <div class="cw-step-body">
                <div class="cw-step-time">
                  <span>{{ clock(step.arriveAt) }} – {{ clock(step.leaveAt) }}</span>
                  <span v-if="step.eventSession" class="cw-event-time-badge">
                    {{ step.eventSession.kind === "MOVIE" ? "영화" : "공연" }} {{ clock(step.eventSession.startsAt) }}
                  </span>
                  <small v-else>{{ stayMinutes(step) }}분 체류</small>
                </div>
                <h4>{{ step.name }}</h4>
                <p v-if="step.recommendationReason">{{ step.recommendationReason }}</p>
                <a
                  class="cw-step-map-link"
                  target="_blank"
                  rel="noopener"
                  :href="
                    'https://map.kakao.com/link/to/' +
                    encodeURIComponent(step.name) +
                    ',' +
                    step.latitude +
                    ',' +
                    step.longitude
                  "
                >
                  <Navigation :size="11" :stroke-width="2.2" />
                  <span>카카오 길찾기</span>
                </a>
              </div>
            </article>
          </li>

          <li v-if="activePlan.estimatedHomeAt" class="cw-board-item">
            <div class="cw-board-connector">
              <span class="cw-connector-line"></span>
              <span class="cw-connector-chip">
                <HomeIcon :size="11" :stroke-width="2.1" />
                귀가 이동 약 {{ activePlan.returnTravelMinutes ?? 0 }}분
              </span>
              <span class="cw-connector-line"></span>
            </div>
            <div class="cw-board-home-card">
              <span class="cw-board-home-icon" aria-hidden="true">
                <HomeIcon :size="14" :stroke-width="2.2" />
              </span>
              <div>
                <strong>{{ clock(activePlan.estimatedHomeAt) }} 귀가 예상</strong>
                <small>오늘의 충전 코스를 마치고 집으로 돌아가는 동선이에요</small>
              </div>
            </div>
          </li>
        </ol>
      </div>

      <!-- 코스가 있을 때: 탭 2 (지도 보기) -->
      <div v-else class="cw-map-pane">
        <RouteMap :steps="activePlan.steps" />
      </div>
    </aside>
  </div>
</template>
