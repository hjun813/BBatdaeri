<script setup>
import { ref, computed, onMounted, onBeforeUnmount, nextTick } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useApp, useAction, planPath } from "./store";
import ChatCourse from "./ChatCourse.vue";
import TossEmoji from "./TossEmoji.vue";
import ChargingLoader from "./ChargingLoader.vue";
import {
  Sparkles,
  Plus,
  MessageSquare,
  Paperclip,
  Mic,
  ArrowUp,
} from "lucide-vue-next";

const s = useApp(),
  route = useRoute(),
  router = useRouter(),
  { busy, error, run } = useAction(),
  chats = ref([]),
  messages = ref([]),
  active = ref(null),
  text = ref(String(route.query.text || "")),
  thread = ref(null),
  stepCounts = ref({});

const requestId =
  typeof route.query.plan === "string" ? route.query.plan : null;
const baseVersion =
  typeof route.query.version === "string" ? route.query.version : null;
let basePlanId = baseVersion;

const visibleChats = computed(() =>
  chats.value.filter((item) => requestId || item.contextType === "WEEKEND"),
);

const aiLoadingSteps = [
  "요청 의도와 분위기를 분석하고 있어요",
  "실제 영업 중인 장소와 동선을 조회하는 중…",
  "빳대리가 최적 코스와 추천 이유를 정리하고 있어요",
];

function agentAvatarFor(msgText) {
  const t = msgText || "";
  if (/카페|커피|디저트|브런치/.test(t)) return "/images/bb_mascot/bb_coffee.png";
  if (/식당|맛집|밥|저녁|점심|갈비|국밥/.test(t)) return "/images/bb_mascot/bb_restaurant.png";
  if (/영화|공연|전시|갤러리|아트/.test(t)) return "/images/bb_mascot/bb_movie.png";
  if (/산책|공원|동선|쇼핑|백화점/.test(t)) return "/images/bb_mascot/bb_map.png";
  return "/images/bb_mascot/bb_basic.png";
}

const followUpChips = computed(() => {
  if (route.query.plan) {
    return [
      "두 번째 장소를 쇼핑할 곳으로 바꿔줘",
      "한 곳만 가볍게 들르는 코스로 줄여줘",
      "조용한 카페로 교체해줘",
      "동선 더 짧은 곳으로 다시 찾아줘",
    ];
  }
  const lastAssistant = [...messages.value]
    .reverse()
    .find((m) => m.role === "ASSISTANT")?.text || "";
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
  route.query.plan
    ? [
        {
          emoji: "🔄",
          tone: "emerald",
          title: "두 번째 장소 교체하기",
          desc: "동선은 유지하고 다른 분위기의 장소로 변경",
          prompt: "두 번째 장소를 다른 곳으로 바꿔줘",
        },
        {
          emoji: "📍",
          tone: "sky",
          title: "한 곳만 가볍게 들르기",
          desc: "피곤한 날 이동을 최소화한 1곳 집중 코스",
          prompt: "한 곳만 가볍게 들르는 코스로 줄여줘",
        },
        {
          emoji: "🍽️",
          tone: "amber",
          title: "첫 번째 장소 식당으로 변경",
          desc: "퇴근 후 든든하게 저녁부터 해결하는 동선",
          prompt: "첫 번째 장소를 근처 맛집 식당으로 바꿔줘",
        },
        {
          emoji: "☕",
          tone: "violet",
          title: "조용한 카페 추가하기",
          desc: "식사 후 여유롭게 쉬어갈 카페 스텝 추가",
          prompt: "조용한 감성 카페도 코스에 추가해줘",
        },
      ]
    : [
        {
          emoji: "🎨",
          tone: "violet",
          title: "토요일 성수 전시·카페",
          desc: "감성 전시 보고 여유로운 커피 타임",
          prompt: "토요일 성수에서 감성 전시 보고 여유로운 카페 코스 추천해줘",
        },
        {
          emoji: "🌿",
          tone: "emerald",
          title: "일요일 강남 가벼운 산책",
          desc: "걷기 좋은 공원과 브런치",
          prompt: "일요일 강남에서 걷기 좋은 공원 산책과 브런치 코스 짜줘",
        },
        {
          emoji: "☔",
          tone: "sky",
          title: "비 오는 날 실내 데이트",
          desc: "이동 최소화 몰링 코스",
          prompt: "주말 비 오는 날 이동 최소화한 실내 데이트 코스 추천해줘",
        },
        {
          emoji: "🍜",
          tone: "amber",
          title: "혼자만의 미식 충전",
          desc: "웨이팅 적은 로컬 맛집 투어",
          prompt: "주말에 혼자 가기 좋은 웨이팅 적은 로컬 맛집과 카페 코스 추천해줘",
        },
      ],
);

function onCourseLoaded({ requestId: reqId, stepCount }) {
  stepCounts.value = { ...stepCounts.value, [reqId]: stepCount };
}

onMounted(() =>
  run(async () => {
    chats.value = await s.api("/chats");
    if (requestId) {
      active.value = requestId;
      messages.value = await s.listAll(planPath(requestId) + "/messages");
      if (!basePlanId) {
        const detail = await s.api(planPath(requestId));
        basePlanId = (detail.confirmedPlan ?? detail.latestPlan)?.planId;
      }
      await scroll();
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
    messages.value = await s.listAll(planPath(id) + "/messages");
    active.value = id;
    text.value = "";
    await scroll();
  });
}

function fresh() {
  active.value = null;
  messages.value = [];
  text.value = "";
  error.value = "";
  if (route.query.plan) router.replace("/chat");
}

function sendPrompt(promptText) {
  if (busy.value) return;
  text.value = promptText;
  send();
}

function send() {
  const trimmed = text.value.trim();
  if (!trimmed) return;
  run(async () => {
    const mode = requestId ? "AFTER_WORK" : "WEEKEND";
    // Optimistically show user message immediately for snappy agent UX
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
    const body = { text: trimmed };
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
    if (data.plan && mode === "AFTER_WORK") basePlanId = data.plan.planId;
    if (data.plan?.steps?.length) {
      onCourseLoaded({
        requestId: active.value,
        stepCount: data.plan.steps.length,
      });
    }
    messages.value = await s.listAll(planPath(active.value) + "/messages");
    await scroll();
    chats.value = await s.api("/chats");
  });
}
</script>

<template>
  <div class="chat-grid">
    <!-- 좌측 사이드바 (280px 고정) -->
    <aside class="card history">
      <div class="history-top">
        <h2>주말 코스 대화</h2>
        <button
          type="button"
          @click="fresh"
          :disabled="busy"
          class="primary full history-new-btn"
        >
          <Plus :size="16" :stroke-width="2" aria-hidden="true" />
          <span>새 코스 대화</span>
        </button>
      </div>

      <div class="history-list">
        <div v-if="!visibleChats.length" class="history-empty">
          <span class="icon-squircle icon-circle--slate" aria-hidden="true">
            <MessageSquare :size="19" :stroke-width="1.8" />
          </span>
          <strong>아직 저장된 주말 코스가 없어요</strong>
          <p>오른쪽에서 원하는 동네와 분위기를 말해보세요.</p>
        </div>

        <template v-else>
          <span class="history-section-label">최근 대화</span>
          <button
            type="button"
            v-for="c in visibleChats"
            :key="c.requestId"
            class="history-item"
            :disabled="busy || !!route.query.plan"
            :class="{ selected: active === c.requestId }"
            @click="choose(c.requestId)"
          >
            <span class="history-item-title">{{ c.lastMessage || "새 주말 코스 대화" }}</span>
            <span class="history-item-meta">
              <small v-if="c.updatedAt">{{ age(c.updatedAt) }}</small>
              <span class="history-badge">
                {{
                  stepCounts[c.requestId]
                    ? stepCounts[c.requestId] + "곳"
                    : c.contextType === "WEEKEND"
                      ? "주말 코스"
                      : "퇴근길"
                }}
              </span>
            </span>
          </button>
        </template>
      </div>
    </aside>

    <!-- 우측 채팅 워크스페이스 -->
    <section class="card chat">
      <header class="chat-header">
        <span class="icon-squircle icon-circle--emerald" aria-hidden="true">
          <Sparkles :size="20" :stroke-width="1.8" />
        </span>
        <div>
          <h2>AI 빳대리 {{ route.query.plan ? "퇴근길" : "주말" }} 플래너</h2>
          <p>
            {{
              route.query.plan
                ? "바꾸고 싶은 장소나 조건을 알려주세요."
                : "원하는 지역과 분위기에 맞춰 동선까지 짜드려요."
            }}
          </p>
        </div>
      </header>

      <!-- 독립 스크롤 영역 -->
      <div class="thread" ref="thread">
        <!-- 초기 웰컴 뷰 (Empty Chat View) -->
        <div v-if="!messages.length && !busy" class="welcome-view">
          <div class="welcome-hero">
            <img
              class="mascot-badge is-hero"
              src="/images/bb_mascot/bb_coffee.png"
              alt="빳대리 주말 플래너 마스코트"
              width="82"
              height="82"
            />
            <h1>
              {{
                route.query.plan
                  ? "코스의 어느 부분을 바꿔볼까요?"
                  : "이번 주말, 어떻게 충전할까요?"
              }}
            </h1>
            <p>
              {{
                route.query.plan
                  ? "마음에 드는 곳은 남기고 원하는 조건만 편하게 말해보세요."
                  : "지역, 동행, 분위기만 알려주면 동선까지 짜드려요."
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
                <TossEmoji :symbol="card.emoji" :size="19" />
              </span>
              <span class="prompt-card-text">
                <strong>{{ card.title }}</strong>
                <small>{{ card.desc }}</small>
              </span>
            </button>
          </div>
        </div>

        <!-- 일반 채팅 스레드 (AI 에이전트 스타일) -->
        <template v-else>
          <div
            v-for="m in messages"
            :key="m.messageId"
            :class="['bubble', m.role.toLowerCase(), { 'has-course': !!m.planId, 'is-agent-turn': m.role === 'ASSISTANT' }]"
          >
            <div v-if="m.role === 'ASSISTANT'" class="agent-turn-head">
              <img
                :src="agentAvatarFor(m.text)"
                alt="빳대리"
                class="agent-turn-avatar"
                width="30"
                height="30"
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
                width="30"
                height="30"
              />
              <span class="agent-turn-name">빳대리</span>
              <span class="agent-turn-tag is-live">생각하는 중…</span>
            </div>
            <ChargingLoader :steps="aiLoadingSteps" :cards="1" compact />
          </div>
        </template>
      </div>

      <!-- 하단 입력창 -->
      <div class="composer">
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
            placeholder="원하는 동네, 요일, 분위기를 자유롭게 입력해 보세요…"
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
  </div>
</template>
