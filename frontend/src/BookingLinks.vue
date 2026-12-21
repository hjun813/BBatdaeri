<script setup>
import { computed, ref, watch } from "vue";

const props = defineProps({ session: Object, triggerClass: String });
const links = computed(() => {
  if (props.session?.bookingLinks?.length) return props.session.bookingLinks;
  const url = props.session?.bookingUrl;
  return url ? [{ name: new URL(url).hostname, url }] : [];
});
const open = ref(false);
const trigger = ref(null);
const above = ref(false);
const left = ref(0);

function show() {
  const box = trigger.value.getBoundingClientRect();
  above.value = window.innerHeight - box.bottom < 260 && box.top > 260;
  left.value = Math.max(12 - box.left, Math.min(0, window.innerWidth - 252 - box.left));
  open.value = true;
}

watch(open, (visible, _, cleanup) => {
  if (!visible) return;
  const outside = event => {
    if (!trigger.value?.parentElement.contains(event.target)) open.value = false;
  };
  document.addEventListener("pointerdown", outside);
  cleanup(() => document.removeEventListener("pointerdown", outside));
});

function toggle(event) {
  if (open.value && event.pointerType !== "mouse") open.value = false;
  else show();
}

function leave(event) {
  if (!event.currentTarget.contains(event.relatedTarget)) open.value = false;
}
</script>

<template>
  <div v-if="links.length" class="booking"
    @pointerenter="$event.pointerType === 'mouse' && show()"
    @pointerleave="$event.pointerType === 'mouse' && !$event.currentTarget.querySelector('a:focus') && (open = false)"
    @focusout="leave" @keydown.esc.stop="open = false; trigger.focus()">
    <button ref="trigger" type="button" :class="triggerClass" :aria-expanded="open"
      @click="toggle">
      예매처 열기 <span aria-hidden="true">{{ open ? "▴" : "▾" }}</span>
    </button>
    <div v-if="open" class="popup" :class="{ above }" :style="{ left: left + 'px' }">
      <div class="links">
        <a v-for="link in links" :key="link.url" :href="link.url"
          target="_blank" rel="noopener noreferrer">
          {{ link.name }} <span aria-hidden="true">↗</span>
        </a>
      </div>
    </div>
  </div>
</template>

<style scoped>
.booking { position: relative; display: inline-block; padding: 0; }
.booking .outline { width: 100%; font-size: inherit; padding: 7px 12px; }
.popup { position: absolute; top: 100%; z-index: 20; padding: 6px 0; width: min(240px, 90vw); }
.above { top: auto; bottom: 100%; }
.links {
  padding: 6px;
  max-height: min(230px, 45vh);
  overflow: auto;
  border-radius: 14px;
  border: 1px solid var(--border);
  background: var(--surface);
  box-shadow: 0 8px 24px #24184a24;
}
.links a {
  display: flex;
  justify-content: space-between;
  padding: 11px;
  gap: 8px;
  border-radius: 9px;
  font-size: 14px;
  overflow-wrap: anywhere;
  white-space: normal;
}
.links a:hover, .links a:focus-visible { background: #8253ff18; }
</style>
