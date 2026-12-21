<script setup>
import { ref, onMounted } from "vue";
import { useApp, useAction, clock, states } from "./store";
const props = defineProps({ id: String, version: Number, blocked: Boolean }),
  s = useApp(),
  d = ref(),
  { busy, error, run } = useAction();
onMounted(() =>
  run(async () => {
    const endpoint = "/plans/" + props.id;
    const initial = await s.api(endpoint);
    if (
      props.version &&
      initial.plan.version !== props.version &&
      initial.plan.state === "DRAFT"
    ) {
      if (!initial.versions.some((x) => x.version === props.version))
        throw Error(
          "조건이 변경된 이전 제안입니다. 최신 일정을 확인해 주세요.",
        );
      d.value = await s.api(endpoint + "?version=" + props.version);
    } else d.value = initial;
  }),
);
function confirmPlan() {
  if (props.blocked || d.value?.plan.id !== props.id) return;
  run(async () => {
    d.value = await s.api("/plans/" + props.id + "/confirmation", "PUT", {
      version: props.version || d.value.plan.version,
      expectedVersion: d.value.plan.version,
    });
    s.notify("추천 코스를 확정했습니다.");
  });
}
</script>
<template>
  <section class="chat-course">
    <template v-if="d && d.plan.id === id"
      ><h3>{{ d.plan.title }}</h3>
      <p v-for="{ step, place } in d.steps">
        <b>{{ clock(d.plan.departure, step.startMin) }}</b> {{ place.name }}
      </p></template
    >
    <div>
      <a
        v-if="d?.steps?.length"
        target="_blank"
        rel="noopener"
        class="outline"
        :href="
          'https://map.kakao.com/link/to/' +
          encodeURIComponent(d.steps[0].place.name) +
          ',' +
          d.steps[0].place.lat +
          ',' +
          d.steps[0].place.lng
        "
        >길찾기 열기</a
      >
      <RouterLink
        :to="
          '/plans/' +
          id +
          (version && d?.plan.version !== version ? '?version=' + version : '')
        "
        >추천 코스 확인하기 →</RouterLink
      ><button
        v-if="d?.plan.state === 'DRAFT'"
        class="primary"
        :disabled="busy || blocked || d.plan.id !== id"
        @click="confirmPlan"
      >
        이 코스로 확정하기</button
      ><small v-else-if="d">{{ states[d.plan.state] }}</small>
    </div>
    <small v-if="error">{{ error }}</small>
  </section>
</template>
