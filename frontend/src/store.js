import { defineStore } from "pinia";
import { ref } from "vue";

export const categories = {
  MIX: "알아서 조합",
  PERFORMANCE: "식사 + 공연",
  MOVIE: "식사 + 영화",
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
  [90, "가뿐해요", "high"],
  [50, "조금 지쳐요", "mid"],
  [20, "방전 직전!", "low"],
];
export function batteryTone(level) {
  if (level >= 80)
    return {
      key: "high",
      color: "#10B981",
      gradient: "linear-gradient(90deg, #10B981 0%, #34D399 100%)",
      glow: "0 0 14px rgba(16, 185, 129, 0.55)",
      label: "여유",
      caption: "여유로운 저녁 코스를 즐겨보세요",
      matchTag: "여유로운 탐방",
    };
  if (level >= 40)
    return {
      key: "mid",
      color: "#F59E0B",
      gradient: "linear-gradient(90deg, #F59E0B 0%, #FBBF24 100%)",
      glow: "0 0 14px rgba(245, 158, 11, 0.55)",
      label: "보통",
      caption: "부담 없이 기분 전환하기 좋은 상태예요",
      matchTag: "균형 잡힌 충전",
    };
  return {
    key: "low",
    color: "#FF6B6B",
    gradient: "linear-gradient(90deg, #FF6B6B 0%, #F59E0B 100%)",
    glow: "0 0 16px rgba(255, 107, 107, 0.65)",
    label: "방전 직전",
    caption: "최소 동선으로 빠르게 에너지를 채워요",
    matchTag: "체력 소모 최소",
  };
}
export function shortStation(name) {
  if (!name) return "";
  return name.length > 2 && name.endsWith("역") ? name.slice(0, -1) : name;
}
export function stationDisplayName(name) {
  const base = shortStation(name?.trim());
  if (!base || /역(?:\s|$)|호선$/.test(base)) return base;
  return base + "역";
}
export function formatDuration(totalMinutes) {
  if (!Number.isFinite(totalMinutes) || totalMinutes <= 0) return "0분";
  const hours = Math.floor(totalMinutes / 60);
  const mins = totalMinutes % 60;
  if (hours && mins) return `${hours}시간 ${mins}분`;
  if (hours) return `${hours}시간`;
  return `${mins}분`;
}
export function lineColor(lineName) {
  if (!lineName) return "#0F6B46";
  const s = String(lineName);
  if (s.includes("1호선")) return "#0052A4";
  if (s.includes("2호선")) return "#00A84D";
  if (s.includes("3호선")) return "#EF7C1C";
  if (s.includes("4호선")) return "#00A5DE";
  if (s.includes("5호선")) return "#996CAC";
  if (s.includes("6호선")) return "#CD7C2F";
  if (s.includes("7호선")) return "#747F00";
  if (s.includes("8호선")) return "#E6186C";
  if (s.includes("9호선")) return "#BDB092";
  if (s.includes("신분당")) return "#D4003B";
  if (s.includes("분당")) return "#F5A200";
  if (s.includes("경의")) return "#77C4A3";
  if (s.includes("공항")) return "#0090D2";
  if (s.includes("경춘")) return "#0C8E72";
  if (s.includes("우이")) return "#B0CE18";
  if (s.includes("신림")) return "#6789CA";
  if (s.includes("GTX")) return "#9A6292";
  return "#0F6B46";
}
export const amount = (n) =>
  n == null || n < 0 ? "비용 확인 필요" : new Intl.NumberFormat("ko-KR").format(n) + "원";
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
export const fatigueByBattery = { 20: "HIGH", 50: "MEDIUM", 90: "LOW" };
export function fatigueForBattery(level) {
  if (level >= 75) return "LOW";
  if (level >= 40) return "MEDIUM";
  return "HIGH";
}
export const batteryByFatigue = { HIGH: 20, MEDIUM: 50, LOW: 90 };
export const planPath = (requestId) => "/plan-requests/" + requestId;
export const courseLink = (requestId, planId, source) => ({
  path: "/plans/" + requestId,
  query: {
    ...(planId ? { version: planId } : {}),
    ...(source === "commute" ? { source } : {}),
  },
});

export function resolveTrip(commute, source) {
  const point = (station) =>
    station && {
      latitude: station.latitude,
      longitude: station.longitude,
    };
  const returnTo = point(commute?.homeStation) ?? null;
  if (source === "commute") {
    if (!commute?.workStation) throw Error("출퇴근 동선에서 회사 근처 역을 저장해 주세요.");
    return Promise.resolve({ origin: point(commute.workStation), returnTo });
  }
  if (!window.isSecureContext || !navigator.geolocation) {
    throw Error("현재 위치는 HTTPS 또는 localhost에서 사용할 수 있어요.");
  }
  return new Promise((resolve, reject) => {
    navigator.geolocation.getCurrentPosition(
      ({ coords: { latitude, longitude, accuracy } }) =>
        resolve({ origin: { latitude, longitude }, returnTo, accuracy }),
      ({ code }) =>
        reject(
          Error(
            code === 1
              ? "위치 접근을 허용하거나 저장한 회사 근처 역에서 출발해 주세요."
              : "현재 위치를 확인하지 못했어요. 위치 서비스를 확인해 주세요.",
          ),
        ),
      { enableHighAccuracy: true, maximumAge: 0, timeout: 20000 },
    );
  });
}

export function afterWorkInput(route, options, battery, transport, excludePlaceIds = null) {
  const isTwoHourMulti = options.extraBudgetMinutes === 120;
  let preferredCategories;
  if (isTwoHourMulti) {
    preferredCategories =
      options.category === "OUTDOOR"
        ? ["RESTAURANT", "OUTDOOR"]
        : ["RESTAURANT", "CAFE"];
  } else {
    preferredCategories =
      options.category === "MIX"
        ? []
        : options.category === "PERFORMANCE"
          ? ["RESTAURANT", "PERFORMANCE"]
          : options.category === "MOVIE"
            ? ["RESTAURANT", "MOVIE"]
            : [options.category];
  }
  const excluded = Array.isArray(excludePlaceIds)
    ? excludePlaceIds.filter(Boolean)
    : [];
  return {
    contextType: "AFTER_WORK",
    fatigueLevel: fatigueForBattery(battery),
    ...route,
    transport,
    ...(isTwoHourMulti
      ? { availableMinutes: 180, maxStops: 2 }
      : options.extraBudgetMinutes == null
        ? { availableMinutes: options.availableMin }
        : { extraBudgetMinutes: options.extraBudgetMinutes }),
    visitAt: options.time ? options.time + ":00+09:00" : null,
    preferredCategories,
    ...(excluded.length ? { excludePlaceIds: excluded } : {}),
  };
}

export const useApp = defineStore("planner", () => {
  const user = ref(null),
    token = ref(""),
    ready = ref(false),
    notice = ref(""),
    commute = ref(null),
    activeRequests = ref(0),
    routeLoading = ref(false),
    battery = ref(new Date().getDay() === 1 ? 20 : 50);
  const tripLocations = new Map();
  let refreshPending, timer;
  function notify(msg) {
    notice.value = msg;
    clearTimeout(timer);
    timer = setTimeout(() => (notice.value = ""), 4800);
  }
  function session(data) {
    if (user.value?.userId !== data?.user?.userId) {
      tripLocations.clear();
      commute.value = null;
    }
    user.value = data?.user ?? null;
    token.value = data?.accessToken ?? "";
  }
  async function raw(path, method, body, requestKey) {
    activeRequests.value += 1;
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
    } finally {
      activeRequests.value = Math.max(0, activeRequests.value - 1);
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
        { status: res.status, code: result?.code },
      );
    return result;
  }
  async function refresh() {
    refreshPending ??= raw("/auth/refresh", "POST")
      .then(async (data) => {
        token.value = data.accessToken;
        if (!user.value) user.value = await raw("/users/me", "GET");
      })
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
      /^\/plan-requests(?=$|[/?])/.test(path);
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
  async function loadCommute() {
    try {
      const data = await api("/users/me/active-commute");
      data.isPlace = !data.workStation.stationId;
      commute.value = data;
      return data;
    } catch (failure) {
      if (failure.code === "COMMUTE_NOT_FOUND") {
        commute.value = null;
        return null;
      }
      throw failure;
    }
  }
  async function listAll(path) {
    const items = [];
    const separator = path.includes("?") ? "&" : "?";
    let cursor;
    do {
      const query =
        cursor == null
          ? path
          : path + separator + "cursor=" + encodeURIComponent(cursor);
      const page = await api(query);
      items.push(...page.items);
      cursor = page.nextCursor;
    } while (cursor != null);
    return items;
  }
  function rememberTrip(requestId, route) {
    tripLocations.set(requestId, route);
  }
  async function tripFor(requestId, source = "current") {
    const previous = tripLocations.get(requestId);
    if (previous) return previous;
    const { origin, returnTo } = await resolveTrip(await loadCommute(), source);
    const route = { origin, returnTo };
    rememberTrip(requestId, route);
    return route;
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

  return {
    loadCommute,
    listAll,
    rememberTrip,
    tripFor,
    user,
    token,
    ready,
    notice,
    commute,
    activeRequests,
    routeLoading,
    battery,
    notify,
    api,
    session,
    init,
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
