<script setup>
import { ref, onMounted, onBeforeUnmount, nextTick } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useApp, useAction } from "./store";
import ChatCourse from "./ChatCourse.vue";
const s = useApp(),
  route = useRoute(),
  router = useRouter(),
  { busy, error, run } = useAction(),
  chats = ref([]),
  messages = ref([]),
  active = ref(null),
  text = ref(String(route.query.text || "")),
  thread = ref(null);
onMounted(() =>
  run(async () => {
    chats.value = await s.api("/chats");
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
  const days = Math.floor((Date.now() / 1000 - t) / 86400);
  return days === 0 ? "오늘" : days === 1 ? "어제" : days + "일 전";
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
      .slice(0, 1200);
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
    error.value = "1,200자 이내의 TXT 또는 MD 메모를 선택해 주세요.";
    return;
  }
  try {
    const value = await file.text();
    if (value.length + text.value.length + 1 > 1200) {
      error.value = "첨부를 포함해 1,200자 이내로 줄여 주세요.";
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
    messages.value = [];
    active.value = null;
    messages.value = await s.api("/chats/" + id);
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
function send() {
  if (!text.value.trim()) return;
  run(async () => {
    const data = await s.api("/chats/messages", "POST", {
      text: text.value,
      chatId: active.value,
      planId: route.query.plan || null,
      version: route.query.version ? Number(route.query.version) : null,
    });
    active.value = data.chatId;
    messages.value = data.messages;
    text.value = "";
    await scroll();
    chats.value = await s.api("/chats");
    if (route.query.plan && data.messages.at(-1)?.planId) {
      s.notify("수정안을 만들었습니다. 일정에서 확인해 주세요.");
      router.push("/plans/" + route.query.plan);
    }
  });
}
</script>
<template>
  <div class="chat-grid">
    <aside class="card history">
      <h2>주말 코스 대화</h2>
      <small>최근 대화</small
      ><button @click="fresh" :disabled="busy" class="primary full">
        ✧ 새 코스 추천받기</button
      ><button
        v-for="c in chats"
        class="history-item"
        :disabled="busy || !!route.query.plan"
        :class="{ selected: active === c.id }"
        @click="choose(c.id)"
      >
        ◌ &nbsp; {{ c.title
        }}<small v-if="c.createdAt">{{ age(c.createdAt) }}</small>
      </button>
    </aside>
    <section class="card chat">
      <header>
        <img class="bot" src="/images/mascot.webp" alt="" />
        <div>
          <h2>AI 빳대리 {{ route.query.plan ? "퇴근길" : "주말" }} 플래너</h2>
          <p>
            {{
              route.query.plan
                ? "바꾸고 싶은 장소나 조건을 알려주세요."
                : "원하는 지역과 분위기에 맞춰 주말 코스를 찾아요."
            }}
          </p>
        </div>
      </header>
      <div class="thread" ref="thread">
        <div class="bubble assistant">
          {{ s.user?.nickname }}님,
          {{
            route.query.plan
              ? "어느 부분을 바꾸고 싶으세요?"
              : "이번 주말엔 어떤 충전이 필요하세요? 방문할 날짜, 지역과 원하는 활동을 알려주세요."
          }}
        </div>
        <div
          v-for="(m, i) in messages"
          :key="[active, i, m.planId].join('/')"
          :class="['bubble', m.role]"
        >
          {{ m.body
          }}<ChatCourse
            v-if="m.planId"
            :key="m.planId"
            :id="m.planId"
            :version="m.planVersion"
            :blocked="busy"
          />
        </div>
        <p v-if="busy" class="note" role="status">불러오는 중…</p>
      </div>
      <div class="composer">
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <div class="prompts">
          <button
            v-for="q in route.query.plan
              ? [
                  '두 번째 장소를 카페로 바꿔줘',
                  '걷는 시간을 줄여줘',
                  '첫 번째만 식당으로 바꿔줘',
                ]
              : messages.length
                ? [
                    '감성 카페도 추가해줘',
                    '다른 식당으로 교체',
                    '예산 5만 원 이내로 맞춰줘',
                  ]
                : [
                    '토요일 성수에서 전시와 카페',
                    '일요일 강남에서 가벼운 산책',
                    '주말 실내 데이트',
                  ]"
            @click="text = q"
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
        <form @submit.prevent="send">
          <button
            type="button"
            class="iconbtn"
            title="텍스트 메모 첨부"
            aria-label="텍스트 메모 첨부"
            @click="upload.click()"
          >
            <svg viewBox="0 0 24 24">
              <path
                d="M21 11 12 20a6 6 0 0 1-9-9l9-9a4.5 4.5 0 1 1 6.4 6.4l-9 9a2.3 2.3 0 1 1-3.3-3.3L15 5"
              />
            </svg>
          </button>
          <button
            type="button"
            class="iconbtn"
            aria-label="음성 입력"
            title="브라우저 음성 입력"
            :aria-pressed="listening"
            @click="dictate"
          >
            <svg viewBox="0 0 24 24">
              <rect x="9" y="2" width="6" height="13" rx="3" />
              <path d="M5 10a7 7 0 0 0 14 0M12 18v4" />
            </svg>
          </button>
          <input
            v-model="text"
            required
            maxlength="1200"
            placeholder="원하는 코스나 조건을 입력해 보세요…"
            aria-label="플래너에게 메시지"
          /><button
            class="send"
            aria-label="메시지 보내기"
            :disabled="busy || !text.trim()"
          >
            ➜
          </button>
        </form>
        <small
          >메모와 음성 입력을 확인하세요. 대화와 장소 후보가 AI에
          전달됩니다.</small
        >
      </div>
    </section>
  </div>
</template>
