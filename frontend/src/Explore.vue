<script setup>
import { ref, computed, onMounted, watch } from "vue";
import { useRouter } from "vue-router";
import { useApp, useAction, seoulDate, clock } from "./store";
import EventListCard from "./EventListCard.vue";
import MovieGuide from "./MovieGuide.vue";
import TossEmoji from "./TossEmoji.vue";
import {
  Search,
  X,
  Heart,
  Plus,
  MapPin,
  ArrowUpRight,
  ArrowRight,
  Calendar,
  Compass,
} from "lucide-vue-next";

const s = useApp();
const router = useRouter();
const { busy: eventBusy, error: eventError, run: runEvents } = useAction();

// Place discovery state
const places = ref([]);
const placesLoading = ref(false);
const searchQuery = ref("");
const activeTab = ref("ALL");
const corridorOnly = ref(false);
const brokenPlaces = ref({});
const userRegion = ref(null);

// Favorites persisted in localStorage
const SAVED_KEY = "bbattery_saved_places_v1";
const savedIds = ref(readSaved());

function readSaved() {
  try {
    const raw = localStorage.getItem(SAVED_KEY);
    const arr = raw ? JSON.parse(raw) : [];
    return new Set(Array.isArray(arr) ? arr : []);
  } catch {
    return new Set();
  }
}

function toggleSave(placeId) {
  const next = new Set(savedIds.value);
  if (next.has(placeId)) {
    next.delete(placeId);
  } else {
    next.add(placeId);
    s.notify("관심 장소에 저장했어요!");
  }
  savedIds.value = next;
  try {
    localStorage.setItem(SAVED_KEY, JSON.stringify(Array.from(next)));
  } catch {
    // Ignore storage errors
  }
}

// Movie & Performance state
const day = ref(seoulDate());
const selectedDate = ref(day.value);
const eventKind = ref("MOVIE");
const eventItems = ref([]);
const previewEvents = ref([]);
const brokenPosters = ref({});

const exploreTabs = [
  { key: "ALL", label: "추천" },
  { key: "FOOD", label: "식사·카페" },
  { key: "CULTURE", label: "문화·전시" },
  { key: "SHOPPING", label: "쇼핑·몰링" },
  { key: "OUTDOOR", label: "야외·산책" },
  { key: "EVENTS", label: "영화·공연" },
];

const eventKinds = [
  { value: "MOVIE", label: "영화", emoji: "🎬" },
  { value: "PERFORMANCE", label: "공연", emoji: "🎭" },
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
  RESTAURANT: "식사",
  FOOD: "식사·카페",
  CAFE: "카페",
  CULTURE: "문화·전시",
  OUTDOOR: "야외·산책",
  ATTRACTION: "볼거리",
  SHOPPING: "쇼핑",
  PERFORMANCE: "공연",
  MOVIE: "영화",
};

const areaByKeyword = {
  강남: "KR_11680",
  역삼: "KR_11680",
  삼성: "KR_11680",
  선릉: "KR_11680",
  성수: "SEOUL_SEONGDONG",
  성동: "SEOUL_SEONGDONG",
  왕십리: "SEOUL_SEONGDONG",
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

const PROVINCE_SHORT = {
  서울특별시: "서울",
  부산광역시: "부산",
  대구광역시: "대구",
  인천광역시: "인천",
  광주광역시: "광주",
  대전광역시: "대전",
  울산광역시: "울산",
  세종특별자치시: "세종",
  경기도: "경기",
  강원특별자치도: "강원",
  충청북도: "충북",
  충청남도: "충남",
  전북특별자치도: "전북",
  전라남도: "전남",
  전남광주통합특별시: "전남",
  경상북도: "경북",
  경상남도: "경남",
  제주특별자치도: "제주",
};

function shortProvince(name) {
  if (!name) return "";
  return (
    PROVINCE_SHORT[name] ||
    name.replace(/(통합특별시|특별자치시|특별자치도|특별시|광역시|도)$/, "")
  );
}

function areaName(code) {
  if (!code) return "내 주변";
  return areaLabels[code] || code.replace(/^SEOUL_/, "서울 ");
}

function placeLocationText(place) {
  if (!place) return "";
  const prov = shortProvince(place.provinceName);
  const label = areaLabels[place.areaCode] || place.districtName;
  if (label && prov) return `${label}, ${prov}`;
  if (label) return label;
  if (prov) return prov;
  return areaName(place.areaCode);
}

const userRegionLabel = computed(() => {
  const r = userRegion.value;
  if (!r) return "";
  const prov = shortProvince(r.provinceName);
  const dist = areaLabels[r.areaCode] || r.districtName;
  if (prov && dist) return `${prov} ${dist}`;
  return dist || prov || "";
});

const userProvinceLabel = computed(() => {
  const prov = shortProvince(userRegion.value?.provinceName);
  return prov || "서울";
});

function markPlaceImageBroken(id) {
  brokenPlaces.value = { ...brokenPlaces.value, [id]: true };
}

function markPosterBroken(key) {
  brokenPosters.value = { ...brokenPosters.value, [key]: true };
}

function placeImage(place) {
  if (place.imageUrl && !brokenPlaces.value[place.placeId]) {
    return place.imageUrl;
  }
  const cat = place.foodType || place.category;
  if (cat === "CAFE") return "/images/cafe.webp";
  if (cat === "FOOD" || cat === "RESTAURANT") return "/images/food.webp";
  if (cat === "OUTDOOR") return "/images/outdoor.webp";
  if (place.name?.includes("서점") || place.name?.includes("북")) {
    return "/images/bookshop.webp";
  }
  return "/images/culture.webp";
}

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
  const work = s.commute?.workStation;
  const home = s.commute?.homeStation;

  return places.value.filter((p) => {
    const matchTab =
      activeTab.value === "ALL" ||
      activeTab.value === "EVENTS" ||
      p.category === activeTab.value ||
      p.foodType === activeTab.value;
    if (!matchTab) return false;
    if (corridorOnly.value && !raw && work && home) {
      const d = pointToSegmentKm(
        Number(p.latitude),
        Number(p.longitude),
        work.latitude,
        work.longitude,
        home.latitude,
        home.longitude,
      );
      return d <= 3.2;
    }
    return true;
  });
});

const sectionTitle = computed(() => {
  if (searchQuery.value.trim()) {
    return `'${searchQuery.value.trim()}' 검색 결과`;
  }
  const found = exploreTabs.find((t) => t.key === activeTab.value);
  if (activeTab.value === "ALL") {
    return userRegionLabel.value
      ? `${userRegionLabel.value} 주변 추천 충전 스팟`
      : "추천 충전 스팟";
  }
  return found?.label || "추천 장소";
});

const groupedPreviewEvents = computed(() => {
  const map = new Map();
  for (const item of previewEvents.value) {
    const key = `${item.title}__${item.venueName}`;
    if (!map.has(key)) {
      map.set(key, {
        key,
        title: item.title,
        venueName: item.venueName,
        posterUrl: item.posterUrl || null,
        kind: item.session?.kind || "MOVIE",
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
    .slice(0, 5);
});

function commuteAnchor() {
  const work = s.commute?.workStation;
  if (work && Number.isFinite(work.latitude) && Number.isFinite(work.longitude)) {
    return work;
  }
  const home = s.commute?.homeStation;
  if (home && Number.isFinite(home.latitude) && Number.isFinite(home.longitude)) {
    return home;
  }
  return null;
}

async function resolveUserRegion() {
  const anchor = commuteAnchor();
  if (!anchor) {
    userRegion.value = null;
    return null;
  }
  try {
    const params = new URLSearchParams({
      lat: String(anchor.latitude),
      lng: String(anchor.longitude),
    });
    const region = await s.api("/places/region?" + params.toString());
    userRegion.value = region || null;
    return userRegion.value;
  } catch {
    userRegion.value = null;
    return null;
  }
}

let searchTimer;
async function loadPlaces(keyword = "") {
  placesLoading.value = true;
  try {
    const raw = keyword.trim();
    const clean = raw.length > 2 && raw.endsWith("역") ? raw.slice(0, -1) : raw;
    const anchor = commuteAnchor();
    if (clean) {
      const params = new URLSearchParams({ limit: "60" });
      const matchedArea = Object.entries(areaByKeyword).find(([k]) => clean.includes(k));
      if (matchedArea) {
        params.set("areaCode", matchedArea[1]);
      } else {
        params.set("query", clean);
      }
      if (anchor) {
        params.set("lat", String(anchor.latitude));
        params.set("lng", String(anchor.longitude));
      }
      const data = await s.api("/places?" + params.toString());
      places.value = Array.isArray(data) ? data : [];
    } else {
      const regionPrefix = userRegion.value?.areaPrefix || "KR_11";
      const regionArea =
        userRegion.value?.areaCode ||
        Object.entries(areaByKeyword).find(([k]) =>
          (s.commute?.workStation?.name || "").includes(k),
        )?.[1] ||
        null;
      const coordQuery = anchor
        ? `&lat=${encodeURIComponent(anchor.latitude)}&lng=${encodeURIComponent(anchor.longitude)}`
        : "";
      const queries = [];
      if (regionArea) {
        queries.push(`/places?category=FOOD&areaCode=${regionArea}${coordQuery}&limit=25`);
        queries.push(`/places?category=CULTURE&areaCode=${regionArea}${coordQuery}&limit=15`);
        queries.push(`/places?category=SHOPPING&areaCode=${regionArea}${coordQuery}&limit=15`);
        queries.push(`/places?category=OUTDOOR&areaCode=${regionArea}${coordQuery}&limit=15`);
      }
      queries.push(
        `/places?category=FOOD&areaPrefix=${regionPrefix}${coordQuery}&limit=40`,
        `/places?category=CULTURE&areaPrefix=${regionPrefix}${coordQuery}&limit=30`,
        `/places?category=SHOPPING&areaPrefix=${regionPrefix}${coordQuery}&limit=25`,
        `/places?category=OUTDOOR&areaPrefix=${regionPrefix}${coordQuery}&limit=20`,
      );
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
  if (activeTab.value === "EVENTS" && val.trim()) {
    activeTab.value = "ALL";
  }
  clearTimeout(searchTimer);
  searchTimer = setTimeout(() => loadPlaces(val), 260);
});

async function loadPreviewEvents() {
  if (!s.user) return;
  try {
    const data = await s.api(
      "/event-sessions?" + new URLSearchParams({ date: seoulDate() }),
    );
    previewEvents.value = Array.isArray(data) ? data : [];
  } catch {
    previewEvents.value = [];
  }
}

async function loadEventSessions() {
  selectedDate.value = day.value;
  eventItems.value = [];
  // 영화는 MovieGuide에서만 표시해 KOFA 회차 중복을 방지한다.
  // if (!s.user) return; // 영화·공연 모두 DB 회차를 조회할 때 사용
  if (!s.user || eventKind.value !== "PERFORMANCE") return;
  eventItems.value = await s.api(
    "/event-sessions?" +
      new URLSearchParams({ date: day.value, kind: eventKind.value }),
  );
}

function selectEventKind(next) {
  eventKind.value = next;
  runEvents(loadEventSessions);
}

function selectMovieDate(date) {
  day.value = date;
  runEvents(loadEventSessions);
}

watch(activeTab, (tab) => {
  if (tab === "EVENTS" && s.user && !eventItems.value.length) {
    runEvents(loadEventSessions);
  }
});

function sendPlaceToChat(place) {
  const loc = placeLocationText(place) || areaName(place.areaCode);
  router.push({
    path: "/chat",
    query: {
      text: `${place.name} 포함해서 ${loc} 근처 퇴근 충전 코스 짜줘`,
      placeId: place.placeId,
    },
  });
}

async function initExplore() {
  if (s.user && !s.commute) {
    await s.loadCommute().catch(() => null);
  }
  await resolveUserRegion();
  await loadPlaces(searchQuery.value);
}

onMounted(() => {
  initExplore();
  if (s.user) {
    loadPreviewEvents();
  }
});

watch(
  () => s.user?.userId,
  (uid) => {
    if (uid) {
      initExplore();
      loadPreviewEvents();
      if (activeTab.value === "EVENTS") runEvents(loadEventSessions);
    } else {
      userRegion.value = null;
      loadPlaces(searchQuery.value);
    }
  },
);

watch(
  () => [
    s.commute?.workStation?.latitude,
    s.commute?.workStation?.longitude,
    s.commute?.homeStation?.latitude,
    s.commute?.homeStation?.longitude,
  ],
  async () => {
    await resolveUserRegion();
    if (!searchQuery.value.trim()) {
      await loadPlaces("");
    }
  },
);
</script>

<template>
  <div class="insp-page">
    <!-- 상단 헤더 & 풀-폭 검색바 (Mindtrip Inspiration 스타일) -->
    <header class="insp-header">
      <div class="insp-title-row">
        <h1>탐색</h1>
        <p class="insp-subtitle">
          퇴근 후 들르기 좋은 카페, 맛집, 전시, 영화·공연을 둘러보세요
        </p>
      </div>

      <div class="insp-search-bar">
        <input
          v-model="searchQuery"
          type="text"
          placeholder="장소, 동네 이름으로 검색 (예: 강남역, 성수, 카페, 전시)"
          aria-label="장소 및 동네 검색"
        />
        <button
          v-if="searchQuery"
          type="button"
          class="insp-search-clear"
          aria-label="검색어 지우기"
          @click="searchQuery = ''"
        >
          <X :size="16" :stroke-width="2" />
        </button>
        <Search :size="18" :stroke-width="2" class="insp-search-icon" aria-hidden="true" />
      </div>

      <!-- 카테고리 필터 칩 + 동선 필터 -->
      <div class="insp-filter-row">
        <nav class="insp-cat-pills" aria-label="탐색 카테고리">
          <button
            v-for="tab in exploreTabs"
            :key="tab.key"
            type="button"
            class="insp-cat-pill"
            :class="{ active: activeTab === tab.key }"
            @click="activeTab = tab.key"
          >
            {{ tab.label }}
          </button>
        </nav>

        <button
          v-if="s.commute && activeTab !== 'EVENTS' && !searchQuery.trim()"
          type="button"
          class="insp-corridor-btn"
          :class="{ active: corridorOnly }"
          @click="corridorOnly = !corridorOnly"
        >
          <Compass :size="14" :stroke-width="2" />
          <span>{{ corridorOnly ? "내 동선 주변만" : `${userProvinceLabel} 전체` }}</span>
        </button>
      </div>
    </header>

    <!-- 영화·공연 전용 탭 -->
    <section v-if="activeTab === 'EVENTS'" class="insp-events-view">
      <div class="insp-events-toolbar">
        <div class="insp-event-kind-tabs" role="tablist" aria-label="회차 종류">
          <button
            v-for="item in eventKinds"
            :key="item.value"
            type="button"
            class="insp-cat-pill"
            :class="{ active: eventKind === item.value }"
            :disabled="eventBusy"
            @click="selectEventKind(item.value)"
          >
            <TossEmoji :symbol="item.emoji" :size="15" />
            <span>{{ item.label }}</span>
          </button>
        </div>

        <form class="insp-date-form" @submit.prevent="runEvents(loadEventSessions)">
          <label class="insp-date-label">
            <Calendar :size="15" :stroke-width="2" aria-hidden="true" />
            <input type="date" v-model="day" :min="seoulDate()" required />
          </label>
          <button type="submit" class="insp-date-submit" :disabled="eventBusy">
            회차 조회
          </button>
        </form>
      </div>

      <div v-if="!s.user" class="insp-login-banner card">
        <p>영화·공연 실시간 회차 조회는 로그인 후 이용할 수 있어요.</p>
        <RouterLink class="primary" :to="{ path: '/login', query: { next: '/explore' } }">
          로그인하기
        </RouterLink>
      </div>

      <template v-else>
        <p v-if="eventError" class="error" role="alert">{{ eventError }}</p>
        <div v-else-if="eventBusy" class="insp-grid">
          <div v-for="n in 5" :key="n" class="insp-card-skeleton" aria-hidden="true">
            <div class="insp-skel-img"></div>
            <div class="skeleton-bar w-70"></div>
            <div class="skeleton-bar w-50"></div>
          </div>
        </div>
        <p v-else-if="!eventItems.length && eventKind !== 'MOVIE'" class="insp-empty card">
          해당 날짜에 확인된 회차가 없습니다.
        </p>

        <div v-if="eventKind === 'PERFORMANCE' && eventItems.length" class="insp-event-list">
          <EventListCard
            v-for="item in eventItems"
            :key="item.session.sessionId"
            :title="`${clock(item.session.startsAt)} · ${item.title}`"
            :poster-url="item.posterUrl"
            :session="item.session"
          >
            {{ item.venueName }} · {{ clock(item.session.endsAt) }} 종료
          </EventListCard>
        </div>

        <MovieGuide
          v-if="eventKind === 'MOVIE'"
          :date="selectedDate"
          @select="selectMovieDate"
        />
      </template>
    </section>

    <!-- 장소 탐색 5컬럼 비주얼 카드 그리드 -->
    <template v-else>
      <section class="insp-section">
        <div class="insp-section-head">
          <h2>{{ sectionTitle }}</h2>
          <span v-if="!placesLoading" class="insp-count">{{ filteredPlaces.length }}곳</span>
        </div>

        <!-- 로딩 스켈레톤 -->
        <div v-if="placesLoading" class="insp-grid">
          <div v-for="n in 10" :key="n" class="insp-card-skeleton" aria-hidden="true">
            <div class="insp-skel-img"></div>
            <div class="skeleton-bar w-70"></div>
            <div class="skeleton-bar w-50"></div>
          </div>
        </div>

        <!-- 빈 상태 -->
        <div v-else-if="!filteredPlaces.length" class="insp-empty card">
          <p>조건에 맞는 장소가 없어요. 검색어나 카테고리를 변경해 보세요.</p>
          <button
            v-if="searchQuery || corridorOnly"
            type="button"
            class="outline"
            @click="searchQuery = ''; corridorOnly = false"
          >
            필터 초기화
          </button>
        </div>

        <!-- 5컬럼 Mindtrip Inspiration 카드 그리드 -->
        <div v-else class="insp-grid">
          <article
            v-for="place in filteredPlaces"
            :key="place.placeId"
            class="insp-card"
          >
            <div class="insp-thumb-wrap">
              <img
                :src="placeImage(place)"
                :alt="place.name"
                loading="lazy"
                referrerpolicy="no-referrer"
                class="insp-thumb"
                @error="markPlaceImageBroken(place.placeId)"
              />

              <!-- 좌측 상단 카테고리·체류시간 배지 -->
              <span class="insp-badge">
                {{ categoryLabels[place.foodType || place.category] || "충전 스팟" }}
                · {{ place.expectedStayMin }}분
              </span>

              <!-- 우측 상단 하트 / 코스 담기 오버레이 버튼 -->
              <div class="insp-overlay-actions">
                <button
                  type="button"
                  class="insp-circle-btn"
                  :class="{ saved: savedIds.has(place.placeId) }"
                  :aria-pressed="savedIds.has(place.placeId)"
                  aria-label="관심 장소 저장"
                  title="관심 장소 저장"
                  @click.stop="toggleSave(place.placeId)"
                >
                  <Heart
                    :size="15"
                    :stroke-width="2.1"
                    :fill="savedIds.has(place.placeId) ? 'currentColor' : 'none'"
                  />
                </button>
                <button
                  type="button"
                  class="insp-circle-btn"
                  aria-label="AI 코스에 담기"
                  title="AI 코스에 담기"
                  @click.stop="sendPlaceToChat(place)"
                >
                  <Plus :size="16" :stroke-width="2.3" />
                </button>
              </div>
            </div>

            <div class="insp-card-body">
              <h3 :title="place.name">{{ place.name }}</h3>
              <p class="insp-card-loc">
                <MapPin :size="12" :stroke-width="2" aria-hidden="true" />
                <span>{{ placeLocationText(place) }}</span>
              </p>
              <div class="insp-card-foot">
                <button
                  type="button"
                  class="insp-text-action"
                  @click="sendPlaceToChat(place)"
                >
                  코스에 담기
                </button>
                <a
                  class="insp-map-link"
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
                >
                  길찾기
                  <ArrowUpRight :size="12" :stroke-width="2.2" />
                </a>
              </div>
            </div>
          </article>
        </div>
      </section>

      <!-- 추천 탭 하단: 오늘 퇴근 후 영화·공연 미리보기 그리드 -->
      <section
        v-if="activeTab === 'ALL' && !searchQuery.trim() && groupedPreviewEvents.length"
        class="insp-section insp-events-preview"
      >
        <div class="insp-section-head">
          <h2>오늘 퇴근 후 영화·공연</h2>
          <button
            type="button"
            class="insp-more-btn"
            @click="activeTab = 'EVENTS'"
          >
            <span>전체 회차 보기</span>
            <ArrowRight :size="14" :stroke-width="2" />
          </button>
        </div>

        <div class="insp-grid">
          <article
            v-for="ev in groupedPreviewEvents"
            :key="ev.key"
            class="insp-card"
          >
            <div class="insp-thumb-wrap is-poster">
              <img
                v-if="ev.posterUrl && !brokenPosters[ev.key]"
                :src="ev.posterUrl"
                :alt="ev.title"
                class="insp-thumb"
                loading="lazy"
                referrerpolicy="no-referrer"
                @error="markPosterBroken(ev.key)"
              />
              <div v-else class="insp-poster-fallback" aria-hidden="true">
                <TossEmoji :symbol="ev.kind === 'MOVIE' ? '🎬' : '🎭'" :size="38" />
              </div>
              <span class="insp-badge">
                {{ ev.kind === "MOVIE" ? "영화" : "공연" }}
              </span>
            </div>
            <div class="insp-card-body">
              <h3 :title="ev.title">{{ ev.title }}</h3>
              <p class="insp-card-loc">
                <MapPin :size="12" :stroke-width="2" aria-hidden="true" />
                <span>{{ ev.venueName }}</span>
              </p>
              <div class="insp-time-chips">
                <template v-for="sess in ev.times" :key="sess.sessionId">
                  <a
                    v-if="sess.bookingUrl"
                    class="insp-time-chip"
                    :href="sess.bookingUrl"
                    target="_blank"
                    rel="noopener"
                  >
                    {{ clock(sess.startsAt) }}
                  </a>
                  <button
                    v-else
                    type="button"
                    class="insp-time-chip"
                    @click="activeTab = 'EVENTS'"
                  >
                    {{ clock(sess.startsAt) }}
                  </button>
                </template>
              </div>
            </div>
          </article>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.insp-page {
  display: flex;
  flex-direction: column;
  gap: 28px;
}

/* Header & Mindtrip-style Search Bar */
.insp-header {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.insp-title-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
}

.insp-title-row h1 {
  font-size: clamp(26px, 2.8vw, 32px);
  font-weight: 800;
  letter-spacing: -0.035em;
  color: var(--text-primary);
}

.insp-subtitle {
  font-size: 14px;
  color: var(--text-muted);
}

.insp-search-bar {
  position: relative;
  display: flex;
  align-items: center;
  width: 100%;
  height: 50px;
  background: #f1f3f1;
  border: 1px solid transparent;
  border-radius: 999px;
  padding: 0 18px 0 22px;
  transition: background-color 0.16s ease, border-color 0.16s ease, box-shadow 0.16s ease;
}

.insp-search-bar:focus-within {
  background: #ffffff;
  border-color: var(--border-strong);
  box-shadow: 0 4px 16px rgba(25, 31, 40, 0.06);
}

.insp-search-bar input {
  flex: 1;
  border: 0;
  background: transparent;
  font-size: 14.5px;
  color: var(--text-primary);
  outline: none;
}

.insp-search-bar input::placeholder {
  color: var(--text-muted);
}

.insp-search-clear {
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--text-muted);
  cursor: pointer;
  margin-right: 6px;
}

.insp-search-clear:hover {
  background: rgba(25, 31, 40, 0.06);
  color: var(--text-primary);
}

.insp-search-icon {
  color: var(--text-secondary);
  flex-shrink: 0;
}

/* Filter Pills */
.insp-filter-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.insp-cat-pills {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.insp-cat-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 16px;
  border-radius: 999px;
  border: 1px solid var(--border);
  background: #ffffff;
  color: var(--text-secondary);
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
}

.insp-cat-pill:hover {
  background: var(--surface-hover);
  color: var(--text-primary);
}

.insp-cat-pill.active {
  background: var(--text-primary);
  border-color: var(--text-primary);
  color: #ffffff;
}

.insp-corridor-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 14px;
  border-radius: 999px;
  border: 1px solid var(--border);
  background: #ffffff;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}

.insp-corridor-btn.active {
  background: var(--accent-soft);
  border-color: rgba(15, 107, 70, 0.3);
  color: var(--primary);
}

/* Section Head */
.insp-section {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.insp-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.insp-section-head h2 {
  font-size: 19px;
  font-weight: 800;
  letter-spacing: -0.025em;
  color: var(--text-primary);
}

.insp-count {
  font-size: 13px;
  font-weight: 600;
  color: var(--text-muted);
}

.insp-more-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: 0;
  background: transparent;
  color: var(--primary);
  font-size: 13.5px;
  font-weight: 700;
  cursor: pointer;
  padding: 4px 6px;
}

.insp-more-btn:hover {
  text-decoration: underline;
}

/* 5-Column Responsive Photo Card Grid (Image 2 Inspiration Style) */
.insp-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 24px 18px;
}

.insp-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
}

.insp-thumb-wrap {
  position: relative;
  width: 100%;
  aspect-ratio: 1 / 1.04;
  border-radius: 18px;
  overflow: hidden;
  background: #ecefed;
}

.insp-thumb-wrap.is-poster {
  aspect-ratio: 3 / 4;
}

.insp-thumb {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  transition: transform 0.35s cubic-bezier(0.22, 1, 0.36, 1);
}

.insp-card:hover .insp-thumb {
  transform: scale(1.04);
}

.insp-poster-fallback {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(145deg, #f0f4f1 0%, #e4ece7 100%);
}

.insp-badge {
  position: absolute;
  top: 10px;
  left: 10px;
  padding: 4px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(8px);
  color: var(--text-primary);
  font-size: 11.5px;
  font-weight: 700;
  line-height: 1.2;
  box-shadow: 0 2px 8px rgba(25, 31, 40, 0.08);
}

.insp-overlay-actions {
  position: absolute;
  top: 10px;
  right: 10px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.insp-circle-btn {
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: rgba(25, 31, 40, 0.48);
  backdrop-filter: blur(6px);
  color: #ffffff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.insp-circle-btn:hover {
  background: rgba(25, 31, 40, 0.72);
  transform: scale(1.06);
}

.insp-circle-btn.saved {
  background: #ffffff;
  color: #ef4444;
}

.insp-card-body {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 0 2px;
}

.insp-card-body h3 {
  font-size: 14.5px;
  font-weight: 700;
  line-height: 1.38;
  color: var(--text-primary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.insp-card-loc {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12.5px;
  color: var(--text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.insp-card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 2px;
}

.insp-text-action {
  border: 0;
  background: transparent;
  padding: 0;
  font-size: 12px;
  font-weight: 700;
  color: var(--primary);
  cursor: pointer;
}

.insp-text-action:hover {
  text-decoration: underline;
}

.insp-map-link {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  font-size: 12px;
  font-weight: 600;
  color: var(--text-muted);
}

.insp-map-link:hover {
  color: var(--text-primary);
}

/* Preview Event Time Chips */
.insp-time-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 4px;
}

.insp-time-chip {
  display: inline-flex;
  align-items: center;
  padding: 3px 8px;
  border-radius: 8px;
  border: 1px solid var(--border);
  background: var(--bg);
  color: var(--text-primary);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
}

.insp-time-chip:hover {
  border-color: var(--primary);
  color: var(--primary);
  background: var(--accent-soft);
}

/* Events Tab Toolbar */
.insp-events-view {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.insp-events-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.insp-event-kind-tabs {
  display: flex;
  gap: 8px;
}

.insp-date-form {
  display: flex;
  align-items: center;
  gap: 8px;
}

.insp-date-label {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 38px;
  padding: 0 12px;
  border-radius: 12px;
  border: 1px solid var(--border-strong);
  background: #ffffff;
  color: var(--text-secondary);
}

.insp-date-label input {
  border: 0;
  background: transparent;
  font-size: 13.5px;
  color: var(--text-primary);
  outline: none;
}

.insp-date-submit {
  height: 38px;
  padding: 0 16px;
  border-radius: 12px;
  border: 0;
  background: var(--primary);
  color: #ffffff;
  font-size: 13.5px;
  font-weight: 700;
  cursor: pointer;
}

.insp-event-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.insp-login-banner,
.insp-empty {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding: 20px 24px;
}

/* Skeletons */
.insp-card-skeleton {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.insp-skel-img {
  width: 100%;
  aspect-ratio: 1 / 1.04;
  border-radius: 18px;
  background: linear-gradient(90deg, #edf0ed 25%, #f5f7f5 50%, #edf0ed 75%);
  background-size: 200% 100%;
  animation: shimmer 1.4s infinite;
}

@keyframes shimmer {
  0% {
    background-position: 200% 0;
  }
  100% {
    background-position: -200% 0;
  }
}

/* Responsive Breakpoints */
@media (max-width: 1279px) {
  .insp-grid {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}

@media (max-width: 960px) {
  .insp-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .insp-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 18px 12px;
  }
}
</style>
