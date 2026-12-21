<script setup>
import AddressField from "./AddressField.vue";
import { ref, reactive, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useApp, useAction, modes, categories } from "./store";
const s = useApp(),
  route = useRoute(),
  router = useRouter(),
  { busy, error, run } = useAction(),
  signup = ref(false);
const form = reactive({
  work: null,
  home: null,
  email: "",
  password: "",
  nickname: s.user?.nickname || "",
  workStop: s.user?.workStop || "강남역",
  homeStop: s.user?.homeStop || "판교역",
  transport: s.user?.transport || "TRANSIT",
  dislikedTags: [...(s.user?.dislikedTags || [])],
});
onMounted(() => {
  if (route.path === "/commute")
    run(async () => {
      await s.loadCatalog();
      const current = await s.api("/users/me/commute");
      for (const key of ["work", "home"])
        if (
          current[key] &&
          !Object.hasOwn(s.catalog.stops, current[key].address)
        )
          form[key] = current[key];
    });
});
function submit() {
  run(async () => {
    if (route.path === "/login") {
      if (signup.value)
        await s.api("/auth/signup", "POST", {
          email: form.email,
          password: form.password,
          nickname: form.nickname,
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
      s.user = await s.api("/users/me/commute", "PUT", form);
      s.notify("동선을 저장했습니다.");
      router.push("/");
    } else {
      s.user = await s.api("/users/me", "PATCH", { nickname: form.nickname });
      s.notify("회원 정보를 저장했습니다.");
    }
  });
}
function exit(remove) {
  if (
    remove &&
    !confirm("계정을 탈퇴하면 일정과 충전 기록도 삭제됩니다. 탈퇴할까요?")
  )
    return;
  run(async () => {
    await s.api(
      remove ? "/users/me" : "/auth/logout",
      remove ? "DELETE" : "POST",
    );
    s.session(null);
    router.replace("/");
    s.notify(remove ? "탈퇴했습니다." : "로그아웃했습니다.");
  });
}
</script>
<template>
  <section class="card narrow">
    <template v-if="route.path === '/login'"
      ><img class="mini-mascot" src="/images/mascot.webp" alt="" />
      <h1>{{ signup ? "회원가입" : "로그인" }}</h1>
      <p>나의 퇴근길 코스와 충전 기록을 이어가세요.</p>
      <form @submit.prevent="submit">
        <label
          >이메일<input
            type="email"
            v-model="form.email"
            autocomplete="email"
            required
            maxlength="190" /></label
        ><label
          >비밀번호<input
            type="password"
            v-model="form.password"
            :autocomplete="signup ? 'new-password' : 'current-password'"
            required
            :minlength="signup ? 8 : 1"
            placeholder="8자 이상" /></label
        ><label v-if="signup"
          >닉네임 (선택)<input
            v-model="form.nickname"
            maxlength="40"
            placeholder="직장인" /></label
        ><button class="primary full" :disabled="busy">
          {{ signup ? "가입하고 시작하기" : "로그인" }}
        </button>
      </form>
      <button
        class="text-btn"
        @click="
          signup = !signup;
          error = '';
        "
      >
        {{ signup ? "이미 계정이 있어요 · 로그인" : "처음이에요 · 회원가입" }}
      </button></template
    >
    <template v-else-if="route.path === '/commute'"
      ><h1>출퇴근 동선 설정</h1>
      <p>
        주소를 검색하거나 가까운 역을 선택하세요. 검색어는 카카오에, 경로 조회
        시 위치는 교통 제공처에 전송됩니다.
      </p>
      <form @submit.prevent="submit">
        <AddressField
          title="회사"
          :stops="s.catalog.stops"
          v-model:stop="form.workStop"
          v-model:address="form.work"
        />
        <AddressField
          title="집"
          :stops="s.catalog.stops"
          v-model:stop="form.homeStop"
          v-model:address="form.home"
        />
        <label
          >주 이동 수단<select v-model="form.transport">
            <option v-for="(v, k) in modes" :value="k">{{ v }}</option>
          </select></label
        >
        <fieldset class="avoid">
          <legend>피하고 싶은 장소 · 여러 개 선택 가능</legend>
          <label
            v-for="[k, v] in [
              ['FOOD', '식당'],
              ['CAFE', '카페'],
              ['CULTURE', '문화시설'],
              ['OUTDOOR', '야외'],
            ]"
            :key="k"
            ><input type="checkbox" v-model="form.dislikedTags" :value="k" />{{
              v
            }}</label
          >
        </fieldset>
        <button :disabled="busy" class="primary full">동선 저장</button>
      </form></template
    >
    <template v-else
      ><h1>마이페이지</h1>
      <form @submit.prevent="submit">
        <label
          >이메일 (가입 계정)<input :value="s.user?.email" readonly /></label
        ><label
          >닉네임<input
            v-model="form.nickname"
            required
            maxlength="40" /></label
        ><button class="primary full" :disabled="busy">회원 정보 저장</button>
      </form>
      <div class="account-links">
        <RouterLink to="/commute">출퇴근 동선 설정 →</RouterLink
        ><button @click="exit(false)">로그아웃</button
        ><button class="danger" @click="exit(true)">회원 탈퇴</button>
      </div></template
    >
    <p v-if="error" class="error" role="alert">{{ error }}</p>
  </section>
</template>
