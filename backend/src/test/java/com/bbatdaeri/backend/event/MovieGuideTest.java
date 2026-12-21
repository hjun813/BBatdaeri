package com.bbatdaeri.backend.event;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class MovieGuideTest {
    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="live.movies", matches="true")
    void officialPages() {
        var guide = new MovieGuideController().guide();
        System.out.println("films="+guide.films().size()+" screenings="+guide.screenings().size());
        assertFalse(guide.films().isEmpty());
        assertFalse(guide.screenings().isEmpty());
        System.out.println(guide.screenings().getFirst());
    }
}
