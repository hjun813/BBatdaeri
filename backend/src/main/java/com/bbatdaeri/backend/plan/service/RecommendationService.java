package com.bbatdaeri.backend.plan.service;

import com.bbatdaeri.backend.event.EventData;
import com.bbatdaeri.backend.event.EventData.Kind;
import com.bbatdaeri.backend.event.EventData.Session;
import com.bbatdaeri.backend.event.EventData.Status;
import com.bbatdaeri.backend.event.EventMapper;
import com.bbatdaeri.backend.place.mapper.PlaceMapper;
import com.bbatdaeri.backend.place.model.PlaceHours;
import com.bbatdaeri.backend.plan.dto.PlanDtos.*;
import com.bbatdaeri.backend.plan.mapper.PlanMapper;
import com.bbatdaeri.backend.plan.model.PlanRows.Candidate;
import com.bbatdaeri.backend.routing.TmapWalkingClient;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class RecommendationService {
    static final ZoneId LOCAL_ZONE = ZoneId.of("Asia/Seoul");
    private final PlanMapper plans;
    private final PlaceMapper places;
    private final TmapWalkingClient tmap;
    private final EventMapper events;

    public RecommendationService(PlanMapper plans, PlaceMapper places, TmapWalkingClient tmap, EventMapper events) {
        this.plans = plans;
        this.places = places;
        this.tmap = tmap;
        this.events = events;
    }

    List<Plan> recommend(Conditions conditions, Coordinate origin, Coordinate returnTo, Plan base) {
        return recommend(conditions, origin, returnTo, base, 8, false, Set.of());
    }

    List<Plan> recommendAfterWorkOptions(Conditions conditions, Coordinate origin, Coordinate returnTo, int count) {
        return recommendAfterWorkOptions(conditions, origin, returnTo, count, Set.of());
    }

    List<Plan> recommendAfterWorkOptions(Conditions conditions, Coordinate origin, Coordinate returnTo,
                                         int count, Set<String> recentPlaceIds) {
        return recommend(conditions, origin, returnTo, null, count, count > 1, recentPlaceIds);
    }

    private List<Plan> recommend(Conditions conditions, Coordinate origin, Coordinate returnTo, Plan base,
                                 int limit, boolean diversify, Set<String> recentPlaceIds) {
        int stops = conditions.maxStops() != null ? conditions.maxStops() : preferredStops(conditions.fatigueLevel());
        boolean afterWork = origin != null;
        boolean hasFixedShow = conditions.categories() != null
                && (conditions.categories().contains(Category.MOVIE.name())
                    || conditions.categories().contains(Category.PERFORMANCE.name()));
        List<Candidate> candidates = plans.candidates(conditions.areaCode(),
                origin == null ? null : origin.latitude(), origin == null ? null : origin.longitude(), conditions.categories(), conditions.avoidCategory());
        double radius = conditions.fatigueLevel() == Fatigue.HIGH ? 2.5 : 8;
        List<Visit> available = new ArrayList<>(candidates.stream().map(Visit::regular).toList());
        if (afterWork && stops == 2 && (conditions.categories() == null || conditions.categories().isEmpty())) {
            // Search both groups so nearby restaurants cannot fill the entire SQL candidate limit.
            List<Candidate> meals = plans.candidates(conditions.areaCode(), origin.latitude(), origin.longitude(),
                    List.of(Category.FOOD.name()), conditions.avoidCategory());
            List<Candidate> sights = plans.candidates(conditions.areaCode(), origin.latitude(), origin.longitude(),
                    List.of(Category.CULTURE.name(), Category.ATTRACTION.name(), Category.OUTDOOR.name()), conditions.avoidCategory());
            var known = candidates.stream().map(Candidate::placeId).collect(Collectors.toSet());
            Stream.concat(meals.stream(), sights.stream()).filter(place -> known.add(place.placeId()))
                    .map(Visit::regular).forEach(available::add);
        }
        if (conditions.categories() != null) {
            double latitudeRadius = radius / 111.0;
            double longitudeRadius = origin == null ? 0 : latitudeRadius / Math.max(0.01, Math.cos(Math.toRadians(origin.latitude())));
            var until = conditions.visitAt().plusMinutes(conditions.availableMinutes());
            for (Kind kind : Kind.values()) {
                if (conditions.categories().contains(kind.name())) {
                    events.available(EventData.utc(conditions.visitAt()), EventData.utc(until), conditions.areaCode(), kind,
                                    origin == null ? null : origin.latitude(), origin == null ? null : origin.longitude(),
                                    latitudeRadius, longitudeRadius, 24)
                            .stream().map(Visit::screening).forEach(available::add);
                }
            }
        }
        List<Visit> nearby = available.stream()
                .filter(visit -> origin == null || distance(origin, coordinate(visit.place())) <= radius).toList();
        Map<String, List<PlaceHours>> hours = new HashMap<>();
        List<Plan> options = new ArrayList<>();
        if (base != null && conditions.replaceStep() != null) {
            targetedRevisions(conditions, origin, returnTo, base, nearby, hours, options);
        } else {
            for (Visit first : nearby) {
                add(options, List.of(first), conditions, origin, returnTo, base, hours);
                if (stops == 2) {
                    for (Visit second : nearby) {
                        if (!first.key().equals(second.key())
                                && (!afterWork || hasFixedShow || isDinnerThenSight(first, second))) {
                            add(options, List.of(first, second), conditions, origin, returnTo, base, hours);
                        }
                    }
                }
            }
        }
        Comparator<Plan> byTravel = Comparator.comparingInt(this::travelBurden);
        Comparator<Plan> byStops = Comparator.comparingInt(plan -> -plan.steps().size());
        Comparator<Plan> priority = conditions.fatigueLevel() == Fatigue.HIGH ? byTravel.thenComparing(byStops)
                : byStops.thenComparing(byTravel);
        var demoIds = nearby.stream().map(Visit::place).filter(place -> "DEMO".equals(place.sourceType()))
                .map(Candidate::placeId).collect(Collectors.toSet());
        Comparator<Plan> byDemoCount = Comparator.comparingLong(plan -> plan.steps().stream()
                .filter(step -> demoIds.contains(step.placeId())).count());
        Comparator<Plan> rank = priority.thenComparingInt(Plan::totalMinutes);
        if (diversify) {
            return distinctOptions(options, byDemoCount, rank, limit, recentPlaceIds);
        }
        return options.stream().sorted(byDemoCount.thenComparing(rank)).limit(limit).toList();
    }

    private boolean isDinnerThenSight(Visit first, Visit second) {
        Candidate meal = first.place();
        if (!Category.FOOD.name().equals(meal.category()) || Category.CAFE.name().equals(meal.foodType())) {
            return false;
        }
        return second.session() != null || switch (second.place().category()) {
            case "CULTURE", "ATTRACTION", "OUTDOOR" -> true;
            default -> false;
        };
    }

    private List<Plan> distinctOptions(List<Plan> candidates, Comparator<Plan> byDemoCount,
                                       Comparator<Plan> rank, int limit, Set<String> recentPlaceIds) {
        Set<String> shownPlaces = new HashSet<>();
        List<Plan> selected = new ArrayList<>();
        Set<String> recent = recentPlaceIds == null ? Set.of() : recentPlaceIds;
        Map<String, Integer> jitter = new HashMap<>();
        for (Plan candidate : candidates) {
            jitter.put(candidate.planId(), ThreadLocalRandom.current().nextInt(12));
        }
        Comparator<Plan> byRecent = Comparator.comparingLong(plan -> plan.steps().stream()
                .filter(step -> recent.contains(step.placeId())).count());
        Comparator<Plan> byVariety = Comparator.comparingInt(plan ->
                travelBurden(plan) + jitter.getOrDefault(plan.planId(), 0));
        var order = byDemoCount
                .thenComparingLong(plan -> plan.steps().stream()
                        .filter(step -> shownPlaces.contains(step.placeId())).count())
                .thenComparing(byRecent)
                .thenComparing(byVariety)
                .thenComparing(rank);
        while (selected.size() < limit && !candidates.isEmpty()) {
            Plan next = candidates.stream().min(order).orElseThrow();
            selected.add(next);
            candidates.remove(next);
            next.steps().forEach(step -> shownPlaces.add(step.placeId()));
        }
        return List.copyOf(selected);
    }

    WalkingPreview previewWalking(Conditions conditions, Coordinate origin, Coordinate home) {
        tmap.requireKey();
        var candidates = recommend(conditions, origin, home, null).stream().limit(3).toList();
        Map<Segment, TmapWalkingClient.Leg> legs = new HashMap<>();
        for (Plan candidate : candidates) {
            WalkingPreview preview = applyWalkingRoutes(candidate, conditions, origin, home, legs);
            if (preview != null) {
                return preview;
            }
        }
        return new WalkingPreview(Outcome.NO_MATCH, "TMAP", List.of(), List.of(), null, null, null, null, null);
    }

    private WalkingPreview applyWalkingRoutes(Plan candidate, Conditions conditions, Coordinate origin, Coordinate home,
                                              Map<Segment, TmapWalkingClient.Leg> cache) {
        OffsetDateTime start = conditions.visitAt().atZoneSameInstant(LOCAL_ZONE).toOffsetDateTime();
        OffsetDateTime clock = start;
        Coordinate previous = origin;
        String previousName = "출발지";
        List<Step> steps = new ArrayList<>();
        List<WalkingLeg> legs = new ArrayList<>();
        for (Step step : candidate.steps()) {
            Coordinate next = new Coordinate(step.latitude(), step.longitude());
            var leg = cachedLeg(previous, next, cache);
            OffsetDateTime arrival = clock.plusSeconds(leg.seconds());
            OffsetDateTime leaving;
            String reason;
            if (step.eventSession() == null) {
                leaving = arrival.plusSeconds(ChronoUnit.SECONDS.between(step.arriveAt(), step.leaveAt()));
                Availability hours = availability(places.findHours(step.placeId()), arrival, leaving);
                if (hours == Availability.CLOSED) {
                    return null;
                }
                reason = "TMAP 도보 시간과 예상 체류시간을 반영했습니다.";
                if (hours == Availability.UNKNOWN) {
                    reason += " 방문 전 운영시간 확인이 필요합니다.";
                }
            } else {
                if (arrival.isAfter(step.eventSession().startsAt())) {
                    return null;
                }
                arrival = step.eventSession().startsAt();
                leaving = step.eventSession().endsAt();
                reason = "TMAP 도보 시간으로 회차 시작 전 도착을 확인했습니다.";
            }
            steps.add(new Step(step.stepNo(), step.placeId(), step.name(), step.category(), step.latitude(), step.longitude(),
                    arrival, leaving, Math.ceilDiv(leg.seconds(), 60), reason, step.eventSession()));
            legs.add(new WalkingLeg(previousName, step.name(), leg.seconds(), leg.meters()));
            previous = next;
            previousName = step.name();
            clock = leaving;
        }
        var lastLeg = cachedLeg(previous, home, cache);
        var homeAt = clock.plusSeconds(lastLeg.seconds());
        int total = Math.toIntExact(Math.ceilDiv(ChronoUnit.SECONDS.between(start, homeAt), 60));
        if (total > conditions.availableMinutes()) {
            return null;
        }
        legs.add(new WalkingLeg(previousName, "집", lastLeg.seconds(), lastLeg.meters()));
        int walkingSeconds = legs.stream().mapToInt(WalkingLeg::walkSeconds).sum();
        int directSeconds = cachedLeg(origin, home, cache).seconds();
        return new WalkingPreview(Outcome.PLAN_READY, "TMAP", List.copyOf(steps), List.copyOf(legs),
                walkingSeconds, directSeconds, walkingSeconds - directSeconds, total, homeAt);
    }

    private TmapWalkingClient.Leg cachedLeg(Coordinate from, Coordinate to, Map<Segment, TmapWalkingClient.Leg> cache) {
        return cache.computeIfAbsent(new Segment(from, to), segment -> tmap.walkingLeg(segment.from(), segment.to()));
    }

    private record Segment(Coordinate from, Coordinate to) {}

    private void targetedRevisions(Conditions conditions, Coordinate origin, Coordinate returnTo, Plan base,
                                   List<Visit> nearby, Map<String, List<PlaceHours>> hours, List<Plan> options) {
        int position = conditions.replaceStep() - 1;
        if (position < 0 || position >= base.steps().size()) {
            return;
        }
        List<Visit> fixed = base.steps().stream().map(this::existingVisit).toList();
        for (Visit alternative : nearby) {
            if (base.steps().stream().anyMatch(step -> key(step).equals(alternative.key()))) {
                continue;
            }
            List<Visit> revised = new ArrayList<>(fixed);
            revised.set(position, alternative);
            if (revised.stream().noneMatch(Objects::isNull)) {
                add(options, revised, conditions, origin, returnTo, base, hours);
            }
        }
    }

    private Visit existingVisit(Step step) {
        if (step.eventSession() != null) {
            var session = events.find(step.eventSession().sessionId());
            return session == null || session.status() != Status.ACTIVE
                    || !EventData.utc(step.leaveAt()).equals(session.endsAt()) ? null : Visit.screening(session);
        }
        var candidate = plans.candidate(step.placeId());
        return candidate == null ? null : Visit.regular(candidate);
    }

    private String key(Step step) {
        return step.eventSession() == null ? step.placeId() : step.eventSession().sessionId();
    }

    private void add(List<Plan> options, List<Visit> route, Conditions conditions, Coordinate origin,
                     Coordinate returnTo, Plan base, Map<String, List<PlaceHours>> hours) {
        if (conditions.replaceStep() == null && conditions.categories() != null
                && !conditions.categories().stream().allMatch(category -> route.stream().anyMatch(place -> matches(place, category)))) {
            return;
        }
        if (conditions.avoidCategory() != null
                && route.stream().anyMatch(place -> matches(place, conditions.avoidCategory().name()))) {
            return;
        }
        if (conditions.maxStops() != null && route.size() > conditions.maxStops()) {
            return;
        }
        if (base != null && base.steps().stream().map(this::key).toList()
                .equals(route.stream().map(Visit::key).toList())
                && conditions.replaceStep() != null) {
            return;
        }
        OffsetDateTime start = conditions.visitAt().atZoneSameInstant(LOCAL_ZONE).toOffsetDateTime();
        OffsetDateTime clock = start;
        Coordinate previous = origin;
        List<Step> steps = new ArrayList<>();
        for (Visit visit : route) {
            Candidate place = visit.place();
            Coordinate point = coordinate(place);
            int travel = estimate(previous, point, conditions.transport());
            clock = clock.plusMinutes(travel);
            OffsetDateTime leaving;
            String reason;
            Session session = visit.session();
            if (session == null) {
                leaving = clock.plusMinutes(place.stayMinutes());
                Availability availability = availability(hours.computeIfAbsent(place.placeId(), places::findHours), clock, leaving);
                if (availability == Availability.CLOSED) {
                    return;
                }
                reason = steps.isEmpty() ? "이동 부담과 체류시간을 반영한 추천입니다." : "앞 장소에서 이어서 방문할 수 있습니다.";
                if (availability == Availability.UNKNOWN) {
                    reason += " 방문 전 운영시간 확인이 필요합니다.";
                }
            } else {
                var startsAt = EventData.local(session.startsAt());
                if (clock.isAfter(startsAt)) {
                    return;
                }
                clock = startsAt;
                leaving = EventData.local(session.endsAt());
                reason = "회차 시작과 종료 시각을 반영했습니다. 입장 안내는 공식 시간표를 확인해 주세요.";
            }
            steps.add(new Step(steps.size() + 1, place.placeId(), place.name(), place.category(), place.latitude(),
                    place.longitude(), clock, leaving, travel, reason, session == null ? null : session.info()));
            previous = point;
            clock = leaving;
        }
        Integer homeTravel = returnTo == null ? null : estimate(previous, returnTo, conditions.transport());
        OffsetDateTime homeAt = homeTravel == null ? null : clock.plusMinutes(homeTravel);
        int total = Math.toIntExact(Math.ceilDiv(ChronoUnit.SECONDS.between(start, homeAt == null ? clock : homeAt), 60));
        if (total > conditions.availableMinutes()) {
            return;
        }
        Integer extra = homeTravel == null || origin == null ? null
                : steps.stream().mapToInt(Step::travelMinutesFromPrevious).sum() + homeTravel
                        - estimate(origin, returnTo, conditions.transport());
        String summary = String.join(" → ", steps.stream().map(Step::name).toList());
        if (summary.length() > 300) {
            summary = summary.substring(0, summary.offsetByCodePoints(0, Math.min(140, summary.codePointCount(0, summary.length()))));
        }
        options.add(new Plan(UUID.randomUUID().toString(), base == null ? null : base.planId(), summary,
                total, extra, homeTravel, homeAt, null, List.copyOf(steps)));
    }

    private boolean matches(Visit visit, String category) {
        return category.equals(visit.place().category()) || category.equals(visit.place().foodType());
    }

    private record Visit(Candidate place, Session session) {
        static Visit regular(Candidate place) {
            return new Visit(place, null);
        }

        static Visit screening(Session session) {
            return new Visit(new Candidate(session.placeId(), session.title(), session.kind().name(),
                    session.latitude(), session.longitude(), 0, "EVENT", null), session);
        }

        String key() {
            return session == null ? place.placeId() : session.sessionId();
        }
    }

    private int preferredStops(Fatigue fatigue) {
        return fatigue == Fatigue.HIGH ? 1 : 2;
    }

    private int travelBurden(Plan plan) {
        return plan.extraTravelMinutes() != null ? plan.extraTravelMinutes()
                : plan.steps().stream().mapToInt(Step::travelMinutesFromPrevious).sum();
    }

    private Availability availability(List<PlaceHours> hours, OffsetDateTime arrival, OffsetDateTime leaving) {
        LocalDate date = arrival.toLocalDate();
        List<PlaceHours> today = dayHours(hours, date);
        if (today.stream().anyMatch(PlaceHours::closed)) {
            return Availability.CLOSED;
        }
        if (fits(today, date, arrival, leaving) || fits(dayHours(hours, date.minusDays(1)), date.minusDays(1), arrival, leaving)) {
            return Availability.OPEN;
        }
        return today.isEmpty() ? Availability.UNKNOWN : Availability.CLOSED;
    }

    private List<PlaceHours> dayHours(List<PlaceHours> hours, LocalDate date) {
        List<PlaceHours> exceptions = hours.stream().filter(slot -> date.equals(slot.serviceDate())).toList();
        return exceptions.isEmpty() ? hours.stream().filter(slot -> slot.weekday() != null
                && slot.weekday() == date.getDayOfWeek().getValue()).toList() : exceptions;
    }

    private boolean fits(List<PlaceHours> hours, LocalDate startDay, OffsetDateTime arrival, OffsetDateTime leaving) {
        var midnight = startDay.atStartOfDay(LOCAL_ZONE).toOffsetDateTime();
        if (hours.stream().anyMatch(PlaceHours::closed)) {
            return false;
        }
        return hours.stream().anyMatch(slot -> !arrival.isBefore(midnight.plusMinutes(slot.startMinute()))
                && !leaving.isAfter(midnight.plusMinutes(slot.endMinute()))
                && (slot.lastEntryMinute() == null || !arrival.isAfter(midnight.plusMinutes(slot.lastEntryMinute()))));
    }

    private Coordinate coordinate(Candidate place) {
        return new Coordinate(place.latitude(), place.longitude());
    }

    private int estimate(Coordinate from, Coordinate to, Transport transport) {
        if (from == null || to == null) {
            return 0;
        }
        double speed = switch (transport) {
            case WALK -> 4.5;
            case TRANSIT -> 17;
            case CAR -> 24;
        };
        double km = distance(from, to);
        return (int) Math.ceil(km * 1.25 * 60 / speed) + (transport == Transport.TRANSIT && km > 0.4 ? 5 : 0);
    }

    private double distance(Coordinate from, Coordinate to) {
        double lat = Math.toRadians(to.latitude() - from.latitude());
        double lon = Math.toRadians(to.longitude() - from.longitude());
        double h = Math.pow(Math.sin(lat / 2), 2) + Math.cos(Math.toRadians(from.latitude()))
                * Math.cos(Math.toRadians(to.latitude())) * Math.pow(Math.sin(lon / 2), 2);
        return 12742 * Math.asin(Math.sqrt(Math.min(1, h)));
    }

    private enum Availability { OPEN, CLOSED, UNKNOWN }
}
