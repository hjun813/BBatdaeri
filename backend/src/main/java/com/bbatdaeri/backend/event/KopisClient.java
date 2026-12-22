package com.bbatdaeri.backend.event;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
class KopisClient {
    static final int PAGE_SIZE = 100;
    private final RestClient http;
    private final String key;

    KopisClient(@Value("${bbatdaeri.events.kopis-url}") String url,
                @Value("${bbatdaeri.events.kopis-key}") String key) {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        var requests = new JdkClientHttpRequestFactory(client);
        requests.setReadTimeout(Duration.ofSeconds(12));
        this.http = RestClient.builder().baseUrl(url).requestFactory(requests).build();
        this.key = key;
    }

    boolean configured() {
        return !key.isBlank();
    }

    List<Element> list(LocalDate from, LocalDate to, int page) {
        var day = DateTimeFormatter.BASIC_ISO_DATE;
        return fetch("/pblprfr", Map.of("stdate", from.format(day), "eddate", to.format(day),
                "cpage", page, "rows", PAGE_SIZE));
    }

    Element details(String id) {
        return one("/pblprfr/", id);
    }

    Element venue(String id) {
        return one("/prfplc/", id);
    }

    private Element one(String path, String id) {
        if (!id.matches("[A-Za-z0-9-]{1,32}")) {
            throw new IllegalStateException("KOPIS 응답의 식별자가 올바르지 않습니다.");
        }
        var rows = fetch(path + id, Map.of());
        if (rows.size() != 1) {
            throw new IllegalStateException("KOPIS 상세 응답이 올바르지 않습니다.");
        }
        return rows.getFirst();
    }

    private List<Element> fetch(String path, Map<String, ?> params) {
        if (!configured()) {
            throw new IllegalStateException("BBATDAERI_KOPIS_API_KEY를 설정해 주세요.");
        }
        try {
            return fetchXml(path, params);
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            // The live KOPIS API has returned HTTP 400 for a valid detail ID that succeeded on replay.
            if (status != 400 && status != 429 && !exception.getStatusCode().is5xxServerError()) {
                throw failedRequest(path, status);
            }
            pauseBeforeRetry();
            try {
                return fetchXml(path, params);
            } catch (RestClientResponseException retryFailure) {
                throw failedRequest(path, retryFailure.getStatusCode().value());
            }
        }
    }

    private List<Element> fetchXml(String path, Map<String, ?> params) {
        try {
            var payload = http.get().uri(builder -> {
                builder.path(path).queryParam("service", "{service}");
                params.forEach(builder::queryParam);
                return builder.build(Map.of("service", key));
            }).accept(MediaType.APPLICATION_XML).retrieve().body(byte[].class);
            return parse(payload);
        } catch (RestClientResponseException exception) {
            throw exception;
        } catch (RestClientException exception) {
            throw new IllegalStateException("KOPIS 연결 또는 응답 수신에 실패했습니다. " + path);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("KOPIS XML 응답 처리에 실패했습니다. " + path);
        }
    }

    private IllegalStateException failedRequest(String path, int status) {
        String message = "KOPIS 요청에 실패했습니다. " + path + " HTTP " + status;
        if (!path.equals("/pblprfr") && (status == 400 || status == 404)) {
            return new ItemUnavailable(message);
        }
        return new IllegalStateException(message);
    }

    static final class ItemUnavailable extends IllegalStateException {
        ItemUnavailable(String message) {
            super(message);
        }
    }

    private void pauseBeforeRetry() {
        try {
            Thread.sleep(Duration.ofMillis(350));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("KOPIS 요청 재시도가 중단되었습니다.");
        }
    }

    static List<Element> parse(byte[] payload) {
        if (payload == null) {
            throw new IllegalArgumentException("KOPIS 응답이 비어 있습니다.");
        }
        try {
            var xml = DocumentBuilderFactory.newInstance();
            xml.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            xml.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            xml.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            xml.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var root = xml.newDocumentBuilder().parse(new ByteArrayInputStream(payload)).getDocumentElement();
            if (!"dbs".equals(root.getTagName())) {
                throw new IllegalArgumentException("KOPIS 목록 응답 형식이 올바르지 않습니다.");
            }
            List<Element> rows = new ArrayList<>();
            for (Node node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element element) {
                    if (!"db".equals(element.getTagName())) {
                        throw new IllegalArgumentException("KOPIS 목록 응답 형식이 올바르지 않습니다.");
                    }
                    rows.add(element);
                }
            }
            return rows;
        } catch (ParserConfigurationException | IOException | SAXException exception) {
            throw new IllegalArgumentException("KOPIS XML을 읽을 수 없습니다.");
        }
    }

    static String value(Element row, String field) {
        var values = row.getElementsByTagName(field);
        return values.getLength() == 0 ? "" : values.item(0).getTextContent().strip();
    }
}
