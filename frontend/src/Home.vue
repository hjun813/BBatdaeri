<script setup>
import { ref, computed, nextTick, onMounted, onBeforeUnmount, watch } from "vue";
import { useRouter } from "vue-router";
import {
  useApp,
  useAction,
  batteries,
  batteryTone,
  modes,
  clock,
  seoulDate,
  shortStation,
  formatDuration,
  lineColor,
  resolveTrip,
  afterWorkInput,
  courseLink,
} from "./store";
import Options from "./Options.vue";
import MovieGuide from "./MovieGuide.vue";
import TossEmoji from "./TossEmoji.vue";
import ChargingLoader from "./ChargingLoader.vue";
import ExploreMap from "./ExploreMap.vue";
import {
  Search,
  SlidersHorizontal,
  ChevronDown,
  ArrowRight,
  ArrowUpRight,
  Sparkles,
  RefreshCw,
  MapPin,
  Plus,
  X,
  Clock,
  Map as MapIcon,
  List as ListIcon,
  TrainFront,
  Car,
  Footprints,
} from "lucide-vue-next";

const s = useApp(),
  router = useRouter(),
  { busy, error, run } = useAction();

// Commute & After-work recommender state
const options = ref({ category: "CAFE", extraBudgetMinutes: 30, time: "" });
const fullCourseOptions = ref({ category: "MIX", availableMin: 180 });
const filterOpen = ref(false),
  source = ref("current"),
  commute = ref(null),
  selectedTransport = ref("TRANSIT"),
  corridorOnly = ref(true),
  result = ref(null),
  activePlanIndex = ref(0);

const transportModes = [
  { key: "TRANSIT", label: "대중교통", icon: TrainFront },
  { key: "WALK", label: "도보", icon: Footprints },
  { key: "CAR", label: "자차", icon: Car },
];
const resultSource = ref("current");
const resultOrigin = ref(null);
const resultHome = ref(null);
const resultBattery = ref(s.battery);
const showAlternatives = ref(false);
const recoveryChoices = ref(null);
const recommendationResults = ref(null);
const recommending = ref(false);

// Explore Places & Map sync state
const places = ref([]);
const placesLoading = ref(false);
const searchQuery = ref("");
const activeTab = ref("ALL");
const hoveredPlaceId = ref(null);
const selectedPlace = ref(null);
const mobileView = ref("list"); // 'list' | 'map'

// Today's Events
const events = ref([]);
const brokenPosters = ref({});

function markPosterBroken(key) {
  brokenPosters.value = { ...brokenPosters.value, [key]: true };
}

// Smooth battery percentage count-up/down
const displayBattery = ref(s.battery);
let rafId;
watch(
  () => s.battery,
  (target, prev) => {
    cancelAnimationFrame(rafId);
    const startVal = Number.isFinite(displayBattery.value)
      ? displayBattery.value
      : prev ?? target;
    const startTime = performance.now();
    const duration = 380;
    const step = (now) => {
      const progress = Math.min(1, (now - startTime) / duration);
      const eased = 1 - Math.pow(1 - progress, 3);
      displayBattery.value = Math.round(
        startVal + (target - startVal) * eased,
      );
      if (progress < 1) rafId = requestAnimationFrame(step);
    };
    rafId = requestAnimationFrame(step);
  },
);
onBeforeUnmount(() => cancelAnimationFrame(rafId));

const tone = computed(() => batteryTone(s.battery));
const resultTone = computed(() => batteryTone(resultBattery.value));
const hasCustomOptions = computed(() => !!options.value.time);

const picks = computed(() => result.value?.options ?? []);
const activePlan = computed(() => picks.value[activePlanIndex.value] ?? null);
const shortBreakResult = computed(() => result.value?.conditions.extraBudgetMinutes != null);
const collapsedPicks = computed(() => shortBreakResult.value && resultTone.value.key === "low" && picks.value.length > 1);
const visiblePicks = computed(() => collapsedPicks.value && !showAlternatives.value ? picks.value.slice(0, 1) : picks.value);
const nextBudget = computed(() => result.value?.conditions.extraBudgetMinutes < 90
  ? result.value.conditions.extraBudgetMinutes + 30 : null);
const directHomeLink = computed(() => resultHome.value
  ? `https://map.kakao.com/link/to/${encodeURIComponent("집")},${resultHome.value.latitude},${resultHome.value.longitude}`
  : null);

const batteryEmojis = { high: "⚡", mid: "🌤️", low: "🪫" };

const exploreTabs = [
  { key: "ALL", label: "추천" },
  { key: "FOOD", label: "식사·카페" },
  { key: "CULTURE", label: "문화·전시" },
  { key: "SHOPPING", label: "쇼핑·몰링" },
  { key: "OUTDOOR", label: "야외·산책" },
  { key: "EVENTS", label: "영화·공연" },
];

const areaLabels = {
  KR_11680: "강남",
  KR_11200: "성수·성동",
  KR_11110: "종로",
  KR_11140: "명동·을지로",
  KR_11440: "마포·홍대",
  KR_11710: "송파·잠실",
  KR_11170: "용산·이태원",
  KR_11350: "노원·중계",
  KR_11650: "서초·교대",
  KR_11560: "여의도·영등포",
  SEOUL_GANGNAM: "강남",
  SEOUL_SEONGDONG: "성수·성동",
  SEOUL_JONGNO: "종로",
  SEOUL_MAPO: "마포·홍대",
  SEOUL_SONGPA: "송파·잠실",
  SEOUL_YONGSAN: "용산",
  SEOUL_NOWON: "노원",
  SEOUL_SEOCHO: "서초",
};

const categoryLabels = {
  RESTAURANT: "식사·저녁",
  FOOD: "식사·카페",
  CAFE: "카페",
  CULTURE: "문화·전시",
  OUTDOOR: "야외·산책",
  ATTRACTION: "볼거리",
  SHOPPING: "쇼핑·몰링",
  PERFORMANCE: "공연",
  MOVIE: "영화",
};

const transportShort = { WALK: "도보", TRANSIT: "이동", CAR: "차량" };

const brokenPlaces = ref({});

function markPlaceImageBroken(id) {
  brokenPlaces.value = { ...brokenPlaces.value, [id]: true };
}

function placeImage(place) {
  if (place.imageUrl && !brokenPlaces.value[place.placeId]) {
    return place.imageUrl;
  }
  const cat = place.foodType || place.category;
  if (cat === "CAFE") return "/images/cafe.webp";
  if (cat === "FOOD" || cat === "RESTAURANT") return "/images/food.webp";
  if (cat === "OUTDOOR") return "/images/outdoor.webp";
  if (place.name?.includes("서점") || place.name?.includes("북"))
    return "/images/bookshop.webp";
  return "/images/culture.webp";
}

function areaName(code) {
  if (!code) return "서울";
  return areaLabels[code] || code.replace(/^SEOUL_/, "서울 ");
}

function shortLine(lineName) {
  if (!lineName) return "";
  return lineName.replace(/^수도권\s*/, "").replace(/^서울\s*/, "");
}

function stationLabel(name) {
  if (commute.value?.isPlace) return name;
  if (!name) return "";
  const clean = shortStation(name);
  return clean.endsWith("역") ? clean : clean + "역";
}

function courseTitle(plan) {
  const names = (plan.steps ?? []).map((st) => st.name).filter(Boolean);
  if (names.length === 1) return names[0];
  if (names.length > 1) return names.join(" · ");
  return (plan.summary || "추천 퇴근 코스").replace(/^\d+\.\s*/, "");
}

function courseEventTag(plan) {
  const step = (plan.steps ?? []).find((st) => st.eventSession);
  if (!step) return null;
  const kind = step.eventSession.kind === "MOVIE" ? "영화" : "공연";
  return `${kind} ${clock(step.eventSession.startsAt)}`;
}

function courseReason(plan) {
  const eventStep = (plan.steps ?? []).find((st) => st.eventSession && st.recommendationReason);
  if (eventStep) return eventStep.recommendationReason;
  const first = plan.steps?.[0];
  if (first?.recommendationReason) return first.recommendationReason;
  return "퇴근길 동선에 맞춰 추천한 맞춤 충전 코스예요";
}

const originDisplayName = computed(() =>
  resultOrigin.value?.stationName
    ? stationLabel(resultOrigin.value.stationName)
    : "현재 위치",
);

const loadingSteps = computed(() => {
  const routeText =
    commute.value?.workStation?.name && commute.value?.homeStation?.name
      ? `${shortStation(commute.value.workStation.name)} → ${shortStation(commute.value.homeStation.name)}`
      : "오늘의";
  const batteryStep =
    s.battery < 40
      ? `배터리 ${s.battery}%시라니… 역세권 위주로 추리는 중입니다`
      : s.battery >= 75
        ? `배터리 ${s.battery}%시라니! 여유 있게 즐길 만한 곳까지 추리는 중입니다`
        : `배터리 ${s.battery}%에 맞춰 부담 없는 역세권 스팟을 추리는 중입니다`;
  return [
    `${routeText} 퇴근길, 제가 먼저 지도 펼쳐보고 있습니다`,
    batteryStep,
    "집에 도착할 시각까지 계산하고 있어요",
  ];
});

function distanceKm(lat1, lng1, lat2, lng2) {
  const toRad = (deg) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2;
  return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function pointToSegmentKm(pLat, pLng, aLat, aLng, bLat, bLng) {
  const cosLat = Math.cos(((aLat + bLat) / 2) * (Math.PI / 180));
  const px = pLng * cosLat;
  const py = pLat;
  const ax = aLng * cosLat;
  const ay = aLat;
  const bx = bLng * cosLat;
  const by = bLat;
  const dx = bx - ax;
  const dy = by - ay;
  const lenSq = dx * dx + dy * dy;
  const t = lenSq === 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / lenSq));
  const projLat = ay + t * dy;
  const projLng = (ax + t * dx) / (cosLat || 1);
  return distanceKm(pLat, pLng, projLat, projLng);
}

const filteredPlaces = computed(() => {
  const raw = searchQuery.value.trim().toLowerCase();
  const q = raw.length > 2 && raw.endsWith("역") ? raw.slice(0, -1) : raw;
  const isAreaSearch =
    q && Object.keys(areaByKeyword).some((k) => q.includes(k));
  const work = commute.value?.workStation;
  const home = commute.value?.homeStation;
  const maxCorridorKm = selectedTransport.value === "WALK" ? 2.2 : 3.2;

  return places.value.filter((p) => {
    const matchTab =
      activeTab.value === "ALL" ||
      activeTab.value === "EVENTS" ||
      p.category === activeTab.value ||
      p.foodType === activeTab.value;
    const matchQuery =
      !q ||
      isAreaSearch ||
      p.name.toLowerCase().includes(q) ||
      areaName(p.areaCode).toLowerCase().includes(q);
    if (!matchTab || !matchQuery) return false;
    if (corridorOnly.value && !q && work && home) {
      const d = pointToSegmentKm(
        Number(p.latitude),
        Number(p.longitude),
        work.latitude,
        work.longitude,
        home.latitude,
        home.longitude,
      );
      return d <= maxCorridorKm;
    }
    return true;
  });
});

const shelves = computed(() => {
  if (activeTab.value === "EVENTS") return [];
  if (activeTab.value !== "ALL" || searchQuery.value.trim()) {
    return [
      {
        key: "filtered",
        title: searchQuery.value.trim()
          ? `'${searchQuery.value.trim()}' 검색 결과`
          : exploreTabs.find((t) => t.key === activeTab.value)?.label || "추천 장소",
        items: filteredPlaces.value,
      },
    ];
  }
  const byFood = filteredPlaces.value.filter(
    (p) => p.category === "FOOD" || p.foodType === "RESTAURANT" || p.foodType === "CAFE",
  );
  const byCulture = filteredPlaces.value.filter((p) => p.category === "CULTURE");
  const byShopping = filteredPlaces.value.filter((p) => p.category === "SHOPPING");
  const byOutdoor = filteredPlaces.value.filter((p) => p.category === "OUTDOOR");
  const groups = [];
  if (byFood.length) groups.push({ key: "food", title: "퇴근 후 식사 · 카페", items: byFood });
  if (byCulture.length)
    groups.push({ key: "culture", title: "가볍게 들르는 문화 · 전시", items: byCulture });
  if (byShopping.length)
    groups.push({ key: "shopping", title: "퇴근 후 쇼핑 · 몰링", items: byShopping });
  if (byOutdoor.length)
    groups.push({ key: "outdoor", title: "바람 쐬기 좋은 산책 스팟", items: byOutdoor });
  if (!groups.length && filteredPlaces.value.length) {
    groups.push({ key: "all", title: "서울 충전 스팟", items: filteredPlaces.value });
  }
  return groups;
});

const groupedEvents = computed(() => {
  const map = new Map();
  for (const item of events.value) {
    const key = `${item.title}__${item.venueName}`;
    if (!map.has(key)) {
      map.set(key, {
        key,
        title: item.title,
        venueName: item.venueName,
        posterUrl: item.posterUrl || null,
        kind: item.session?.kind || "MOVIE",
        posterUrl: item.posterUrl,
        sessions: [],
      });
    } else if (!map.get(key).posterUrl && item.posterUrl) {
      map.get(key).posterUrl = item.posterUrl;
    }
    map.get(key).sessions.push(item.session);
  }
  return Array.from(map.values())
    .map((group) => ({
      ...group,
      times: [...group.sessions]
        .sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt))
        .slice(0, 3),
    }))
    .slice(0, 6);
});

const areaByKeyword = {
  강남: "KR_11680",
  역삼: "KR_11680",
  삼성: "KR_11680",
  선릉: "KR_11680",
  성수: "KR_11200",
  성동: "KR_11200",
  왕십리: "KR_11200",
  종로: "KR_11110",
  광화문: "KR_11110",
  혜화: "KR_11110",
  대학로: "KR_11110",
  명동: "KR_11140",
  을지로: "KR_11140",
  홍대: "KR_11440",
  마포: "KR_11440",
  합정: "KR_11440",
  잠실: "KR_11710",
  송파: "KR_11710",
  용산: "KR_11170",
  이태원: "KR_11170",
  노원: "KR_11350",
  중계: "KR_11350",
  서초: "KR_11650",
  교대: "KR_11650",
  여의도: "KR_11560",
  영등포: "KR_11560",
};

let searchTimer;
async function loadPlaces(keyword = "") {
  placesLoading.value = true;
  try {
    const raw = keyword.trim();
    const clean = raw.length > 2 && raw.endsWith("역") ? raw.slice(0, -1) : raw;
    if (clean) {
      const params = new URLSearchParams({ limit: "60" });
      const matchedArea = Object.entries(areaByKeyword).find(([k]) =>
        clean.includes(k),
      );
      if (matchedArea) {
        params.set("areaCode", matchedArea[1]);
      } else {
        params.set("query", clean);
      }
      const data = await s.api("/places?" + params.toString());
      places.value = Array.isArray(data) ? data : [];
    } else {
      // Fetch balanced buckets per category so newly imported categories never crowd out restaurants/cafes
      const workName = commute.value?.workStation?.name || "";
      const workArea = Object.entries(areaByKeyword).find(([k]) => workName.includes(k))?.[1];
      const queries = [
        "/places?category=FOOD&query=KR_11&limit=40",
        "/places?category=CULTURE&query=KR_11&limit=30",
        "/places?category=SHOPPING&query=KR_11&limit=30",
        "/places?category=OUTDOOR&query=KR_11&limit=20",
      ];
      if (workArea) {
        queries.unshift(`/places?category=FOOD&areaCode=${workArea}&limit=24`);
      }
      const settled = await Promise.allSettled(queries.map((url) => s.api(url)));
      const dedup = new Map();
      for (const res of settled) {
        if (res.status === "fulfilled" && Array.isArray(res.value)) {
          for (const item of res.value) {
            if (!dedup.has(item.placeId)) dedup.set(item.placeId, item);
          }
        }
      }
      places.value = Array.from(dedup.values());
    }
  } catch {
    places.value = [];
  } finally {
    placesLoading.value = false;
  }
}

watch(searchQuery, (val) => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(() => loadPlaces(val), 260);
});

async function loadEvents() {
  if (!s.user) return;
  try {
    const data = await s.api(
      "/event-sessions?" + new URLSearchParams({ date: seoulDate() }),
    );
    events.value = Array.isArray(data) ? data : [];
  } catch {
    events.value = [];
  }
}

onMounted(() => {
  loadPlaces();
  if (s.user) {
    run(async () => {
      commute.value = await s.loadCommute();
      if (commute.value?.workStation) source.value = "commute";
      if (commute.value?.transport) selectedTransport.value = commute.value.transport;
      if (!searchQuery.value.trim()) loadPlaces();
    });
    loadEvents();
  }
});

watch(
  () => s.user?.userId,
  (uid) => {
    if (uid) {
      s.loadCommute().then((c) => {
        commute.value = c;
        if (c?.workStation) source.value = "commute";
        if (c?.transport) selectedTransport.value = c.transport;
      }).catch(() => {});
      loadEvents();
    }
  },
);

function selectPlace(place) {
  selectedPlace.value = place;
}

function sendPlaceToChat(place) {
  router.push({
    path: "/chat",
    query: {
      text: `${place.name} 포함해서 ${areaName(place.areaCode)} 근처 충전 코스 짜줘`,
    },
  });
}

function create(fullCourse = false) {
  run(async () => {
    if (!s.user) return router.push({ path: "/login", query: { next: "/" } });
    recommending.value = true;
    selectedPlace.value = null;
    try {
      if (!fullCourse && !commute.value?.homeStation) {
        throw Error("귀가 시간을 계산할 수 있도록 집 근처 역이나 장소를 먼저 저장해 주세요.");
      }
      const departureSource = source.value;
      const chosenOptions = fullCourse ? { ...fullCourseOptions.value, time: options.value.time } : { ...options.value };
      const chosenTransport = selectedTransport.value;
      const stationName =
        departureSource === "commute" ? commute.value?.workStation.name : null;
      const { origin, returnTo, accuracy } = await resolveTrip(
        commute.value,
        departureSource,
      );
      if (departureSource === "current" && accuracy > 1000) {
        throw Error(
          "현재 위치 오차가 약 " +
            Math.ceil(accuracy / 1000) +
            "km예요. 위치를 다시 확인하거나 저장한 직장을 출발지로 선택해 주세요.",
        );
      }
      const trip = { origin, returnTo };
      const chosenBattery = s.battery;
      const minCraftDelay = new Promise((resolve) => setTimeout(resolve, 1650));
      const [recommendation] = await Promise.all([
        s.api(
          "/plan-requests?optionCount=3",
          "POST",
          afterWorkInput(
            trip,
            chosenOptions,
            chosenBattery,
            chosenTransport,
          ),
        ),
        minCraftDelay,
      ]);
      s.rememberTrip(recommendation.requestId, trip);
      resultSource.value = departureSource;
      resultOrigin.value = { ...origin, accuracy, stationName };
      resultHome.value = returnTo;
      resultBattery.value = chosenBattery;
      activePlanIndex.value = 0;
      showAlternatives.value = false;
      result.value = recommendation;
    } finally {
      recommending.value = false;
    }
    await nextTick();
    recommendationResults.value?.scrollIntoView({ block: "nearest" });
  });
}

function retryWithMoreTime() {
  const conditions = result.value.conditions;
  options.value = {
    category: conditions.categories[0],
    extraBudgetMinutes: nextBudget.value,
    time: conditions.visitAt.slice(0, 16),
  };
  selectedTransport.value = conditions.transport;
  source.value = resultSource.value;
  create();
}

function chooseAnotherBreak() {
  const choice = recoveryChoices.value?.querySelector('[aria-label="쉬는 방식"] button[aria-checked="true"]');
  choice?.focus();
}

function toggleAlternatives() {
  showAlternatives.value = !showAlternatives.value;
  if (!showAlternatives.value) activePlanIndex.value = 0;
}
</script>

<template>
  <div class="mindtrip-shell" :class="'mobile-' + mobileView">
    <!-- 우측 풀-블리드 인터랙티브 지도 -->
    <div class="mindtrip-map-layer">
      <ExploreMap
        :places="filteredPlaces"
        :hovered-place-id="hoveredPlaceId"
        :selected-place-id="selectedPlace?.placeId ?? null"
        :commute="commute"
        :transport="selectedTransport"
        :active-plan="activePlan"
        :active-plan-index="activePlanIndex"
        @select-place="selectPlace"
        @hover-place="(id) => (hoveredPlaceId = id)"
      />

      <!-- 지도 하단 플로팅 코스 요약 바 -->
      <Transition name="toast-slide">
        <div v-if="activePlan && !selectedPlace" class="mt-route-bottom-bar card">
          <div class="mt-route-bottom-info">
            <span class="mt-route-bottom-eyebrow">빳대리 퇴근 제안 {{ activePlanIndex + 1 }}안</span>
            <p class="mt-route-bottom-path">
              <strong>{{ originDisplayName }}</strong>
              <template v-for="step in activePlan.steps" :key="step.stepNo">
                <span> → {{ step.name }}</span>
              </template>
              <span v-if="commute?.homeStation">
                → {{ stationLabel(commute.homeStation.name) }}
              </span>
              <i>|</i>
              <span>약 {{ formatDuration(activePlan.totalMinutes) }}</span>
            </p>
            <div class="mt-route-bottom-track">
              <div class="mt-route-bottom-fill"></div>
            </div>
          </div>
          <RouterLink
            class="btn-neutral mt-route-bottom-btn"
            :to="courseLink(result.requestId, activePlan.planId, resultSource)"
          >
            <span>상세 · 길안내</span>
            <ArrowRight :size="14" :stroke-width="2" />
          </RouterLink>
        </div>
      </Transition>

      <!-- 지도 위 선택된 장소 플로팅 프리뷰 카드 -->
      <Transition name="toast-slide">
        <div v-if="selectedPlace" class="map-place-popover card">
          <button
            type="button"
            class="map-popover-close"
            aria-label="닫기"
            @click="selectedPlace = null"
          >
            <X :size="15" :stroke-width="2" />
          </button>
          <img
            :src="placeImage(selectedPlace)"
            :alt="selectedPlace.name"
            class="map-popover-thumb"
            referrerpolicy="no-referrer"
            @error="markPlaceImageBroken(selectedPlace.placeId)"
          />
          <div class="map-popover-body">
            <span class="map-popover-cat">
              {{ categoryLabels[selectedPlace.foodType || selectedPlace.category] || "충전 스팟" }}
              · {{ areaName(selectedPlace.areaCode) }}
            </span>
            <h3>{{ selectedPlace.name }}</h3>
            <p class="map-popover-meta">
              <Clock :size="12" :stroke-width="2" aria-hidden="true" />
              <span>예상 체류 약 {{ selectedPlace.expectedStayMin }}분</span>
            </p>
            <div class="map-popover-actions">
              <button
                type="button"
                class="primary map-popover-cta"
                @click="sendPlaceToChat(selectedPlace)"
              >
                <Sparkles :size="13" :stroke-width="2" />
                <span>이 장소로 코스 짜기</span>
              </button>
              <a
                class="outline map-popover-map"
                target="_blank"
                rel="noopener"
                :href="
                  'https://map.kakao.com/link/to/' +
                  encodeURIComponent(selectedPlace.name) +
                  ',' +
                  selectedPlace.latitude +
                  ',' +
                  selectedPlace.longitude
                "
              >
                길찾기 ↗
              </a>
            </div>
          </div>
        </div>
      </Transition>
    </div>

    <!-- 좌측 플로팅 화이트 탐색 & 퇴근 추천 패널 -->
    <section class="mindtrip-panel" aria-label="퇴근길 탐색 및 코스 추천">
      <div class="mt-panel-header">
        <!-- 상단 지역/동선 타이틀 (Mindtrip 'Seoul ⌄' 스타일) -->
        <div class="mt-location-row">
          <RouterLink to="/place-commute" class="mt-location-title">
            <template v-if="commute">
              <span
                class="line-dot"
                :style="{ backgroundColor: lineColor(commute.workStation.lineName) }"
              ></span>
              <span>{{ commute.isPlace ? commute.workStation.name : shortStation(commute.workStation.name) }}</span>
              <ArrowRight :size="16" :stroke-width="2.2" class="mt-loc-arrow" />
              <span
                class="line-dot"
                :style="{ backgroundColor: lineColor(commute.homeStation.lineName) }"
              ></span>
              <span>{{ commute.isPlace ? commute.homeStation.name : shortStation(commute.homeStation.name) }}</span>
            </template>
            <template v-else>
              <span>서울 퇴근길</span>
            </template>
            <ChevronDown :size="18" :stroke-width="2.2" class="mt-loc-caret" />
          </RouterLink>

          <span class="mt-user-greeting">
            {{ s.user ? s.user.nickname + "님" : "게스트" }}
          </span>
        </div>

        <!-- 빳대리 시그니처: 컴팩트 배터리 바(프리셋 + 직접 슬라이더) + 마스코트 + 원클릭 코스 추천 -->
        <div class="mt-battery-strip">
          <div class="mt-battery-main">
            <img
              class="mt-battery-mascot"
              :src="
                s.battery < 40
                  ? '/images/bb_mascot/bb_zero.png'
                  : '/images/bb_mascot/bb_basic.png'
              "
              alt="빳대리 마스코트"
              width="58"
              height="58"
            />
            <div class="mt-battery-content">
              <div class="mt-battery-top">
                <div class="mt-battery-readout">
                  <span class="mt-battery-label">퇴근 배터리</span>
                  <strong :style="{ color: tone.color }">{{ displayBattery }}%</strong>
                  <span class="mt-battery-badge" :style="{ color: tone.color }">
                    {{ tone.label }}
                  </span>
                </div>
                <div class="mt-fatigue-pills" role="group" aria-label="피로도 빠른 선택">
                  <button
                    type="button"
                    v-for="[n, label, key] in batteries"
                    :key="n"
                    :class="['mt-fatigue-btn', 'is-' + key, { active: tone.key === key }]"
                    @click="s.battery = n"
                  >
                    <TossEmoji :symbol="batteryEmojis[key]" :size="14" />
                    <span>{{ key === "high" ? "가뿐" : key === "mid" ? "지침" : "방전" }}</span>
                  </button>
                </div>
              </div>

              <div class="mt-battery-bar-row">
                <div class="mt-battery-slider-wrap">
                  <div class="mt-battery-track">
                    <div
                      class="mt-battery-fill"
                      :style="{
                        width: s.battery + '%',
                        background: tone.gradient,
                        boxShadow: tone.glow,
                      }"
                    ></div>
                  </div>
                  <input
                    type="range"
                    min="0"
                    max="100"
                    step="5"
                    v-model.number="s.battery"
                    class="mt-battery-slider"
                    aria-label="내 퇴근 배터리 직접 조절"
                  />
                </div>
              </div>
            </div>
          </div>
        </div>

        <div ref="recoveryChoices" class="mt-short-break">
          <Options v-model="options" choices-only />
          <RouterLink v-if="s.user && !commute?.homeStation" class="text-btn" to="/commute">
            귀가 위치 설정
          </RouterLink>
          <button type="button" class="primary mt-recommend-btn" :disabled="busy" @click="create()">
            <Sparkles :size="14" :stroke-width="2" aria-hidden="true" />
            <span>{{ recommending ? "찾는 중…" : "퇴근 코스 추천" }}</span>
          </button>
        </div>

        <!-- Mindtrip 스타일 검색창 + 조건 필터 버튼 -->
        <div class="mt-search-row">
          <div class="mt-search-input">
            <Search :size="16" :stroke-width="1.9" class="mt-search-icon" aria-hidden="true" />
            <input
              v-model="searchQuery"
              type="text"
              placeholder="장소, 동네 이름으로 검색 (예: 강남역, 성수, 카페)"
              aria-label="장소 검색"
            />
            <button
              v-if="searchQuery"
              type="button"
              class="mt-clear-btn"
              aria-label="검색어 지우기"
              @click="searchQuery = ''"
            >
              <X :size="14" :stroke-width="2" />
            </button>
          </div>
          <button
            type="button"
            class="mt-filter-btn"
            :class="{ active: filterOpen || hasCustomOptions }"
            @click="filterOpen = !filterOpen"
            :aria-expanded="filterOpen"
          >
            <SlidersHorizontal :size="14" :stroke-width="2" />
            <span>조건</span>
            <span v-if="hasCustomOptions" class="mt-filter-dot" aria-hidden="true"></span>
          </button>
        </div>

        <!-- 접히는 세부 추천 조건 -->
        <div class="condition-accordion" :class="{ open: filterOpen }">
          <div class="condition-accordion-inner">
            <div class="mt-filter-drawer">
              <div class="mt-filter-row">
                <div v-if="commute" class="opt-group">
                  <span class="opt-label">
                    <MapPin :size="12" :stroke-width="2.1" aria-hidden="true" />
                    <span>출발 위치</span>
                  </span>
                  <div class="opt-seg-group" role="radiogroup" aria-label="출발 위치">
                    <button
                      type="button"
                      role="radio"
                      class="opt-seg-btn"
                      :class="{ active: source === 'commute' }"
                      :aria-checked="source === 'commute'"
                      @click="source = 'commute'"
                    >
                      {{ commute.isPlace ? commute.workStation.name : stationLabel(commute.workStation.name) }}
                    </button>
                    <button
                      type="button"
                      role="radio"
                      class="opt-seg-btn"
                      :class="{ active: source === 'current' }"
                      :aria-checked="source === 'current'"
                      @click="source = 'current'"
                    >
                      현재 위치 (GPS)
                    </button>
                  </div>
                </div>
                <Options v-model="options" schedule-only />
                <details class="mt-full-course">
                  <summary>여러 곳을 들르는 코스 조건</summary>
                  <Options v-model="fullCourseOptions" choices-only />
                  <button type="button" class="outline" :disabled="busy" @click="create(true)">여러 곳 코스 추천</button>
                </details>
              </div>
            </div>
          </div>
        </div>

        <!-- 이동 수단 빠른 전환 + 동선 반경 필터 바 -->
        <div class="mt-mode-bar">
          <div class="mt-transport-pills" role="radiogroup" aria-label="이동 수단 선택">
            <button
              type="button"
              role="radio"
              v-for="m in transportModes"
              :key="m.key"
              class="mt-transport-pill"
              :class="{ active: selectedTransport === m.key }"
              :aria-checked="selectedTransport === m.key"
              @click="selectedTransport = m.key"
            >
              <component :is="m.icon" :size="13" :stroke-width="2" aria-hidden="true" />
              <span>{{ m.label }}</span>
            </button>
          </div>
          <button
            v-if="commute && !searchQuery.trim()"
            type="button"
            class="mt-corridor-toggle"
            :class="{ active: corridorOnly }"
            @click="corridorOnly = !corridorOnly"
          >
            <span>{{ corridorOnly ? "동선 주변만" : "서울 전체" }}</span>
          </button>
        </div>

        <!-- 카테고리 탭 (Mindtrip 'For you / Experiences / Restaurants' 스타일) -->
        <nav class="mt-tabs" aria-label="탐색 카테고리">
          <button
            type="button"
            v-for="tab in exploreTabs"
            :key="tab.key"
            :class="{ active: activeTab === tab.key }"
            @click="activeTab = tab.key"
          >
            {{ tab.label }}
          </button>
        </nav>
      </div>

      <!-- 패널 내부 독립 스크롤 콘텐츠 -->
      <div class="mt-panel-scroll">
        <p v-if="error" class="error" role="alert">{{ error }}</p>

        <!-- 추천 로딩 상태 -->
        <div v-if="recommending" class="mt-section">
          <ChargingLoader :steps="loadingSteps" :cards="2" compact />
        </div>

        <!-- 추천 퇴근 코스 결과 (지도와 실시간 동선 연동) -->
        <div v-else-if="result" ref="recommendationResults" class="mt-section mt-results-section">
          <div class="mt-section-head">
            <div class="mt-results-title-wrap">
              <img
                class="mascot-badge is-sm"
                src="/images/bb_mascot/bb_restaurant.png"
                alt=""
                width="38"
                height="38"
              />
              <div>
                <h2>빳대리의 퇴근 제안서</h2>
                <p class="mt-section-sub">
                  {{ originDisplayName }} {{ clock(result.conditions.visitAt) }} 출발 ·
                  <template v-if="shortBreakResult">+{{ result.conditions.extraBudgetMinutes }}분 · </template>
                  <strong :style="{ color: resultTone.color }">{{ resultTone.label }} 맞춤</strong>
                </p>
              </div>
            </div>
            <div class="mt-results-actions">
              <button type="button" class="mt-mini-btn" :disabled="busy" @click="create(!shortBreakResult)">
                <RefreshCw :size="13" :stroke-width="2" :class="{ spin: busy }" />
                <span>다시 추천</span>
              </button>
              <button
                type="button"
                class="mt-mini-btn"
                aria-label="추천 결과 닫기"
                @click="result = null"
              >
                <X :size="13" :stroke-width="2" />
              </button>
            </div>
          </div>

          <div v-if="!picks.length && shortBreakResult" class="mt-no-break">
            <p class="note">퇴근길에 +{{ result.conditions.extraBudgetMinutes }}분 안에 들를 곳을 찾지 못했어요.</p>
            <div class="mt-break-actions">
              <a v-if="directHomeLink" class="outline" :href="directHomeLink" target="_blank" rel="noopener noreferrer">
                오늘은 바로 귀가하기 <ArrowUpRight :size="13" aria-hidden="true" />
              </a>
              <button v-if="nextBudget" type="button" class="outline" :disabled="busy" @click="retryWithMoreTime">
                +{{ nextBudget }}분으로 다시 보기
              </button>
              <button v-else type="button" class="outline" @click="chooseAnotherBreak">다른 쉬는 방식으로 보기</button>
            </div>
          </div>
          <p v-else-if="!picks.length" class="note">
            조건에 맞는 코스가 없어요. 오늘은 바로 집에 가서 배터리를 채워볼까요?
          </p>

          <div v-else class="mt-course-strip" id="short-break-results">
            <article
              v-for="(plan, idx) in visiblePicks"
              :key="plan.planId"
              class="mt-course-card"
              :class="{ active: activePlanIndex === idx }"
              @mouseenter="activePlanIndex = idx"
              @click="activePlanIndex = idx"
            >
              <div v-if="shortBreakResult" class="mt-break-times">
                <strong>{{ clock(plan.estimatedHomeAt) }} 귀가 예상</strong>
                <span>{{ plan.steps[0].plannedStayMinutes }}분 체류</span>
                <span>직행 대비 이동 +{{ plan.extraTravelMinutes }}분</span>
              </div>
              <div v-else class="mt-course-top">
                <div class="mt-break-times">
                  <span class="match-tag">{{ resultTone.matchTag }}</span>
                  <span v-if="courseEventTag(plan)" class="match-tag">{{ courseEventTag(plan) }}</span>
                </div>
                <span class="mt-course-time">약 {{ formatDuration(plan.totalMinutes) }}</span>
              </div>
              <h3>{{ courseTitle(plan) }}</h3>
              <p class="mt-course-reason">{{ courseReason(plan) }}</p>
              <div class="mt-course-foot">
                <span v-if="!shortBreakResult && plan.estimatedHomeAt">
                  <strong>{{ clock(plan.estimatedHomeAt) }}</strong> 귀가 예상
                </span>
                <RouterLink
                  class="mt-course-detail"
                  :to="courseLink(result.requestId, plan.planId, resultSource)"
                  @click.stop
                >
                  상세 보기
                  <ArrowRight :size="13" :stroke-width="2" />
                </RouterLink>
              </div>
            </article>
          </div>
          <button
            v-if="collapsedPicks"
            type="button"
            class="text-btn mt-other-breaks"
            aria-controls="short-break-results"
            :aria-expanded="showAlternatives"
            @click="toggleAlternatives"
          >
            {{ showAlternatives ? "다른 제안 접기" : "다른 제안 보기" }}
          </button>
        </div>

        <!-- Mindtrip 스타일 가로 스크롤 사진 카드 쉘프 -->
        <div v-if="placesLoading" class="mt-section">
          <div class="mt-shelf-skeleton">
            <div v-for="n in 4" :key="n" class="mt-card-skeleton" aria-hidden="true">
              <div class="mt-card-skeleton-img"></div>
              <div class="skeleton-bar w-70"></div>
              <div class="skeleton-bar w-50"></div>
            </div>
          </div>
        </div>

        <template v-else>
          <section v-for="shelf in shelves" :key="shelf.key" class="mt-section">
            <div class="mt-section-head">
              <h2>{{ shelf.title }}</h2>
              <span class="mt-section-count">{{ shelf.items.length }}곳</span>
            </div>

            <div class="mt-shelf">
              <article
                v-for="place in shelf.items"
                :key="place.placeId"
                class="shelf-card"
                :class="{
                  hovered: hoveredPlaceId === place.placeId,
                  selected: selectedPlace?.placeId === place.placeId,
                }"
                @mouseenter="hoveredPlaceId = place.placeId"
                @mouseleave="hoveredPlaceId = null"
                @click="selectPlace(place)"
              >
                <div class="shelf-thumb-wrap">
                  <img
                    :src="placeImage(place)"
                    :alt="place.name"
                    loading="lazy"
                    referrerpolicy="no-referrer"
                    class="shelf-thumb"
                    @error="markPlaceImageBroken(place.placeId)"
                  />
                  <div class="shelf-card-actions">
                    <button
                      type="button"
                      class="shelf-icon-btn"
                      title="AI 코스에 담기"
                      aria-label="AI 코스에 담기"
                      @click.stop="sendPlaceToChat(place)"
                    >
                      <Plus :size="14" :stroke-width="2.4" />
                    </button>
                    <a
                      class="shelf-icon-btn"
                      title="카카오 길찾기"
                      aria-label="카카오 길찾기"
                      target="_blank"
                      rel="noopener"
                      :href="
                        'https://map.kakao.com/link/to/' +
                        encodeURIComponent(place.name) +
                        ',' +
                        place.latitude +
                        ',' +
                        place.longitude
                      "
                      @click.stop
                    >
                      <ArrowUpRight :size="14" :stroke-width="2.2" />
                    </a>
                  </div>
                </div>
                <div class="shelf-body">
                  <h3>{{ place.name }}</h3>
                  <p class="shelf-meta">
                    <span>
                      {{ categoryLabels[place.foodType || place.category] || "충전 스팟" }}
                    </span>
                    <i>·</i>
                    <span>약 {{ place.expectedStayMin }}분</span>
                  </p>
                  <span class="shelf-area">
                    <MapPin :size="11" :stroke-width="2" aria-hidden="true" />
                    {{ areaName(place.areaCode) }}
                  </span>
                </div>
              </article>
            </div>
          </section>

          <MovieGuide v-if="activeTab === 'ALL' || activeTab === 'EVENTS'" />
          <!-- 영화·공연 쉘프 (ALL 또는 EVENTS 탭) -->
          <section
            v-if="(activeTab === 'ALL' || activeTab === 'EVENTS') && groupedEvents.length"
            class="mt-section"
          >
            <div class="mt-section-head">
              <h2>오늘 퇴근 후 영화·공연</h2>
              <RouterLink class="text-btn mt-more-link" to="/explore">
                전체 회차
                <ArrowRight :size="14" :stroke-width="2" />
              </RouterLink>
            </div>
            <div class="mt-shelf">
              <article v-for="ev in groupedEvents" :key="ev.key" class="shelf-card is-event">
                <div
                  class="event-poster mt-event-poster"
                  :class="ev.kind === 'MOVIE' ? 'is-movie' : 'is-perf'"
                >
                  <img
                    v-if="ev.posterUrl && !brokenPosters[ev.key]"
                    :src="ev.posterUrl"
                    :alt="ev.title"
                    class="event-poster-img"
                    loading="lazy"
                    referrerpolicy="no-referrer"
                    @error="markPosterBroken(ev.key)"
                  />
                  <span class="event-poster-kind">
                    <TossEmoji :symbol="ev.kind === 'MOVIE' ? '🎬' : '🎭'" :size="12" />
                    <span>{{ ev.kind === "MOVIE" ? "영화" : "공연" }}</span>
                  </span>
                  <div
                    v-if="!ev.posterUrl || brokenPosters[ev.key]"
                    class="event-poster-art"
                    aria-hidden="true"
                  >
                    <TossEmoji :symbol="ev.kind === 'MOVIE' ? '🎬' : '🎭'" :size="32" />
                  </div>
                  <img v-if="ev.posterUrl" :key="ev.posterUrl" :src="ev.posterUrl"
                    class="event-cover" alt="" loading="lazy" referrerpolicy="no-referrer"
                    @error="$event.target.hidden = true" />
                </div>
                <div class="shelf-body">
                  <h3>{{ ev.title }}</h3>
                  <p class="shelf-meta">{{ ev.venueName }}</p>
                  <div class="event-times mt-event-times">
                    <template v-for="sess in ev.times" :key="sess.sessionId">
                      <a
                        v-if="sess.bookingUrl"
                        class="time-chip"
                        :href="sess.bookingUrl"
                        target="_blank"
                        rel="noopener"
                      >
                        {{ clock(sess.startsAt) }}
                      </a>
                      <RouterLink v-else class="time-chip" to="/explore">
                        {{ clock(sess.startsAt) }}
                      </RouterLink>
                    </template>
                  </div>
                </div>
              </article>
            </div>
          </section>

          <div
            v-if="activeTab !== 'EVENTS' && !shelves.length && !groupedEvents.length"
            class="mt-empty-state"
          >
            <p>조건에 맞는 장소가 없어요. 검색어나 카테고리를 변경해 보세요.</p>
          </div>
        </template>
      </div>
    </section>

    <!-- 모바일 지도/목록 전환 플로팅 버튼 -->
    <button
      type="button"
      class="mobile-map-toggle"
      @click="mobileView = mobileView === 'list' ? 'map' : 'list'"
    >
      <MapIcon v-if="mobileView === 'list'" :size="16" :stroke-width="2" />
      <ListIcon v-else :size="16" :stroke-width="2" />
      <span>{{ mobileView === "list" ? "지도로 보기" : "목록으로 보기" }}</span>
    </button>
  </div>
</template>

<style scoped>
.mt-short-break {
  display: grid;
  gap: 12px;
  padding: 14px 18px;
}

.mt-short-break .mt-recommend-btn {
  width: 100%;
  justify-content: center;
}

.mt-break-times,
.mt-break-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.mt-break-times {
  color: var(--muted);
  font-size: 0.8rem;
}

.mt-break-times strong {
  color: var(--text-primary);
  font-size: 0.95rem;
}

.mt-no-break {
  display: grid;
  gap: 10px;
}

.mt-full-course > :not(summary) {
  margin-top: 8px;
}

.mt-other-breaks {
  margin-top: 10px;
}
</style>
