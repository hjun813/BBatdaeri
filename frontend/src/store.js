import { defineStore } from "pinia";
import { ref } from "vue";

export const categories = {
  MIX: "알아서 조합",
  FOOD: "밥·카페만",
  CAFE: "카페",
  CULTURE: "볼거리만",
  OUTDOOR: "바람만",
};
export const modes = { TRANSIT: "대중교통", CAR: "자차", WALK: "도보" };
export const states = {
  DRAFT: "추천 초안",
  CONFIRMED: "확정 일정",
  COMPLETED: "충전 완료",
};
export const batteries = [
  [90, "가뿐해요", "🔋"],
  [50, "조금 지쳐요", "🌤️"],
  [20, "방전 직전!", "🪫"],
];
export const amount = (n) =>
  n < 0 ? "비용 확인 필요" : new Intl.NumberFormat("ko-KR").format(n) + "원";
export const seoulDate = () =>
  new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(
    new Date(),
  );
export function clock(iso, offset = 0) {
  return new Intl.DateTimeFormat("ko-KR", {
    timeZone: "Asia/Seoul",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  }).format(new Date(Date.parse(iso) + offset * 60000));
}
export const useApp = defineStore("planner", () => {
  const defaults = ref({}),
    user = ref(null),
    token = ref(""),
    ready = ref(false),
    notice = ref(""),
    catalog = ref({ stops: {}, places: [] }),
    battery = ref(new Date().getDay() === 1 ? 20 : 50);
  let refreshPending, timer;
  function notify(msg) {
    notice.value = msg;
    clearTimeout(timer);
    timer = setTimeout(() => (notice.value = ""), 4800);
  }
  function session(data) {
    user.value = data?.user ?? null;
    token.value = data?.accessToken ?? "";
  }
  async function raw(path, method, body, requestKey) {
    let res;
    try {
      res = await fetch("/api/v1" + path, {
        method,
        credentials: "same-origin",
        headers: {
          "Content-Type": "application/json",
          "X-Bbattery": "web",
          ...(requestKey ? { "Idempotency-Key": requestKey } : {}),
          ...(token.value ? { Authorization: "Bearer " + token.value } : {}),
        },
        body: body === undefined ? undefined : JSON.stringify(body),
      });
    } catch {
      throw Error(
        "서버에 연결하지 못했습니다. 연결을 확인한 뒤 다시 시도해 주세요.",
      );
    }
    const data = await res.text();
    let result;
    if (data) {
      try {
        result = JSON.parse(data);
      } catch {
        throw Error("서버 응답을 읽지 못했습니다. 잠시 후 다시 시도해 주세요.");
      }
    }
    if (!res.ok)
      throw Object.assign(
        Error(result?.message || "요청을 처리하지 못했습니다."),
        { status: res.status },
      );
    return result;
  }
  async function refresh() {
    refreshPending ??= raw("/auth/refresh", "POST")
      .then(session)
      .catch((e) => {
        if (e.status === 401) session(null);
        throw e;
      })
      .finally(() => (refreshPending = null));
    return refreshPending;
  }
  const pending = new Map();
  async function api(path, method = "GET", body) {
    const fingerprint = method + " " + path + " " + JSON.stringify(body);
    const once =
      (method === "POST" || method === "PATCH") &&
      /^\/(plans|recommendations|chats)/.test(path);
    if (once && pending.has(fingerprint)) return pending.get(fingerprint);
    const key = once
      ? crypto.randomUUID?.() ||
        Array.from(crypto.getRandomValues(new Uint8Array(16)), (n) =>
          n.toString(16).padStart(2, "0"),
        ).join("")
      : null;
    const execute = async () => {
      try {
        return await raw(path, method, body, key);
      } catch (e) {
        if (e.status !== 401 || !token.value || path.startsWith("/auth/"))
          throw e;
        await refresh();
        return raw(path, method, body, key);
      }
    };
    const task = execute();
    if (once) pending.set(fingerprint, task);
    try {
      return await task;
    } finally {
      if (once) pending.delete(fingerprint);
    }
  }
  async function loadDefaults() {
    defaults.value = await api("/recommendations/defaults");
  }
  async function init() {
    try {
      await refresh();
    } catch (e) {
      if (e.status !== 401) notify(e.message);
    } finally {
      ready.value = true;
    }
  }
  async function loadCatalog() {
    if (!catalog.value.places.length) catalog.value = await api("/catalog");
  }
  return {
    defaults,
    loadDefaults,
    user,
    token,
    ready,
    notice,
    catalog,
    battery,
    notify,
    api,
    session,
    init,
    loadCatalog,
  };
});
export function useAction() {
  const busy = ref(false),
    error = ref("");
  async function run(fn) {
    if (busy.value) return;
    busy.value = true;
    error.value = "";
    try {
      return await fn();
    } catch (e) {
      error.value = e.message;
    } finally {
      busy.value = false;
    }
  }
  return { busy, error, run };
}
