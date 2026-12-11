<script setup>
import { ref, onMounted, nextTick } from "vue";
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
function choose(id) {
  run(async () => {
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
        ◌ &nbsp; {{ c.title }}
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
        <div v-for="(m, i) in messages" :key="i" :class="['bubble', m.role]">
          {{ m.body }}<ChatCourse v-if="m.planId" :id="m.planId" />
        </div>
        <p v-if="busy" class="note" role="status">불러오는 중…</p>
      </div>
      <div class="composer">
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <div class="prompts">
          <button
            v-for="q in route.query.plan
              ? ['두 번째 장소를 카페로 바꿔줘', '걷는 시간을 줄여줘']
              : ['토요일 성수에서 전시와 카페', '일요일 강남에서 가벼운 산책']"
            @click="text = q"
          >
            {{ q }}
          </button>
        </div>
        <form @submit.prevent="send">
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
        <small>입력한 대화와 시범 장소 후보를 AI에 전송합니다.</small>
      </div>
    </section>
  </div>
</template>
