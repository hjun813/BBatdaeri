<script setup>
import { ref } from "vue";
import { useApp, useAction } from "./store";
const props = defineProps({ title: String, stops: Object });
const stop = defineModel("stop"),
  address = defineModel("address");
const s = useApp(),
  query = ref(""),
  results = ref([]),
  searched = ref(false),
  { busy, error, run } = useAction();
function search() {
  run(async () => {
    searched.value = false;
    results.value = [];
    results.value = await s.api(
      "/addresses?q=" + encodeURIComponent(query.value.trim()),
    );
    searched.value = true;
  });
}
function pick(a) {
  address.value = a;
  stop.value = a.label;
  results.value = [];
  searched.value = false;
  query.value = "";
}
function preset(e) {
  stop.value = e.target.value;
  address.value = null;
}
</script>
<template>
  <fieldset class="address-field">
    <legend>{{ title }}</legend>
    <div class="search-row">
      <input
        v-model="query"
        :aria-label="title + ' 주소 검색'"
        placeholder="도로명·지번 또는 건물명"
        maxlength="120"
        @keydown.enter.prevent="search"
      /><button type="button" :disabled="busy || !query.trim()" @click="search">
        {{ busy ? "검색 중…" : "검색" }}
      </button>
    </div>
    <p v-if="error" role="alert" class="error">{{ error }}</p>
    <p v-if="searched && !results.length" class="note">검색 결과가 없습니다.</p>
    <button
      class="address-choice"
      type="button"
      v-for="a in results"
      :key="a.address + a.label"
      @click="pick(a)"
    >
      <b>{{ a.label }}</b> {{ a.address }}
    </button>
    <p v-if="address" class="note">선택 위치 · {{ address.address }}</p>
    <label
      >역으로 선택<select :value="address ? '' : stop" @change="preset">
        <option v-if="address" disabled value="">검색한 위치 사용 중</option>
        <option v-for="(_, name) in stops" :value="name">{{ name }}</option>
      </select></label
    >
  </fieldset>
</template>
