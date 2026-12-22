<script setup>
import { ref, computed, watch, nextTick } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useApp, useAction, planPath, shortStation } from "./store";
import ChatCourse from "./ChatCourse.vue";
import {
  X,
  ArrowUp,
  Maximize2,
  RotateCcw,
  Sparkles,
  LogIn,
} from "lucide-vue-next";

const s = useApp();
const route = useRoute();
const router = useRouter();
const { busy, error, run } = useAction();

const open = ref(false);
const bubbleDismissed = ref(false);
const activeId = ref(null);
const messages = ref([]);
const text = ref("");
const threadEl = ref(null);

const hidden = computed(
  () => route.path === "/" || route.path === "/chat" || route.path === "/login",
);
const isMapPage = computed(() => route.path === "/");

const workStationLabel = computed(() => {
  const name = s.commute?.workStation?.name;
  if (!name) return "회사 근처";
  const clean = shortStation(name);
  return clean.endsWith("역") ? clean : clean + "역";
});

const contextPersona = computed(() => {
  const work = workStationLabel.value;
  if (route.path === "/explore") {
    return {
      avatar: "/images/bb_mascot/bb_movie.png",
      bubble: "퇴근 후 19시 상영작, 제가 골라드릴까요?",
      prompts: [
        "오늘 퇴근 후 19시 이후 볼 만한 공연이나 영화 코스 짜줘",
        `${work} 근처에서 저녁 먹고 가볍게 들를 곳 추천해줘`,
        "비 오는 날 실내에서 쉬다 갈 코스 추천해줘",
      ],
    };
  }
  if (route.path === "/records") {
    return {
      avatar: "/images/bb_mascot/bb_restaurant.png",
      bubble: "이번 달 충전 기록 점검 중이시네요! 다음 코스도 맡겨주세요",
      prompts: [
        "이번 주말 성수 전시·카페 코스 짜줘",
        "오늘 야근해서 다리 아파, 조용한 카페 하나만",
        `${work} 5분 컷 혼밥 맛집 찾아줘`,
      ],
    };
  }
  if (route.path === "/commute") {
    return {
      avatar: "/images/bb_mascot/bb_map.png",
      bubble: "동선만 정해주시면 칼퇴 코스는 제가 다 짜올게요!",
      prompts: [
        "오늘 야근해서 다리 아파, 조용한 카페 하나만",
        `${work} 5분 컷 혼밥 맛집 추천해줘`,
        "주말 강남 가벼운 산책과 브런치 코스 짜줘",
      ],
    };
  }
  if (s.battery < 40) {
    return {
      avatar: "/images/bb_mascot/bb_zero.png",
      bubble: `저도 방전 직전이에요… ${work} 5분 컷 국밥집 찾아둘까요?`,
      prompts: [
        "오늘 야근해서 다리 아파, 조용한 카페 하나만",
        `${work} 근처 5분 컷 든든한 혼밥 맛집 찾아줘`,
        "이동 최소화해서 1시간만 쉬다 갈 코스 짜줘",
      ],
    };
  }
  if (s.battery >= 75) {
    return {
      avatar: "/images/bb_mascot/bb_basic.png",
      bubble: "오늘 체력 좋으시네요! 성수 전시 한 바퀴 어때요?",
      prompts: [
        "성수에서 감성 전시 보고 여유로운 카페 코스 짜줘",
        "퇴근 후 바람 쐬며 산책하기 좋은 코스 추천해줘",
        "분위기 좋은 저녁 맛집이랑 카페 코스 추천해줘",
      ],
    };
  }
  return {
    avatar: "/images/bb_mascot/bb_coffee.png",
    bubble: "조금 지치셨죠? 동선 안 벗어나는 조용한 카페 찾아드릴까요?",
    prompts: [
      "오늘 야근해서 다리 아파, 조용한 카페 하나만",
      `${work} 근처 가볍게 저녁 먹을 곳 추천해줘`,
      "토요일 성수 전시·카페 코스 짜줘",
    ],
  };
});

// Switch avatar inside the drawer based on recent conversation topic
const drawerAvatar = computed(() => {
  const last = [...messages.value].reverse().find((m) => m.text)?.text || "";
  if (/카페|커피|디저트|브런치/.test(last)) return "/images/bb_mascot/bb_coffee.png";
  if (/국밥|맛집|식당|밥|저녁|혼밥/.test(last)) return "/images/bb_mascot/bb_restaurant.png";
  if (/영화|공연|전시|상영/.test(last)) return "/images/bb_mascot/bb_movie.png";
  if (/동선|지도|산책|거리/.test(last)) return "/images/bb_mascot/bb_map.png";
  return contextPersona.value.avatar;
});

watch(
  [() => route.path, () => Math.floor(s.battery / 35)],
  () => {
    bubbleDismissed.value = false;
  },
);

async function scrollThread() {
  await nextTick();
  if (threadEl.value) {
    threadEl.value.scrollTo({
      top: threadEl.value.scrollHeight,
      behavior: "smooth",
    });
  }
}

function toggleDrawer() {
  open.value = !open.value;
  if (open.value) {
    bubbleDismissed.value = true;
    scrollThread();
  }
}

function resetChat() {
  activeId.value = null;
  messages.value = [];
  text.value = "";
  error.value = "";
}

function openFullChat() {
  open.value = false;
  router.push(
    text.value.trim()
      ? { path: "/chat", query: { text: text.value.trim() } }
      : "/chat",
  );
}

function sendPrompt(promptText) {
  if (busy.value) return;
  text.value = promptText;
  send();
}

function send() {
  const trimmed = text.value.trim();
  if (!trimmed || busy.value) return;
  if (!s.user) {
    open.value = false;
    router.push({ path: "/login", query: { next: route.fullPath } });
    return;
  }
  run(async () => {
    const optimisticId = "tmp-" + Date.now();
    messages.value = [
      ...messages.value,
      { messageId: optimisticId, role: "USER", text: trimmed },
    ];
    text.value = "";
    await scrollThread();

    if (!activeId.value) {
      const created = await s.api("/plan-requests", "POST", {
        contextType: "WEEKEND",
      });
      activeId.value = created.requestId;
    }
    await s.api(planPath(activeId.value) + "/messages", "POST", {
      text: trimmed,
    });
    messages.value = await s.listAll(planPath(activeId.value) + "/messages");
    await scrollThread();
  });
}
</script>

<template>
  <div
    v-if="!hidden"
    class="agent-dock"
    :class="{ 'is-map-page': isMapPage, 'is-open': open }"
  >
    <!-- 미니 퀵챗 드로어 (빳대리 호출창) -->
    <Transition name="agent-pop">
      <section
        v-if="open"
        class="agent-drawer card"
        role="dialog"
        aria-label="빳대리 퀵챗 호출창"
      >
        <header class="agent-drawer-head">
          <div class="agent-drawer-id">
            <div class="agent-drawer-avatar-wrap">
              <img
                :src="drawerAvatar"
                alt="빳대리"
                class="agent-drawer-avatar"
                width="42"
                height="42"
              />
              <span class="agent-online-dot" aria-hidden="true"></span>
            </div>
            <div>
              <div class="agent-drawer-title-row">
                <strong>빳대리</strong>
                <span class="agent-role-tag">퇴근설계팀</span>
              </div>
              <small class="agent-status-line">
                <span class="agent-status-dot" aria-hidden="true"></span>
                온라인 · 지도 보면서 바로 호출
              </small>
            </div>
          </div>

          <div class="agent-drawer-actions">
            <button
              v-if="messages.length"
              type="button"
              class="agent-head-btn"
              title="새 호출"
              aria-label="새 호출 시작"
              :disabled="busy"
              @click="resetChat"
            >
              <RotateCcw :size="15" :stroke-width="2" />
            </button>
            <button
              type="button"
              class="agent-head-btn"
              title="전체 채팅으로 열기"
              aria-label="전체 채팅으로 열기"
              @click="openFullChat"
            >
              <Maximize2 :size="15" :stroke-width="2" />
            </button>
            <button
              type="button"
              class="agent-head-btn"
              title="닫기"
              aria-label="빳대리 호출창 닫기"
              @click="open = false"
            >
              <X :size="16" :stroke-width="2.1" />
            </button>
          </div>
        </header>

        <!-- 비로그인 안내 -->
        <div v-if="!s.user" class="agent-login-gate">
          <img
            :src="contextPersona.avatar"
            alt=""
            width="68"
            height="68"
            class="agent-gate-img"
          />
          <p class="agent-gate-msg">
            “안녕하세요! 퇴근설계팀 <strong>빳대리</strong>입니다.<br />
            로그인만 해주시면 퇴근길 코스를 바로 올려드릴게요!”
          </p>
          <RouterLink
            class="primary agent-gate-btn"
            :to="{ path: '/login', query: { next: route.fullPath } }"
            @click="open = false"
          >
            <LogIn :size="15" :stroke-width="2" />
            <span>로그인하고 빳대리 호출하기</span>
          </RouterLink>
        </div>

        <!-- 로그인 상태 퀵챗 스레드 -->
        <template v-else>
          <div class="agent-thread" ref="threadEl">
            <!-- 빳대리 기본 인사 -->
            <div class="agent-msg is-assistant">
              <div class="agent-msg-bubble">
                {{ s.user.nickname }}님, 오늘 퇴근 후 어디로 모실까요?
                지도 보시면서 편하게 말씀만 주시면 바로 코스안 올려드릴게요!
              </div>
            </div>

            <!-- 빠른 호출 칩 (대화 시작 전) -->
            <div v-if="!messages.length && !busy" class="agent-quick-chips">
              <button
                type="button"
                v-for="p in contextPersona.prompts"
                :key="p"
                class="agent-chip-btn"
                @click="sendPrompt(p)"
              >
                <Sparkles :size="12" :stroke-width="2.1" aria-hidden="true" />
                <span>{{ p }}</span>
              </button>
            </div>

            <!-- 실제 메시지 목록 -->
            <div
              v-for="m in messages"
              :key="m.messageId"
              class="agent-msg"
              :class="m.role === 'USER' ? 'is-user' : 'is-assistant'"
            >
              <div v-if="m.text" class="agent-msg-bubble">{{ m.text }}</div>
              <ChatCourse
                v-if="m.planId && activeId"
                :key="m.planId"
                :id="activeId"
                :version="m.planId"
                class="agent-inline-course"
              />
            </div>

            <!-- 빳대리 응답 대기 인디케이터 -->
            <div v-if="busy" class="agent-msg is-assistant">
              <div class="agent-msg-bubble is-typing">
                <span class="agent-typing-dots" aria-hidden="true">
                  <i></i><i></i><i></i>
                </span>
                <span>빳대리가 동선 맞춰 코스 짜오는 중…</span>
              </div>
            </div>
          </div>

          <p v-if="error" class="agent-error" role="alert">{{ error }}</p>

          <form class="agent-composer" @submit.prevent="send">
            <input
              v-model="text"
              type="text"
              maxlength="500"
              placeholder="예: 오늘 야근해서 다리 아파, 조용한 카페 하나만"
              aria-label="빳대리에게 요청 입력"
              :disabled="busy"
            />
            <button
              type="submit"
              class="agent-send-btn"
              :class="{ ready: !!text.trim() && !busy }"
              :disabled="busy || !text.trim()"
              aria-label="보내기"
            >
              <ArrowUp :size="16" :stroke-width="2.2" />
            </button>
          </form>
        </template>
      </section>
    </Transition>

    <!-- 플로팅 빳대리 캐릭터 버튼 + 상황별 한 줄 말풍선 -->
    <div class="agent-launcher-row">
      <Transition name="agent-bubble">
        <div
          v-if="!open && !bubbleDismissed"
          class="agent-speech-bubble"
          role="button"
          tabindex="0"
          @click="toggleDrawer"
          @keydown.enter="toggleDrawer"
        >
          <span class="agent-speech-text">{{ contextPersona.bubble }}</span>
          <button
            type="button"
            class="agent-speech-close"
            aria-label="말풍선 닫기"
            @click.stop="bubbleDismissed = true"
          >
            <X :size="12" :stroke-width="2.2" />
          </button>
        </div>
      </Transition>

      <button
        type="button"
        class="agent-fab"
        :class="{ 'is-active': open }"
        :aria-label="open ? '빳대리 호출창 닫기' : '빳대리 에이전트 호출하기'"
        :aria-expanded="open"
        @click="toggleDrawer"
      >
        <img
          :src="contextPersona.avatar"
          alt="빳대리 에이전트"
          class="agent-fab-img"
          width="54"
          height="54"
        />
        <span class="agent-fab-dot" aria-hidden="true"></span>
        <span class="agent-fab-tag">빳대리</span>
      </button>
    </div>
  </div>
</template>
