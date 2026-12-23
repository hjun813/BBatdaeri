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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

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
        return recommend(conditions, origin, returnTo, base, null);
    }

    List<Plan> recommend(Conditions conditions, Coordinate origin, Coordinate returnTo, Plan base,
                         String requiredPlaceId) {
        return recommend(conditions, origin, returnTo, base, 8, false, Set.of(), Set.of(), requiredPlaceId);
    }

    List<Plan> recommendReplacement(Conditions conditions, Coordinate origin, Coordinate returnTo, Plan base,
                                    Set<String> shownPlaces) {
        return recommend(conditions, origin, returnTo, base, 8, false, Set.of(), shownPlaces, null);
    }

    List<Plan> recommendAfterWorkOptions(Conditions conditions, Coordinate origin, Coordinate returnTo, int count) {
        return recommendAfterWorkOptions(conditions, origin, returnTo, count, Set.of(), Set.of());
    }

    List<Plan> recommendAfterWorkOptions(Conditions conditions, Coordinate origin, Coordinate returnTo,
                                         int count, Set<String> recentPlaceIds) {
        return recommendAfterWorkOptions(conditions, origin, returnTo, count, recentPlaceIds, Set.of());
    }

    List<Plan> recommendAfterWorkOptions(Conditions conditions, Coordinate origin, Coordinate returnTo,
                                         int count, Set<String> recentPlaceIds, Set<String> shownPlaces) {
        return recommend(conditions, origin, returnTo, null, count, count > 1, recentPlaceIds,
                shownPlaces == null ? Set.of() : shownPlaces, null);
    }

    private List<Plan> recommend(Conditions conditions, Coordinate origin, Coordinate returnTo, Plan base,
                                 int limit, boolean diversify, Set<String> recentPlaceIds, Set<String> shownPlaces,
                                 String requiredPlaceId) {
        if (conditions.extraBudgetMinutes() != null) {
            return recommendShortBreak(conditions, origin, returnTo, base, limit, shownPlaces);
        }
        Candidate requiredCandidate = (requiredPlaceId == null || requiredPlaceId.isBlank())
                ? null : plans.candidate(requiredPlaceId);
        Visit requiredVisit = requiredCandidate == null ? null : Visit.regular(requiredCandidate);
        Double queryLat = origin != null ? origin.latitude() : requiredCandidate == null ? null : requiredCandidate.latitude();
        Double queryLon = origin != null ? origin.longitude() : requiredCandidate == null ? null : requiredCandidate.longitude();
        int defaultStops = preferredStops(conditions.fatigueLevel());
        if (conditions.categories() != null && conditions.categories().size() >= 2) {
            defaultStops = Math.max(defaultStops, conditions.categories().size());
        }
        int stops = conditions.maxStops() != null ? conditions.maxStops() : defaultStops;
        boolean afterWork = origin != null;
        boolean mealAndCafe = conditions.categories() != null
                && conditions.categories().containsAll(List.of(Category.RESTAURANT.name(), Category.CAFE.name()));
        boolean hasFixedShow = conditions.categories() != null
                && (conditions.categories().contains(Category.MOVIE.name())
                    || conditions.categories().contains(Category.PERFORMANCE.name()));
        List<Candidate> candidates;
        if (conditions.categories() != null && conditions.categories().size() >= 2) {
            // Balance candidates per requested category so one large category (e.g. FOOD) does not crowd out others.
            Map<String, Candidate> balanced = new LinkedHashMap<>();
            for (String cat : conditions.categories()) {
                for (Candidate c : plans.candidates(conditions.areaCode(),
                        queryLat, queryLon,
                        List.of(cat), conditions.avoidCategory(), shownPlaces)) {
                    balanced.putIfAbsent(c.placeId(), c);
                }
            }
            candidates = new ArrayList<>(balanced.values());
        } else {
            candidates = plans.candidates(conditions.areaCode(),
                    queryLat, queryLon,
                    conditions.categories(), conditions.avoidCategory(), shownPlaces);
        }
        if (requiredVisit != null && candidates.size() < 8
                && conditions.categories() != null && !conditions.categories().isEmpty()) {
            var knownIds = candidates.stream().map(Candidate::placeId).collect(Collectors.toSet());
            List<Candidate> expanded = new ArrayList<>(candidates);
            for (Candidate c : plans.candidates(conditions.areaCode(), queryLat, queryLon,
                    List.of(), conditions.avoidCategory(), shownPlaces)) {
                if (knownIds.add(c.placeId())) {
                    expanded.add(c);
                }
            }
            candidates = expanded;
        }
        double radius = conditions.fatigueLevel() == Fatigue.HIGH ? 2.5 : 8;
        List<Visit> available = new ArrayList<>(candidates.stream().map(Visit::regular).toList());
        boolean mixedAfterWork = afterWork && stops == 2
                && (conditions.categories() == null || conditions.categories().isEmpty());
        if (mixedAfterWork) {
            // Each activity gets a candidate budget even when the nearest places are mostly one type.
            var known = candidates.stream().map(Candidate::placeId).collect(Collectors.toSet());
            for (Category category : List.of(Category.FOOD, Category.RESTAURANT, Category.CULTURE,
                    Category.ATTRACTION, Category.OUTDOOR, Category.SHOPPING)) {
                plans.candidates(conditions.areaCode(), origin.latitude(), origin.longitude(),
                                List.of(category.name()), conditions.avoidCategory(), shownPlaces).stream()
                        .filter(place -> known.add(place.placeId())).map(Visit::regular).forEach(available::add);
            }
        }
        boolean includeAllEvents = afterWork && (conditions.categories() == null || conditions.categories().isEmpty());
        if (includeAllEvents || conditions.categories() != null) {
            double latitudeRadius = radius / 111.0;
            double longitudeRadius = origin == null ? 0 : latitudeRadius / Math.max(0.01, Math.cos(Math.toRadians(origin.latitude())));
            var until = conditions.visitAt().plusMinutes(conditions.availableMinutes());
            for (Kind kind : Kind.values()) {
                boolean requested = conditions.categories() != null && conditions.categories().contains(kind.name());
                boolean allowedInMix = includeAllEvents
                        && (conditions.avoidCategory() == null || !conditions.avoidCategory().name().equals(kind.name()));
                if (requested || allowedInMix) {
                    events.available(EventData.utc(conditions.visitAt()), EventData.utc(until), conditions.areaCode(), kind,
                                    origin == null ? null : origin.latitude(), origin == null ? null : origin.longitude(),
                                    latitudeRadius, longitudeRadius, 48)
                            .stream().map(Visit::screening).forEach(available::add);
                }
            }
        }
        List<Visit> nearby = new ArrayList<>(available.stream()
                .filter(visit -> !shownPlaces.contains(visit.place().placeId()))
                .filter(visit -> origin == null || distance(origin, coordinate(visit.place())) <= radius).toList());
        if (requiredVisit != null && nearby.stream().noneMatch(v -> v.key().equals(requiredVisit.key()))) {
            nearby.add(0, requiredVisit);
        }
        Map<String, List<PlaceHours>> hours = new HashMap<>();
        List<Plan> options = new ArrayList<>();
        if (base != null && conditions.replaceStep() != null) {
            targetedRevisions(conditions, origin, returnTo, base, nearby, hours, options);
        } else if (requiredVisit != null) {
            buildRequiredPlaceRoutes(options, nearby, requiredVisit, stops, conditions, origin, returnTo, base, hours, false);
            if (options.isEmpty()) {
                buildRequiredPlaceRoutes(options, nearby, requiredVisit, stops, conditions, origin, returnTo, base, hours, true);
            }
        } else {
            for (Visit first : nearby) {
                add(options, List.of(first), conditions, origin, returnTo, base, hours);
                if (stops >= 2) {
                    for (Visit second : nearby) {
                        boolean validPair = mealAndCafe
                                ? matches(first, Category.RESTAURANT.name()) && matches(second, Category.CAFE.name())
                                : !afterWork || hasFixedShow || isDinnerThenSight(first, second) || isShowThenDinner(first, second);
                        if (validPair && !first.key().equals(second.key())) {
                            add(options, List.of(first, second), conditions, origin, returnTo, base, hours);
                        }
                    }
                }
            }
            if (stops >= 3 && !afterWork) {
                buildMultiStopRoutes(options, nearby, stops, conditions, base, hours);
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
            return distinctOptions(options, byDemoCount, rank, limit, recentPlaceIds, mixedAfterWork);
        }
        return options.stream().sorted(byDemoCount.thenComparing(rank)).limit(limit).toList();
    }

    private List<Plan> recommendShortBreak(Conditions conditions, Coordinate origin, Coordinate home, Plan base,
                                           int limit, Set<String> shownPlaces) {
        if (conditions.categories().size() != 1) {
            return List.of();
        }
        String category = conditions.categories().getFirst();
        Stay stay = switch (category) {
            case "CAFE" -> new Stay("CAFE", 20, 45);
            case "OUTDOOR" -> new Stay("OUTDOOR", 15, 25);
            case "RESTAURANT", "FOOD" -> new Stay("RESTAURANT", 25, 45);
            default -> null;
        };
        if (stay == null) {
            return List.of();
        }
        int budget = conditions.extraBudgetMinutes();
        double radius = budget == 30 ? 0.8 : budget == 60 ? 1.2 : 2.0;
        Set<String> excluded = new HashSet<>(shownPlaces);
        if (base != null && conditions.replaceStep() != null) {
            excluded.add(base.steps().getFirst().placeId());
        }
        Map<String, Candidate> candidates = new LinkedHashMap<>();
        for (Coordinate anchor : List.of(origin, home)) {
            for (Candidate place : plans.candidates(conditions.areaCode(), anchor.latitude(), anchor.longitude(),
                    List.of(stay.category()), conditions.avoidCategory(), excluded)) {
                if (!"DEMO".equals(place.sourceType()) && distance(anchor, coordinate(place)) <= radius) {
                    candidates.putIfAbsent(place.placeId(), place);
                }
            }
        }
        var start = conditions.visitAt().atZoneSameInstant(LOCAL_ZONE).toOffsetDateTime();
        int direct = estimate(origin, home, conditions.transport());
        List<Plan> options = new ArrayList<>();
        for (Candidate place : candidates.values()) {
            Coordinate point = coordinate(place);
            int outbound = estimate(origin, point, conditions.transport());
            int inbound = estimate(point, home, conditions.transport());
            int detour = Math.max(0, outbound + inbound - direct);
            if (detour > maxDetourMinutes(budget)) {
                continue;
            }
            int minutes = Math.floorDiv(Math.min(stay.defaultMinutes(), budget - detour), 5) * 5;
            if (minutes < stay.minimumMinutes()) {
                continue;
            }
            var arriveAt = start.plusMinutes(outbound);
            var hours = places.findHours(place.placeId());
            var leaving = arriveAt.plusMinutes(minutes);
            var open = availability(hours, arriveAt, leaving);
            while (open == Availability.CLOSED && minutes > stay.minimumMinutes()) {
                minutes -= 5;
                leaving = arriveAt.plusMinutes(minutes);
                open = availability(hours, arriveAt, leaving);
            }
            if (open == Availability.CLOSED) {
                continue;
            }
            String reason = outbound <= inbound ? "출발지에서 약 " + outbound + "분 거리예요."
                    : "이곳에서 집까지 약 " + inbound + "분 걸려요.";
            if (open == Availability.UNKNOWN) {
                reason += " 방문 전 운영시간을 확인해 주세요.";
            }
            var step = new Step(1, place.placeId(), place.name(), stay.category(), place.latitude(), place.longitude(),
                    arriveAt, leaving, outbound, reason, null, place.imageUrl());
            options.add(new Plan(UUID.randomUUID().toString(), base == null ? null : base.planId(), place.name(),
                    outbound + minutes + inbound, detour, inbound, leaving.plusMinutes(inbound), null, List.of(step), budget));
        }
        return options.stream().sorted(Comparator.comparingInt(Plan::extraTravelMinutes)
                .thenComparingInt(Plan::totalMinutes)).limit(limit).toList();
    }

    private record Stay(String category, int minimumMinutes, int defaultMinutes) {}

    private int maxDetourMinutes(int budget) {
        return budget == 30 ? 10 : budget == 60 ? 15 : 25;
    }

    private void buildMultiStopRoutes(List<Plan> options, List<Visit> nearby, int targetStops,
                                      Conditions conditions, Plan base, Map<String, List<PlaceHours>> hours) {
        List<String> wanted = conditions.categories() == null ? List.of() : conditions.categories();
        int maxSeeds = Math.min(nearby.size(), 18);
        for (int i = 0; i < maxSeeds; i++) {
            List<Visit> route = new ArrayList<>();
            Set<String> used = new HashSet<>();
            Visit current = nearby.get(i);
            route.add(current);
            used.add(current.key());

            while (route.size() < targetStops) {
                Visit prev = current;
                Set<String> covered = new HashSet<>();
                for (String w : wanted) {
                    if (route.stream().anyMatch(v -> matches(v, w))) {
                        covered.add(w);
                    }
                }
                List<String> missingCats = wanted.stream().filter(w -> !covered.contains(w)).toList();
                // Prefer a missing requested category first, otherwise alternate category from previous stop
                Visit next = nearby.stream()
                        .filter(v -> !used.contains(v.key()))
                        .filter(v -> !(isMeal(prev) && isMeal(v)))
                        .min(Comparator
                                .comparingInt((Visit v) -> !missingCats.isEmpty() && missingCats.stream().anyMatch(mc -> matches(v, mc)) ? 0 : 1)
                                .thenComparingInt(v -> v.place().category().equals(prev.place().category()) ? 1 : 0)
                                .thenComparingDouble(v -> distance(coordinate(prev.place()), coordinate(v.place()))))
                        .orElse(null);
                if (next == null) break;
                route.add(next);
                used.add(next.key());
                current = next;
                if (route.size() >= 3) {
                    add(options, List.copyOf(route), conditions, null, null, base, hours);
                }
            }
        }
    }

    private boolean isMeal(Visit visit) {
        if (visit.session() != null) {
            return false;
        }
        Candidate meal = visit.place();
        return !matches(visit, Category.CAFE.name())
                && (Category.FOOD.name().equals(meal.category()) || matches(visit, Category.RESTAURANT.name()));
    }

    private boolean isDinnerThenSight(Visit first, Visit second) {
        if (!isMeal(first)) {
            return false;
        }
        return second.session() != null || switch (second.place().category()) {
            case "CULTURE", "ATTRACTION", "OUTDOOR", "SHOPPING" -> true;
            default -> false;
        };
    }

    private boolean isShowThenDinner(Visit first, Visit second) {
        return first.session() != null && isMeal(second);
    }

    private boolean hasEventStep(Plan plan) {
        return plan.steps().stream().anyMatch(step -> step.eventSession() != null);
    }

    private List<Plan> distinctOptions(List<Plan> candidates, Comparator<Plan> byDemoCount,
                                       Comparator<Plan> rank, int limit, Set<String> recentPlaceIds,
                                       boolean preferCombinedRoutes) {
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
        Comparator<Plan> firstPriority = preferCombinedRoutes
                ? byDemoCount.thenComparingInt(plan -> -plan.steps().size()) : byDemoCount;
        var order = firstPriority
                .thenComparingLong(plan -> plan.steps().stream()
                        .filter(step -> shownPlaces.contains(step.placeId())).count())
                .thenComparing(byRecent)
                .thenComparing(byVariety)
                .thenComparing(rank);
        while (selected.size() < limit && !candidates.isEmpty()) {
            boolean reserveEventSlot = preferCombinedRoutes && limit >= 2 && selected.size() == limit - 1
                    && selected.stream().noneMatch(this::hasEventStep);
            Plan next = null;
            if (reserveEventSlot) {
                next = candidates.stream().filter(this::hasEventStep).min(order).orElse(null);
            }
            if (next == null) {
                next = candidates.stream().min(order).orElseThrow();
            }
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
                    arrival, leaving, Math.ceilDiv(leg.seconds(), 60), reason, step.eventSession(), step.imageUrl()));
            legs.add(new WalkingLeg(previousName, step.name(), leg.seconds(), leg.meters()));
            previous = next;
            previousName = step.name();
            clock = leaving;
        }
        var lastLeg = cachedLeg(previous, home, cache);
        var homeAt = clock.plusSeconds(lastLeg.seconds());
        int total = Math.toIntExact(Math.ceilDiv(ChronoUnit.SECONDS.between(start, homeAt), 60));
        if (conditions.extraBudgetMinutes() == null && total > conditions.availableMinutes()) {
            return null;
        }
        legs.add(new WalkingLeg(previousName, "집", lastLeg.seconds(), lastLeg.meters()));
        int walkingSeconds = legs.stream().mapToInt(WalkingLeg::walkSeconds).sum();
        int directSeconds = cachedLeg(origin, home, cache).seconds();
        if (conditions.extraBudgetMinutes() != null) {
            int budget = conditions.extraBudgetMinutes();
            int detour = Math.max(0, walkingSeconds - directSeconds);
            long visitSeconds = ChronoUnit.SECONDS.between(start, homeAt) - walkingSeconds;
            if (detour > maxDetourMinutes(budget) * 60 || detour + visitSeconds > budget * 60L) {
                return null;
            }
        }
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

    private void buildRequiredPlaceRoutes(List<Plan> options, List<Visit> nearby, Visit requiredVisit, int targetStops,
                                          Conditions conditions, Coordinate origin, Coordinate returnTo, Plan base,
                                          Map<String, List<PlaceHours>> hours, boolean relaxed) {
        String requiredId = requiredVisit.place().placeId();
        add(options, List.of(requiredVisit), conditions, origin, returnTo, base, hours, requiredId, relaxed);
        if (targetStops >= 2) {
            for (Visit other : nearby) {
                if (other.key().equals(requiredVisit.key())) {
                    continue;
                }
                add(options, List.of(requiredVisit, other), conditions, origin, returnTo, base, hours, requiredId, relaxed);
                add(options, List.of(other, requiredVisit), conditions, origin, returnTo, base, hours, requiredId, relaxed);
            }
        }
        if (targetStops >= 3 && origin == null) {
            List<Visit> route = new ArrayList<>();
            Set<String> used = new HashSet<>();
            Visit current = requiredVisit;
            route.add(current);
            used.add(current.key());
            while (route.size() < targetStops) {
                Visit prev = current;
                Visit next = nearby.stream()
                        .filter(v -> !used.contains(v.key()))
                        .filter(v -> !(isMeal(prev) && isMeal(v)))
                        .min(Comparator
                                .comparingInt((Visit v) -> v.place().category().equals(prev.place().category()) ? 1 : 0)
                                .thenComparingDouble(v -> distance(coordinate(prev.place()), coordinate(v.place()))))
                        .orElse(null);
                if (next == null) break;
                route.add(next);
                used.add(next.key());
                current = next;
                if (route.size() >= 3) {
                    add(options, List.copyOf(route), conditions, null, null, base, hours, requiredId, relaxed);
                }
            }
        }
    }

    private void add(List<Plan> options, List<Visit> route, Conditions conditions, Coordinate origin,
                     Coordinate returnTo, Plan base, Map<String, List<PlaceHours>> hours) {
        add(options, route, conditions, origin, returnTo, base, hours, null, false);
    }

    private void add(List<Plan> options, List<Visit> route, Conditions conditions, Coordinate origin,
                     Coordinate returnTo, Plan base, Map<String, List<PlaceHours>> hours,
                     String requiredPlaceId, boolean relaxedForRequired) {
        for (int index = 1; index < route.size(); index++) {
            if (isMeal(route.get(index - 1)) && isMeal(route.get(index))) {
                return;
            }
        }
        if (!relaxedForRequired && conditions.replaceStep() == null && conditions.categories() != null
                && !conditions.categories().stream().allMatch(category -> route.stream().anyMatch(place -> matches(place, category)))) {
            return;
        }
        if (conditions.avoidCategory() != null
                && route.stream().anyMatch(place -> !Objects.equals(place.place().placeId(), requiredPlaceId)
                        && matches(place, conditions.avoidCategory().name()))) {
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
            boolean isRequired = Objects.equals(place.placeId(), requiredPlaceId);
            Coordinate point = coordinate(place);
            int travel = estimate(previous, point, conditions.transport());
            clock = clock.plusMinutes(travel);
            OffsetDateTime leaving;
            String reason;
            Session session = visit.session();
            if (session == null) {
                leaving = clock.plusMinutes(place.stayMinutes());
                Availability availability = availability(hours.computeIfAbsent(place.placeId(), places::findHours), clock, leaving);
                if (availability == Availability.CLOSED && !(relaxedForRequired && isRequired)) {
                    return;
                }
                reason = buildRecommendationReason(place, travel, steps.isEmpty(), conditions.fatigueLevel());
                if (availability != Availability.OPEN) {
                    reason += " 방문 전 운영시간 확인이 필요해요.";
                }
            } else {
                var startsAt = EventData.local(session.startsAt());
                if (clock.isAfter(startsAt)) {
                    return;
                }
                long waitMinutes = ChronoUnit.MINUTES.between(clock, startsAt);
                if (waitMinutes > 60) {
                    return;
                }
                clock = startsAt;
                leaving = EventData.local(session.endsAt());
                String timeText = String.format("%02d:%02d", startsAt.getHour(), startsAt.getMinute());
                reason = session.kind().name().equals("MOVIE")
                        ? timeText + " 상영 회차에 맞춰 입장할 수 있어요. 팝콘과 함께 머리를 비워보세요."
                        : timeText + " 시작 공연 회차에 맞춰 골랐어요. 이동 부담 없이 문화생활로 하루를 마무리해 보세요.";
            }
            String category = matches(visit, Category.CAFE.name()) ? Category.CAFE.name() : place.category();
            steps.add(new Step(steps.size() + 1, place.placeId(), place.name(), category, place.latitude(),
                    place.longitude(), clock, leaving, travel, reason, session == null ? null : session.info(), place.imageUrl()));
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
                total, extra, homeTravel, homeAt, null, List.copyOf(steps), null));
    }

    private String buildRecommendationReason(Candidate place, int travelMin, boolean firstStop, Fatigue fatigue) {
        String cat = place.foodType() != null && !place.foodType().isBlank()
                ? place.foodType()
                : (place.category() == null ? "CULTURE" : place.category());
        int stay = Math.max(30, place.stayMinutes());
        String moveHint;
        if (firstStop) {
            if (travelMin <= 5) {
                moveHint = "출발지에서 약 " + Math.max(1, travelMin) + "분 컷! ";
            } else if (travelMin <= 15) {
                moveHint = "동선에서 크게 벗어나지 않고 약 " + travelMin + "분이면 도착해요. ";
            } else {
                moveHint = "퇴근 동선에 맞춰 약 " + travelMin + "분 이동으로 닿는 곳이에요. ";
            }
        } else {
            moveHint = "앞 장소에서 약 " + Math.max(1, travelMin) + "분만 이동하면 바로 이어서 들를 수 있어요. ";
        }

        String vibe = switch (cat) {
            case "CAFE" -> stay + "분쯤 따뜻한 음료 한 잔하며 조용히 배터리를 채우기 좋은 카페예요.";
            case "RESTAURANT", "FOOD" -> fatigue == Fatigue.HIGH
                    ? "지친 하루 끝에 든든한 한 끼로 빠르게 에너지를 회복하기 딱 좋은 식사 스팟이에요."
                    : "퇴근 후 기분 좋게 저녁 한 끼 즐기며 여유를 챙기기 좋은 맛집이에요.";
            case "OUTDOOR" -> "선선한 바람 쐬며 약 " + stay + "분 가볍게 걷기 좋아 머리가 맑아지는 산책 스팟이에요.";
            case "SHOPPING" -> "퇴근 후 약 " + stay + "분 동안 트렌디한 매장과 공간을 구경하며 쇼핑·몰링으로 기분 전환하기 딱 좋은 곳이에요.";
            case "ATTRACTION" -> "일상에서 잠시 벗어나 새로운 풍경으로 리프레시하기 좋은 도심 명소예요.";
            default -> {
                String n = place.name() == null ? "" : place.name();
                if (n.contains("도서관") || n.contains("서점") || n.contains("책")) {
                    yield "복잡한 소음을 피해 약 " + stay + "분 동안 차분히 책과 공간에 몰입하기 좋은 힐링 스팟이에요.";
                }
                if (n.contains("갤러리") || n.contains("미술관") || n.contains("전시") || n.contains("아트")) {
                    yield "퇴근 후 약 " + stay + "분, 감각적인 전시와 공간으로 기분 전환하기 좋은 문화 스팟이에요.";
                }
                yield "약 " + stay + "분 정도 부담 없이 둘러보며 일상의 리듬을 바꾸기 좋은 여가 스팟이에요.";
            }
        };
        return moveHint + vibe;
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
                    session.latitude(), session.longitude(), 0, "EVENT", null, null), session);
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
