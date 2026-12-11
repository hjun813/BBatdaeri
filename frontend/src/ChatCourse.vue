<script setup>
import { ref, onMounted } from "vue";
import { useApp, useAction, clock, states } from "./store";
const props = defineProps({ id: String }),
  s = useApp(),
  d = ref(),
  { busy, error, run } = useAction();
onMounted(() => run(async () => (d.value = await s.api("/plans/" + props.id))));
function confirmPlan() {
  run(async () => {
    d.value = await s.api("/plans/" + props.id + "/confirmation", "PUT", {
      version: d.value.plan.version,
      expectedVersion: d.value.plan.version,
    });
    s.notify("주말 코스를 확정했습니다.");
  });
}
</script>
<template>
  <section class="chat-course">
    <template v-if="d"
      ><h3>{{ d.plan.title }}</h3>
      <p v-for="{ step, place } in d.steps">
        <b>{{ clock(d.plan.departure, step.startMin) }}</b> {{ place.name }}
      </p></template
    >
    <div>
      <RouterLink :to="'/plans/' + id">추천 코스 확인하기 →</RouterLink
      ><button
        v-if="d?.plan.state === 'DRAFT'"
        class="primary"
        :disabled="busy"
        @click="confirmPlan"
      >
        이 코스로 확정하기</button
      ><small v-else-if="d">{{ states[d.plan.state] }}</small>
    </div>
    <small v-if="error">{{ error }}</small>
  </section>
</template>
