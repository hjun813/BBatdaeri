package com.bbatdaeri.backend.plan.service;

import com.bbatdaeri.backend.error.ApiException;
import com.bbatdaeri.backend.plan.dto.PlanDtos.*;
import com.bbatdaeri.backend.tour.TourRegionResolver;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static com.bbatdaeri.backend.plan.service.RecommendationService.LOCAL_ZONE;

@Component
class ChatConditions {
    private static final Pattern ISO_DATE = Pattern.compile("(?<![\\d-])(\\d{4}-\\d{2}-\\d{2})(?![\\d-])");
    private static final Pattern AREA_CODE = Pattern.compile("(?i)\\b[A-Z]{2,12}_[A-Z0-9_]{2,19}\\b");
    private static final Pattern TIME = Pattern.compile("(오전|오후)?\\s*(\\d{1,2}):([0-5]\\d)|"
            + "(오전|오후)\\s*(\\d{1,2})\\s*시(?:\\s*([0-5]?\\d)\\s*분)?|(?<![\\d간])(\\d{1,2})\\s*시(?!간)");
    private static final Pattern WINDOW = Pattern.compile("(\\d{1,3})\\s*(시간|분)(?:\\s*(?:이내|만|정도|안에|코스|짜리|동안|일정))?");
    private static final Pattern BUDGET = Pattern.compile("(\\d{1,8})\\s*(만)?\\s*원");
    private final TourRegionResolver regions;

    ChatConditions(TourRegionResolver regions) {
        this.regions = regions;
    }

    Conditions apply(Conditions old, MessageInput input, Context context) {
        String text = input.text().strip();
        String lower = text.toLowerCase(Locale.ROOT);
        List<String> categories = new ArrayList<>();
        if (mentions(lower, "식당", "음식점", "식사", "맛집", "밥집", "혼밥", "국밥", "restaurant")) {
            categories.add(Category.RESTAURANT.name());
        }
        if (mentions(lower, "카페", "커피", "디저트", "베이커리", "빵집", "제과", "cafe", "café", "dessert", "bakery")) {
            categories.add(Category.CAFE.name());
        }
        boolean mealAndCafe = categories.containsAll(List.of(Category.RESTAURANT.name(), Category.CAFE.name()));
        if (categories.isEmpty() && mentions(lower, "브런치", "저녁", "점심", "미식", "food")) {
            categories.add(Category.FOOD.name());
        }
        if (mentions(lower, "쇼핑", "백화점", "아울렛", "편집샵", "소품", "면세점", "몰링", "쇼핑몰", "시장", "shopping", "mall")) {
            categories.add("SHOPPING");
        }
        if (mentions(lower, "전시", "문화", "서점", "책방", "박물관", "미술관", "실내", "데이트", "culture", "gallery")) {
            categories.add("CULTURE");
        }
        if (mentions(lower, "산책", "공원", "야외", "바람", "야경", "outdoor", "park")) {
            categories.add("OUTDOOR");
        }
        if (mentions(lower, "영화", "상영", "movie")) {
            categories.add("MOVIE");
        }
        if (mentions(lower, "공연", "콘서트", "뮤지컬", "연극", "performance")) {
            categories.add("PERFORMANCE");
        }
        if (mentions(lower, "관광지", "명소", "문화재", "국가유산")) {
            categories.add("ATTRACTION");
        }
        boolean additive = mentions(lower, "도 ", "도넣", "추가", "같이", "넣어", "포함", "더해", "함께");
        if (mentions(lower, "상관없", "아무거나")) {
            categories.clear();
        } else if (categories.isEmpty() && old.categories() != null) {
            categories.addAll(old.categories());
        } else if (additive && old.categories() != null && !old.categories().isEmpty()) {
            var merged = new java.util.LinkedHashSet<String>(old.categories());
            merged.addAll(categories);
            categories = new ArrayList<>(merged);
        }

        Fatigue fatigue = old.fatigueLevel();
        if (context == Context.AFTER_WORK) {
            if (mentions(lower, "다리 아파", "야근", "방전", "피곤", "힘들", "지쳐", "이동 최소", "5분 컷")) {
                fatigue = Fatigue.HIGH;
            } else if (mentions(lower, "가뿐", "체력 좋", "여유")) {
                fatigue = Fatigue.LOW;
            }
        }

        Integer position = context == Context.AFTER_WORK ? targetStep(lower) : null;
        Integer requestedStops = requestedStops(lower);
        Integer stops = requestedStops != null ? requestedStops : old.maxStops();
        if (requestedStops == null && mealAndCafe && (stops == null || stops < 2)) {
            stops = 2;
        }
        Integer window = old.availableMinutes();
        var duration = WINDOW.matcher(lower);
        if (old.extraBudgetMinutes() == null && duration.find()) {
            window = Integer.parseInt(duration.group(1)) * ("시간".equals(duration.group(2)) ? 60 : 1);
        }
        Integer budget = old.budgetLimitKrw();
        var cost = BUDGET.matcher(lower);
        if (cost.find()) {
            long amount = Long.parseLong(cost.group(1)) * (cost.group(2) == null ? 1 : 10000);
            if (amount > 100_000_000L) {
                throw ApiException.invalid("예산 범위를 확인해 주세요.");
            }
            budget = (int) amount;
        }
        Transport transport = old.transport();
        if (mentions(lower, "도보", "걸어서", "걸어", "walk")) {
            transport = Transport.WALK;
        } else if (mentions(lower, "지하철", "버스", "대중교통", "transit")) {
            transport = Transport.TRANSIT;
        } else if (mentions(lower, "자동차", "자가용", "차로", "car")) {
            transport = Transport.CAR;
        }
        if (window != null && (window < 1 || window > 1440)) {
            throw ApiException.invalid("가용 시간은 1~1440분이어야 합니다.");
        }
        return new Conditions(fatigue, area(lower, old.areaCode()), visitTime(lower, old.visitAt()),
                transport, window, budget, List.copyOf(categories), position, stops, old.avoidCategory(), old.extraBudgetMinutes());
    }

    Category namedReplacement(String text) {
        if (!describesReplacement(text)) {
            return null;
        }
        String compact = text.replaceAll("\\s+", "");
        if (mentions(compact, "식당만", "음식점만", "밥집만", "식사장소만", "식당한곳만", "음식점한곳만")) {
            return Category.RESTAURANT;
        }
        if (mentions(compact, "카페만", "커피숍만")) {
            return Category.CAFE;
        }
        return null;
    }

    Integer requestedStops(String text) {
        if (mentions(text, "한 곳", "한곳", "한 군데", "1곳", "1개 장소", "하나만", "카페 하나")) {
            return 1;
        }
        if (mentions(text, "두 곳", "두곳", "2곳", "2개 장소")) {
            return 2;
        }
        if (mentions(text, "세 곳", "세곳", "3곳", "3개 장소")) {
            return 3;
        }
        if (mentions(text, "네 곳", "네곳", "4곳", "4개 장소")) {
            return 4;
        }
        return null;
    }

    boolean describesChange(String text) {
        return describesReplacement(text) || mentions(text, "추천해");
    }

    boolean describesReplacement(String text) {
        return mentions(text, "바꿔", "다른", "대신", "변경", "교체", "보다", "말고", "빼고", "제외", "싫어", "replace", "change");
    }

    Integer mentionedStep(String text, Plan base) {
        if (text == null || base == null || base.steps() == null || base.steps().isEmpty()) {
            return null;
        }
        String compact = text.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        for (Step step : base.steps()) {
            if (step.name() == null || step.name().isBlank()) continue;
            String stepCompact = step.name().replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
            if (compact.contains(stepCompact)) {
                return step.stepNo();
            }
            // Match meaningful tokens of the place name (e.g. "성당", "대게마을", "역삼동")
            for (String token : step.name().split("\\s+")) {
                String t = token.toLowerCase(Locale.ROOT);
                if (t.length() >= 2 && compact.contains(t)) {
                    return step.stepNo();
                }
            }
            // Also check trailing 2+ char suffix (e.g. "역삼동성당" -> "성당")
            if (stepCompact.length() >= 4 && compact.contains(stepCompact.substring(stepCompact.length() - 2))) {
                return step.stepNo();
            }
        }
        return null;
    }

    String resolveAreaOrDefault(String text, String fallback) {
        String found = text == null ? null : regions.resolve(text, null);
        return found != null ? found : fallback;
    }

    private String area(String text, String previous) {
        var code = AREA_CODE.matcher(text);
        if (code.find()) {
            return code.group().toUpperCase(Locale.ROOT);
        }
        return regions.resolve(text, previous);
    }

    private OffsetDateTime visitTime(String text, OffsetDateTime previous) {
        LocalDateTime localPrevious = previous == null ? null : previous.atZoneSameInstant(LOCAL_ZONE).toLocalDateTime();
        LocalDate today = LocalDate.now(LOCAL_ZONE);
        var explicitDate = ISO_DATE.matcher(text);
        LocalDate date = localPrevious == null ? null : localPrevious.toLocalDate();
        try {
            if (explicitDate.find()) {
                date = LocalDate.parse(explicitDate.group(1));
            } else if (mentions(text, "토요일", "토욜", "주말", "이번주", "이번 주", "saturday", "weekend")) {
                date = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
            } else if (mentions(text, "일요일", "일욜", "sunday")) {
                date = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
            } else if (mentions(text, "내일", "tomorrow")) {
                date = today.plusDays(1);
            } else if (mentions(text, "오늘", "퇴근", "야근", "저녁", "지금", "today")) {
                date = today;
            }
            if (date == null) {
                return null;
            }
            int defaultHour = mentions(text, "퇴근", "야근", "저녁") ? 18
                    : mentions(text, "브런치", "아침", "오전") ? 11
                    : mentions(text, "점심") ? 12 : 14;
            int defaultMinute = mentions(text, "퇴근", "야근", "저녁", "점심") ? 30 : 0;
            int hour = localPrevious == null ? defaultHour : localPrevious.getHour();
            int minute = localPrevious == null ? defaultMinute : localPrevious.getMinute();
            var clock = TIME.matcher(text);
            if (clock.find()) {
                String meridiem = clock.group(1) == null ? clock.group(4) : clock.group(1);
                String hours = clock.group(2) != null ? clock.group(2) : clock.group(5) != null ? clock.group(5) : clock.group(7);
                String minutes = clock.group(3) == null ? clock.group(6) : clock.group(3);
                hour = Integer.parseInt(hours);
                minute = minutes == null ? 0 : Integer.parseInt(minutes);
                if (meridiem != null) {
                    if (hour < 1 || hour > 12) {
                        throw ApiException.invalid("오전·오후 시각은 1~12시로 입력해 주세요.");
                    }
                    hour = hour % 12 + ("오후".equals(meridiem) ? 12 : 0);
                }
            }
            return date.atTime(hour, minute).atZone(LOCAL_ZONE).toOffsetDateTime();
        } catch (java.time.DateTimeException error) {
            throw ApiException.invalid("방문 날짜 또는 시각을 확인해 주세요.");
        }
    }

    private Integer targetStep(String text) {
        if (mentions(text, "첫 번째", "첫번째", "1번째", "첫 장소", "first stop")) {
            return 1;
        }
        if (mentions(text, "두 번째", "두번째", "2번째", "두 번째 장소", "second stop")) {
            return 2;
        }
        return null;
    }

    private boolean mentions(String text, String... words) {
        return java.util.Arrays.stream(words).anyMatch(text::contains);
    }
}
