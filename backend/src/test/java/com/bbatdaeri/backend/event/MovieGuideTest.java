package com.bbatdaeri.backend.event;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class MovieGuideTest {
    @Test
    void readsTheOfficialMovieImage() {
        var page = Jsoup.parse("""
                <meta property="og:image" content="/upload/programMovieManage/202612/poster.jpg">
                """, MovieGuideController.KOFA_SITE + "/movie/PM_010796");

        assertEquals(MovieGuideController.KOFA_SITE + "/upload/programMovieManage/202612/poster.jpg",
                MovieGuideController.poster(page));
    }

    @Test
    void skipsTheDefaultSiteImage() {
        var page = Jsoup.parse("""
                <meta property="og:image" content="/static/pc/images/logo/logo_header_1.png">
                """, MovieGuideController.KOFA_SITE);

        assertEquals("", MovieGuideController.poster(page));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="live.movies", matches="true")
    void officialPages() {
        var controller = new MovieGuideController();
        var guide = controller.guide();
        System.out.println("films="+guide.films().size()+" screenings="+guide.screenings().size());
        assertFalse(guide.films().isEmpty());
        assertFalse(guide.screenings().isEmpty());
        var date = guide.screenings().getFirst().date();
        assertFalse(controller.posters(date).isEmpty(), "Expected official KOFA images for " + date);
    }
}
