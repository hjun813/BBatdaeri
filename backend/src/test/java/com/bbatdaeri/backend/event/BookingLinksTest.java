package com.bbatdaeri.backend.event;

import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BookingLinksTest {
    @Test
    void keepsDistinctValidLinksInProviderOrder() throws Exception {
        var xml = """
                <relates>
                  <relate><relatenm>A</relatenm><relateurl>https://a.example/1</relateurl></relate>
                  <relate><relatenm>B</relatenm><relateurl>https://a.example/1</relateurl></relate>
                  <relate><relateurl>javascript:void(0)</relateurl></relate>
                  <relate><relateurl>https://b.example/2</relateurl></relate>
                </relates>
                """;
        var show = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new InputSource(new StringReader(xml))).getDocumentElement();
        assertEquals(List.of(new EventData.BookingLink("A", "https://a.example/1"),
                new EventData.BookingLink("b.example", "https://b.example/2")), KopisImport.bookingLinks(show));
    }
}
